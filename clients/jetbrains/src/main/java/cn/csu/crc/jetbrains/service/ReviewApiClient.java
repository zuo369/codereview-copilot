package cn.csu.crc.jetbrains.service;

import cn.csu.crc.jetbrains.model.ApiResponse;
import cn.csu.crc.jetbrains.model.Finding;
import cn.csu.crc.jetbrains.model.MeInfo;
import cn.csu.crc.jetbrains.model.ReviewCreateRequest;
import cn.csu.crc.jetbrains.model.ReviewCreateResponse;
import cn.csu.crc.jetbrains.model.ReviewDetail;
import cn.csu.crc.jetbrains.model.ReviewResult;
import cn.csu.crc.jetbrains.model.SseErrorEvent;
import cn.csu.crc.jetbrains.model.SseStageEvent;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 评审服务 HTTP 客户端：创建任务、查询详情、令牌自测与 SSE 订阅。
 *
 * <p>SSE 断线后重连 1 次；仍失败则降级为每秒轮询 {@code GET /api/v1/reviews/{id}}，
 * 直至任务到达终态或超时（协议见 {@code shared/contracts/sse-events.md}）。</p>
 */
@Service(Service.Level.APP)
public final class ReviewApiClient {

    /** 默认服务地址（本地 Gateway）。 */
    public static final String DEFAULT_BASE_URL = "http://127.0.0.1:8081";

    private static final int CONNECT_TIMEOUT_SECONDS = 10;
    private static final int REQUEST_TIMEOUT_SECONDS = 30;
    private static final int STREAM_TIMEOUT_SECONDS = 300;
    private static final int MAX_STREAM_ATTEMPTS = 2;
    private static final long POLL_INTERVAL_MILLIS = 1_000;
    private static final long POLL_TIMEOUT_MILLIS = 300_000;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
            .build();

    private final ObjectMapper objectMapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public static ReviewApiClient getInstance() {
        return ApplicationManager.getApplication().getService(ReviewApiClient.class);
    }

