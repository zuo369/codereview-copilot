package cn.csu.crc.scan;

import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.scan.model.ScanCreateRequest;
import cn.csu.crc.scan.model.ScanStageEvent;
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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 真实 Agent 扫描网关：内部 HTTP 提交 + SSE 消费（对齐 Agent 服务
 * {@code POST /internal/v1/scans} 与 {@code GET /internal/v1/scans/{id}/stream}）。
 *
 * <p>行为约定（与 {@link MockScanGateway} 对齐）：
 * <ul>
 *   <li>提交失败按指数退避重试（4xx 不重试），最终抛出交由服务层标记 FAILED；</li>
 *   <li>SSE 事件：stage → onStage；done（携带全量 findings）→ 聚合后 onDone；
 *       error → onError；ping 忽略；未知事件按契约忽略；</li>
 *   <li>流中断按 5003 回调 onError。</li>
 * </ul>
 *
 * <p>扫描为长连接：SSE 请求不设传输超时，消费线程为守护线程池，
 * 容器销毁时调用 {@link #shutdown()}。
 */
public class AgentScanClient implements ScanGateway {

    /** 事件流中断（系统错误段 5xxx）。 */
    private static final int STREAM_ERROR_CODE = 5003;

    private static final int SUBMIT_MAX_ATTEMPTS = 3;

    private static final long RETRY_BACKOFF_MS = 200L;

    private final String baseUrl;

    private final String internalToken;

    private final HttpClient httpClient;

    private final ObjectMapper objectMapper;

    private final ExecutorService streamExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "agent-scan-sse");
        thread.setDaemon(true);
        return thread;
    });

    public AgentScanClient(String baseUrl, String internalToken) {
        this(
                baseUrl,
                internalToken,
                // 必须固定 HTTP/1.1：JDK HttpClient 默认 HTTP/2 对明文会发起 h2c upgrade，
                // 与 Agent 服务（uvicorn/httptools）组合会导致请求体丢失（FastAPI 422 body required）
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(5))
                        .build(),
                // NON_NULL：未指定 branch 等可空字段不序列化 null，避免 Agent 端 Pydantic
                // 对显式 null 严格校验拒绝（缺省时由 Agent 端默认值兜底）
                new ObjectMapper()
                        .setSerializationInclusion(JsonInclude.Include.NON_NULL)
                        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false));
    }

    AgentScanClient(String baseUrl, String internalToken, HttpClient httpClient, ObjectMapper objectMapper) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.internalToken = internalToken;
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public String submitScan(ScanCreateRequest request) {
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= SUBMIT_MAX_ATTEMPTS; attempt++) {
            try {
                String body = objectMapper.writeValueAsString(new SubmitPayload(
                        request.repositoryUrl(), request.branch(), request.mode().name()));
                HttpRequest post = HttpRequest.newBuilder(URI.create(baseUrl + "/internal/v1/scans"))
                        .timeout(Duration.ofSeconds(10))
                        .header("X-Internal-Token", internalToken)
                        .header("Content-Type", "application/json; charset=utf-8")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> response =
                        httpClient.send(post, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    JsonNode node = objectMapper.readTree(response.body());
                    String agentScanId = node.path("agentScanId").asText("");
                    if (agentScanId.isEmpty()) {
                        throw new IllegalStateException("Agent 响应缺少 agentScanId：" + response.body());
                    }
                    return agentScanId;
                }
                lastError = new IllegalStateException(
                        "Agent 扫描提交失败：HTTP " + response.statusCode() + " " + response.body());
                if (response.statusCode() < 500) {
                    break; // 4xx 为确定性拒绝，不重试
                }
            } catch (IOException | InterruptedException e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    break;
                }
                lastError = new IllegalStateException("Agent 扫描提交异常：" + e.getMessage(), e);
            }
            sleepQuietly(RETRY_BACKOFF_MS * attempt);
        }
        throw lastError != null ? lastError : new IllegalStateException("Agent 扫描提交失败");
    }

    @Override
    public void subscribeEvents(String agentScanId, ScanEventListener listener) {
        streamExecutor.submit(() -> consumeStream(agentScanId, listener));
    }

    /** 关闭 SSE 消费线程池（容器销毁时调用）。 */
    public void shutdown() {
        streamExecutor.shutdownNow();
    }

    /** 消费 SSE 事件流：按空行分帧，解析 event / data 行并派发。 */
    private void consumeStream(String agentScanId, ScanEventListener listener) {
        try {
            HttpRequest get = HttpRequest.newBuilder(
                            URI.create(baseUrl + "/internal/v1/scans/" + agentScanId + "/stream"))
                    .header("X-Internal-Token", internalToken)
                    .header("Accept", "text/event-stream")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(get, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                listener.onError(STREAM_ERROR_CODE, "订阅扫描事件流失败：HTTP " + response.statusCode());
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
            listener.onError(STREAM_ERROR_CODE, "扫描事件流中断：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            listener.onError(STREAM_ERROR_CODE, "扫描事件流消费被中断");
        }
    }

    /** @return true 表示流已终结（done / error） */
    private boolean dispatch(String eventName, String json, ScanEventListener listener) throws IOException {
        try {
            return dispatchSafely(eventName, json, listener);
        } catch (RuntimeException e) {
            // 监听器回调异常不得杀死 SSE 消费线程（与 ScanTask 的订阅者隔离约定一致）
            return false;
        }
    }

    private boolean dispatchSafely(String eventName, String json, ScanEventListener listener) throws IOException {
        switch (eventName) {
            case "stage" -> listener.onStage(objectMapper.readValue(json, ScanStageEvent.class));
            case "done" -> {
                DonePayload payload = objectMapper.readValue(json, DonePayload.class);
                List<AgentFinding> findings = payload.findings() != null ? payload.findings() : List.of();
                listener.onDone(ScanReportAggregator.aggregate(findings));
                return true;
            }
            case "error" -> {
                ErrorPayload error = objectMapper.readValue(json, ErrorPayload.class);
                listener.onError(error.code(), error.message());
                return true;
            }
            case "ping" -> listener.onPing();
            default -> {
                // 未知事件按 SSE 契约忽略
            }
        }
        return false;
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 提交请求体（字段对齐 Agent 侧 ScanCreateRequest 契约）。 */
    private record SubmitPayload(String repositoryUrl, String branch, String mode) {
    }

    /** done 事件载体：Agent 发送原始 findings，聚合由后端完成。 */
    private record DonePayload(List<AgentFinding> findings, String summary) {
    }

    /** error 事件载体。 */
    private record ErrorPayload(int code, String message) {
    }
}
