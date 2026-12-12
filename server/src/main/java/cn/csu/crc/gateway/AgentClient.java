package cn.csu.crc.gateway;

import cn.csu.crc.gateway.model.AgentErrorEvent;
import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.gateway.model.AgentReviewRequest;
import cn.csu.crc.gateway.model.AgentReviewResult;
import cn.csu.crc.gateway.model.AgentStageEvent;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 真实 Agent 网关：内部 HTTP 提交 + SSE 消费（对齐 Agent 服务
 * {@code POST /internal/v1/reviews} 与 {@code GET /internal/v1/reviews/{id}/stream}）。
 *
 * <p>行为约定（与 {@link cn.csu.crc.gateway.mock.MockAgentGateway} 对齐，C1-2）：
 * <ul>
 *   <li>提交失败按指数退避重试（4xx 为确定性拒绝不重试），最终抛
 *       {@link AgentGatewayException} 交调用方处理；</li>
 *   <li>SSE 事件：stage → onStage；finding → onFinding（流式回显）；
 *       done（携带最终 ReviewResult）→ onDone；error → onError；ping 忽略；
 *       未知事件按契约忽略；</li>
 *   <li>迟到订阅者从头回放：Agent 服务 stream 端点从事件 0 开始推送，
 *       每次 {@link #subscribeEvents} 独立拉流即满足契约回放语义；</li>
 *   <li>流中断/订阅失败按 5003 回调 onError；任务不存在（404）按 3001 回调。</li>
 * </ul>
 *
 * <p>评审为长连接：SSE 请求不设传输超时，消费线程为守护线程池，
 * 容器销毁时调用 {@link #shutdown()}。
 */
public class AgentClient implements AgentGateway {

    /** 事件流中断（系统错误段 5xxx）。 */
    private static final int STREAM_ERROR_CODE = 5003;

    /** 智能服务不可用（模型服务段 4xxx，见契约错误码分段）。 */
    private static final int SERVICE_UNAVAILABLE_CODE = 4001;

    /** 任务不存在 / 尚未完成（任务段 3xxx）。 */
    private static final int TASK_NOT_FOUND_CODE = 3001;

    private static final int TASK_NOT_FINISHED_CODE = 3002;

    private static final int SUBMIT_MAX_ATTEMPTS = 3;

    private static final long RETRY_BACKOFF_MS = 200L;

    private final String baseUrl;

    private final String internalToken;

    private final HttpClient httpClient;

    private final ObjectMapper objectMapper;

    private final ExecutorService streamExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "agent-review-sse");
        thread.setDaemon(true);
        return thread;
    });

    public AgentClient(String baseUrl, String internalToken) {
        this(
                baseUrl,
                internalToken,
                // 必须固定 HTTP/1.1：JDK HttpClient 默认 HTTP/2 对明文会发起 h2c upgrade，
                // 与 Agent 服务（uvicorn/httptools）组合会导致请求体丢失（FastAPI 422 body required）
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(5))
                        .build(),
                // NON_NULL：可空字段（options.severityThreshold、selection、diff 等）不序列化 null，
                // 否则 Agent 端 Pydantic 会对显式 null 做严格校验而拒绝（契约中这些字段可选，
                // 缺省时由 Agent 端默认值兜底）
                new ObjectMapper()
                        .setSerializationInclusion(JsonInclude.Include.NON_NULL)
                        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false));
    }

    AgentClient(String baseUrl, String internalToken, HttpClient httpClient, ObjectMapper objectMapper) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.internalToken = internalToken;
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public String submitReview(AgentReviewRequest request) {
        AgentGatewayException lastError = null;
        for (int attempt = 1; attempt <= SUBMIT_MAX_ATTEMPTS; attempt++) {
            try {
                String body = objectMapper.writeValueAsString(request);
                HttpRequest post = HttpRequest.newBuilder(URI.create(baseUrl + "/internal/v1/reviews"))
                        .timeout(Duration.ofSeconds(10))
                        .header("X-Internal-Token", internalToken)
                        .header("Content-Type", "application/json; charset=utf-8")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> response =
                        httpClient.send(post, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    String agentTaskId = objectMapper.readTree(response.body()).path("agentTaskId").asText("");
                    if (agentTaskId.isEmpty()) {
                        throw new AgentGatewayException(SERVICE_UNAVAILABLE_CODE,
                                "Agent 响应缺少 agentTaskId：" + response.body());
                    }
                    return agentTaskId;
                }
                lastError = errorFromSubmitResponse(response);
                if (response.statusCode() < 500) {
                    break; // 4xx 为确定性拒绝，不重试
                }
            } catch (IOException e) {
                lastError = new AgentGatewayException(SERVICE_UNAVAILABLE_CODE,
                        "Agent 服务不可用：" + e.getMessage(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AgentGatewayException(SERVICE_UNAVAILABLE_CODE, "Agent 提交被中断", e);
            }
            sleepQuietly(RETRY_BACKOFF_MS * attempt);
        }
        throw lastError != null
                ? lastError
                : new AgentGatewayException(SERVICE_UNAVAILABLE_CODE, "Agent 评审提交失败");
    }

    @Override
    public void subscribeEvents(String agentTaskId, AgentEventListener listener) {
        streamExecutor.submit(() -> consumeStream(agentTaskId, listener));
    }

    @Override
    public AgentReviewResult fetchResult(String agentTaskId) {
        HttpRequest get = HttpRequest.newBuilder(
                        URI.create(baseUrl + "/internal/v1/reviews/" + agentTaskId))
                .timeout(Duration.ofSeconds(10))
                .header("X-Internal-Token", internalToken)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = httpClient.send(get, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new AgentGatewayException(SERVICE_UNAVAILABLE_CODE,
                    "Agent 服务不可用：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AgentGatewayException(SERVICE_UNAVAILABLE_CODE, "拉取评审结果被中断", e);
        }
        if (response.statusCode() == 200) {
            try {
                return objectMapper.readValue(response.body(), AgentReviewResult.class);
            } catch (IOException e) {
                throw new AgentGatewayException(STREAM_ERROR_CODE,
                        "Agent 结果解析失败：" + e.getMessage(), e);
            }
        }
        if (response.statusCode() == 404) {
            throw new AgentGatewayException(TASK_NOT_FOUND_CODE, "任务不存在：" + agentTaskId);
        }
        if (response.statusCode() == 409) {
            throw new AgentGatewayException(TASK_NOT_FINISHED_CODE, "任务尚未完成：" + agentTaskId);
        }
        throw new AgentGatewayException(STREAM_ERROR_CODE,
                "拉取评审结果失败：HTTP " + response.statusCode() + " " + response.body());
    }

    /** 关闭 SSE 消费线程池（容器销毁时调用）。 */
    public void shutdown() {
        streamExecutor.shutdownNow();
    }

    /** 消费 SSE 事件流：按空行分帧，解析 event / data 行并派发。 */
    private void consumeStream(String agentTaskId, AgentEventListener listener) {
        try {
            HttpRequest get = HttpRequest.newBuilder(
                            URI.create(baseUrl + "/internal/v1/reviews/" + agentTaskId + "/stream"))
                    .header("X-Internal-Token", internalToken)
                    .header("Accept", "text/event-stream")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(get, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() == 404) {
                listener.onError(new AgentErrorEvent(TASK_NOT_FOUND_CODE, "任务不存在：" + agentTaskId));
                return;
            }
            if (response.statusCode() != 200) {
                listener.onError(new AgentErrorEvent(STREAM_ERROR_CODE,
                        "订阅评审事件流失败：HTTP " + response.statusCode()));
                return;
            }
            try (BufferedReader reader =
                         new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String eventName = null;
                StringBuilder data = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isEmpty()) {
                        if (eventName != null && dispatch(eventName, data.toString(), listener)) {
                            return; // done / error 后流结束
                        }
                        eventName = null;
                        data.setLength(0);
                    } else if (line.startsWith("event:")) {
                        eventName = line.substring("event:".length()).trim();
                    } else if (line.startsWith("data:")) {
                        if (!data.isEmpty()) {
                            data.append('\n');
                        }
                        data.append(line.substring("data:".length()).trim());
                    }
                }
            }
        } catch (IOException e) {
            listener.onError(new AgentErrorEvent(STREAM_ERROR_CODE, "评审事件流中断：" + e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            listener.onError(new AgentErrorEvent(STREAM_ERROR_CODE, "评审事件流消费被中断"));
        }
    }

    /** @return true 表示流已终结（done / error） */
    private boolean dispatch(String eventName, String json, AgentEventListener listener) throws IOException {
        try {
            return dispatchSafely(eventName, json, listener);
        } catch (RuntimeException e) {
            // 监听器回调异常不得杀死 SSE 消费线程（与 MockAgentGateway 的订阅者隔离约定一致）
            return false;
        }
    }

    private boolean dispatchSafely(String eventName, String json, AgentEventListener listener) throws IOException {
        switch (eventName) {
            case "stage" -> listener.onStage(objectMapper.readValue(json, AgentStageEvent.class));
            case "finding" -> listener.onFinding(objectMapper.readValue(json, AgentFinding.class));
            case "done" -> {
                listener.onDone(objectMapper.readValue(json, AgentReviewResult.class));
                return true;
            }
            case "error" -> {
                AgentErrorEvent error = objectMapper.readValue(json, AgentErrorEvent.class);
                listener.onError(error);
                return true;
            }
            case "ping" -> listener.onPing();
            default -> {
                // 未知事件按 SSE 契约忽略
            }
        }
        return false;
    }

    /** 提交失败时优先采用 Agent 返回的契约错误体（ApiResponse：code/message），否则按 HTTP 状态归类。 */
    private AgentGatewayException errorFromSubmitResponse(HttpResponse<String> response) {
        int code = response.statusCode() >= 500 ? SERVICE_UNAVAILABLE_CODE : 2003;
        String message = "Agent 评审提交失败：HTTP " + response.statusCode();
        try {
            JsonNode node = objectMapper.readTree(response.body());
            int bodyCode = node.path("code").asInt(0);
            String bodyMessage = node.path("message").asText("");
            if (bodyCode > 0) {
                code = bodyCode;
            }
            if (!bodyMessage.isEmpty()) {
                message = bodyMessage;
            }
        } catch (IOException ignored) {
            // 错误体非标准 JSON 时保留 HTTP 状态归类
        }
        return new AgentGatewayException(code, message);
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