    /** 规范化服务地址：去空白、去尾部斜杠；为空时回退默认地址。 */
    public static String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return DEFAULT_BASE_URL;
        }
        String normalized = baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    // ------------------------------------------------------------------ 接口

    /** 创建评审任务（HTTP 202 返回 {@code {reviewId, streamUrl}}）。 */
    public ReviewCreateResponse createReview(String baseUrl, String token, ReviewCreateRequest request) {
        requireToken(token);
        HttpRequest httpRequest = requestBuilder(normalizeBaseUrl(baseUrl) + "/api/v1/reviews", token,
                Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(writeJson(request), StandardCharsets.UTF_8))
                .build();
        return unwrap(send(httpRequest), new TypeReference<ApiResponse<ReviewCreateResponse>>() {
        });
    }

    /** 查询评审任务详情（轮询降级端点）。 */
    public ReviewDetail getReview(String baseUrl, String token, long reviewId) {
        requireToken(token);
        HttpRequest httpRequest = requestBuilder(
                normalizeBaseUrl(baseUrl) + "/api/v1/reviews/" + reviewId, token,
                Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
                .GET()
                .build();
        return unwrap(send(httpRequest), new TypeReference<ApiResponse<ReviewDetail>>() {
        });
    }

    /** 自测令牌有效性（设置页「测试连接」）。 */
    public MeInfo me(String baseUrl, String token) {
        requireToken(token);
        HttpRequest httpRequest = requestBuilder(
                normalizeBaseUrl(baseUrl) + "/api/v1/auth/me", token,
                Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
                .GET()
                .build();
        return unwrap(send(httpRequest), new TypeReference<ApiResponse<MeInfo>>() {
        });
    }

    // ------------------------------------------------------------------ SSE

    /**
     * 订阅评审事件流：断线重连 1 次，仍失败则轮询降级；done / error 到达后返回。
     *
     * @throws ApiException 认证失败、业务错误或等待超时
     */
    public void streamReview(String baseUrl, String token, long reviewId, String streamUrl, SseListener listener) {
        requireToken(token);
        String url = resolveStreamUrl(baseUrl, reviewId, streamUrl);
        for (int attempt = 1; attempt <= MAX_STREAM_ATTEMPTS; attempt++) {
            if (attempt > 1) {
                listener.onFallback("事件流中断，正在重新连接…");
            }
            try {
                if (readStream(url, token, listener)) {
                    return;
                }
            } catch (ApiException e) {
                throw e;
            } catch (IOException e) {
                // 网络异常：进入下一轮重试
            }
        }
        listener.onFallback("事件流不可用，已切换为轮询获取结果");
        pollFallback(baseUrl, token, reviewId, listener);
    }

    /** @return {@code true} 表示已分发 done / error 终态事件 */
    private boolean readStream(String url, String token, SseListener listener) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(STREAM_TIMEOUT_SECONDS))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(5001, "请求事件流被中断", e);
        }
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                String text = new String(body.readAllBytes(), StandardCharsets.UTF_8);
                throw toApiException(response.statusCode(), text);
            }
            listener.onStreamOpened();
            boolean[] finished = {false};
            try (Reader reader = new InputStreamReader(body, StandardCharsets.UTF_8)) {
                SseParser.parse(reader, (event, data) -> {
                    boolean keep = dispatch(event, data, listener);
                    if (!keep) {
                        finished[0] = true;
                    }
                    return keep;
                });
            }
            return finished[0];
        }
    }

    /** 分发单个事件；done / error 返回 {@code false} 通知解析器停止。 */
    private boolean dispatch(String event, String data, SseListener listener) {
        switch (event) {
            case "stage" -> listener.onStage(readEvent(data, SseStageEvent.class));
            case "finding" -> listener.onFinding(readEvent(data, Finding.class));
            case "done" -> {
                listener.onDone(readEvent(data, ReviewResult.class));
                return false;
            }
            case "error" -> {
                listener.onError(readEvent(data, SseErrorEvent.class));
                return false;
            }
            case "ping" -> listener.onPing();
            default -> {
                // 未知事件忽略（契约约定客户端应容忍新增事件）
            }
        }
        return true;
    }

    /** 轮询降级：每秒查询详情直至 DONE / ERROR 或超时。 */
    private void pollFallback(String baseUrl, String token, long reviewId, SseListener listener) {
        long deadline = System.currentTimeMillis() + POLL_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            try {
                ReviewDetail detail = getReview(baseUrl, token, reviewId);
                if (detail != null) {
                    if ("DONE".equalsIgnoreCase(detail.status())) {
                        listener.onDone(new ReviewResult(detail.id(), detail.findings(),
                                detail.summary(), detail.usage()));
                        return;
                    }
                    if ("ERROR".equalsIgnoreCase(detail.status())) {
                        listener.onError(new SseErrorEvent(3001, "评审任务执行失败"));
                        return;
                    }
                }
            } catch (ApiException e) {
                if (e.getCode() / 1000 == 1) {
                    throw e; // 认证失败不再重试
                }
            }
            try {
                Thread.sleep(POLL_INTERVAL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ApiException(5001, "等待评审结果被中断", e);
            }
        }
        throw new ApiException(3002, "等待评审结果超时（" + POLL_TIMEOUT_MILLIS / 1000 + " 秒）");
    }

    // ------------------------------------------------------------------ 工具

    private String resolveStreamUrl(String baseUrl, long reviewId, String streamUrl) {
        if (streamUrl != null && !streamUrl.isBlank()) {
            return streamUrl.startsWith("http") ? streamUrl
                    : normalizeBaseUrl(baseUrl) + (streamUrl.startsWith("/") ? "" : "/") + streamUrl;
        }
        return normalizeBaseUrl(baseUrl) + "/api/v1/reviews/" + reviewId + "/stream";
    }

    private HttpRequest.Builder requestBuilder(String url, String token, Duration timeout) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json");
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ApiException(5001, "无法连接评审服务：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(5001, "请求评审服务被中断", e);
        }
    }

    private <T> T unwrap(HttpResponse<String> response, TypeReference<ApiResponse<T>> type) {
        if (response.statusCode() == 401) {
            throw new ApiException(1002, "访问令牌无效或已过期，请在设置中更新");
        }
        ApiResponse<T> envelope;
        try {
            envelope = objectMapper.readValue(response.body(), type);
        } catch (IOException e) {
            throw new ApiException(5001, "服务响应无法解析（HTTP " + response.statusCode() + "）", e);
        }
        if (!envelope.isSuccess()) {
            throw new ApiException(envelope.code(),
                    envelope.message() == null ? "请求失败" : envelope.message());
        }
        return envelope.data();
    }

    private ApiException toApiException(int statusCode, String body) {
        if (statusCode == 401) {
            return new ApiException(1002, "访问令牌无效或已过期，请在设置中更新");
        }
        try {
            ApiResponse<Object> envelope = objectMapper.readValue(body,
                    new TypeReference<ApiResponse<Object>>() {
                    });
            return new ApiException(envelope.code(),
                    envelope.message() == null ? "请求失败" : envelope.message());
        } catch (IOException ignored) {
            return new ApiException(5001, "事件流请求失败（HTTP " + statusCode + "）");
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (IOException e) {
            throw new ApiException(2001, "请求序列化失败", e);
        }
    }

    private <T> T readEvent(String data, Class<T> type) {
        try {
            return objectMapper.readValue(data, type);
        } catch (IOException e) {
            throw new ApiException(5001, "事件数据无法解析：" + data, e);
        }
    }

    private static void requireToken(String token) {
        if (token == null || token.isBlank()) {
            throw new ApiException(1001, "尚未配置访问令牌，请在设置中填写设备令牌");
        }
    }
}
