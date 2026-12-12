package cn.csu.crc.gateway;

import cn.csu.crc.gateway.model.AgentErrorEvent;
import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.gateway.model.AgentReviewRequest;
import cn.csu.crc.gateway.model.AgentReviewResult;
import cn.csu.crc.gateway.model.AgentStageEvent;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AgentClient 测试：用 JDK 内置 {@link HttpServer} 模拟 Agent 服务，
 * 验证提交（含重试与错误映射）、SSE 事件派发、结果拉取与降级语义。
 */
class AgentClientTest {

    private static final String TOKEN = "test-token";

    private static final String FINDING_DATA = "{\"filePath\":\"src/a.java\",\"startLine\":5,\"endLine\":5,"
            + "\"severity\":\"MINOR\",\"category\":\"STYLE\",\"title\":\"t1\",\"message\":\"m1\","
            + "\"suggestion\":\"s1\",\"agentSource\":\"review-agent\"}";

    private static final String DONE_PAYLOAD = "{\"reviewId\":0,\"findings\":[" + FINDING_DATA + "],"
            + "\"summary\":\"共发现 1 个问题\","
            + "\"usage\":{\"promptTokens\":100,\"completionTokens\":20,\"cost\":0.01,\"durationMs\":500}}";

    private HttpServer server;

    private AgentClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        client = new AgentClient("http://127.0.0.1:" + server.getAddress().getPort() + "/", TOKEN);
    }

    @AfterEach
    void tearDown() {
        client.shutdown();
        server.stop(0);
    }

    @Test
    void submitAndConsumeStreamDispatchesAllEvents() throws Exception {
        List<String> submittedBodies = new CopyOnWriteArrayList<>();
        List<String> tokens = new CopyOnWriteArrayList<>();
        server.createContext("/internal/v1/reviews", exchange -> {
            submittedBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            tokens.add(exchange.getRequestHeaders().getFirst("X-Internal-Token"));
            respondJson(exchange, 201, "{\"agentTaskId\":\"task-1\"}");
        });
        server.createContext("/internal/v1/reviews/task-1/stream", exchange ->
                respondSse(exchange,
                        "event: stage\ndata: {\"stage\":\"QUEUED\",\"progress\":5,\"detail\":\"入队\"}\n\n"
                                + "event: ping\ndata: {}\n\n"
                                + "event: stage\ndata: {\"stage\":\"RAG_RETRIEVE\",\"progress\":50,\"detail\":\"检索\"}\n\n"
                                + "event: finding\ndata: " + FINDING_DATA + "\n\n"
                                + "event: done\ndata: " + DONE_PAYLOAD + "\n\n"));
        server.start();

        String agentTaskId = client.submitReview(sampleRequest());
        assertEquals("task-1", agentTaskId);
        assertTrue(submittedBodies.get(0).contains("\"trigger\":\"IDE_SAVE\""));
        assertTrue(submittedBodies.get(0).contains("\"path\":\"src/a.java\""));
        assertEquals(TOKEN, tokens.get(0));

        CollectingListener listener = new CollectingListener();
        client.subscribeEvents(agentTaskId, listener);
        assertTrue(listener.terminal.await(5, TimeUnit.SECONDS), "未在超时时间内收到终态事件");

        assertEquals(List.of("QUEUED", "RAG_RETRIEVE"),
                listener.stages.stream().map(AgentStageEvent::stage).toList());
        assertEquals(1, listener.findings.size());
        assertEquals("t1", listener.findings.get(0).title());
        assertNotNull(listener.result);
        assertEquals("共发现 1 个问题", listener.result.summary());
        assertEquals(1, listener.result.findings().size());
        assertEquals(100, listener.result.usage().promptTokens());
    }

    @Test
    void submitRetriesOnServerErrorsThenThrows() {
        AtomicInteger attempts = new AtomicInteger();
        server.createContext("/internal/v1/reviews", exchange -> {
            attempts.incrementAndGet();
            respondJson(exchange, 500, "{\"code\":5001,\"message\":\"boom\"}");
        });
        server.start();

        AgentGatewayException error = assertThrows(AgentGatewayException.class,
                () -> client.submitReview(sampleRequest()));
        assertEquals(5001, error.getCode());
        assertEquals(3, attempts.get(), "5xx 应按 3 次（首次 + 2 次重试）尝试");
    }

    @Test
    void submitDoesNotRetryOnClientErrors() {
        AtomicInteger attempts = new AtomicInteger();
        server.createContext("/internal/v1/reviews", exchange -> {
            attempts.incrementAndGet();
            respondJson(exchange, 400, "{\"code\":2001,\"message\":\"参数不合法\"}");
        });
        server.start();

        AgentGatewayException error = assertThrows(AgentGatewayException.class,
                () -> client.submitReview(sampleRequest()));
        assertEquals(2001, error.getCode());
        assertEquals("参数不合法", error.getMessage());
        assertEquals(1, attempts.get(), "4xx 为确定性拒绝，不得重试");
    }

    @Test
    void streamNotFoundReportsTaskMissing() throws Exception {
        server.createContext("/internal/v1/reviews/task-x/stream", exchange ->
                respondJson(exchange, 404, "{\"code\":3001,\"message\":\"任务不存在\"}"));
        server.start();

        CollectingListener listener = new CollectingListener();
        client.subscribeEvents("task-x", listener);
        assertTrue(listener.terminal.await(5, TimeUnit.SECONDS));
        assertEquals(3001, listener.errorCode);
    }

    @Test
    void streamErrorEventIsDispatched() throws Exception {
        server.createContext("/internal/v1/reviews/task-2/stream", exchange ->
                respondSse(exchange,
                        "event: error\ndata: {\"code\":4201,\"message\":\"模型服务超时\"}\n\n"));
        server.start();

        CollectingListener listener = new CollectingListener();
        client.subscribeEvents("task-2", listener);
        assertTrue(listener.terminal.await(5, TimeUnit.SECONDS));
        assertEquals(4201, listener.errorCode);
        assertEquals("模型服务超时", listener.errorMessage);
    }

    @Test
    void fetchResultReturnsParsedResult() {
        server.createContext("/internal/v1/reviews/task-1", exchange ->
                respondJson(exchange, 200, DONE_PAYLOAD));
        server.start();

        AgentReviewResult result = client.fetchResult("task-1");
        assertEquals("共发现 1 个问题", result.summary());
        assertEquals(1, result.findings().size());
        assertEquals(20, result.usage().completionTokens());
    }

    @Test
    void fetchResultMapsTaskErrors() {
        server.createContext("/internal/v1/reviews/missing", exchange ->
                respondJson(exchange, 404, "{\"code\":3001,\"message\":\"任务不存在\"}"));
        server.createContext("/internal/v1/reviews/running", exchange ->
                respondJson(exchange, 409, "{\"code\":3002,\"message\":\"任务尚未完成\"}"));
        server.start();

        AgentGatewayException missing = assertThrows(AgentGatewayException.class,
                () -> client.fetchResult("missing"));
        assertEquals(3001, missing.getCode());

        AgentGatewayException running = assertThrows(AgentGatewayException.class,
                () -> client.fetchResult("running"));
        assertEquals(3002, running.getCode());
    }

    @Test
    void listenerExceptionDoesNotKillStream() throws Exception {
        // 监听器在 stage 回调抛异常：不得杀死消费线程，done 仍必须到达
        server.createContext("/internal/v1/reviews/task-1/stream", exchange ->
                respondSse(exchange,
                        "event: stage\ndata: {\"stage\":\"QUEUED\",\"progress\":5,\"detail\":\"x\"}\n\n"
                                + "event: done\ndata: " + DONE_PAYLOAD + "\n\n"));
        server.start();

        CollectingListener listener = new CollectingListener() {
            @Override
            public void onStage(AgentStageEvent event) {
                super.onStage(event);
                throw new IllegalStateException("监听器故意抛错");
            }
        };
        client.subscribeEvents("task-1", listener);
        assertTrue(listener.terminal.await(5, TimeUnit.SECONDS), "监听器抛错后 done 应仍到达");
        assertNotNull(listener.result);
    }

    /** 构造与契约字段一致的最小评审请求。 */
    private static AgentReviewRequest sampleRequest() {
        return new AgentReviewRequest(
                "IDE_SAVE",
                new AgentReviewRequest.Repository(1L, "dev", "abc123"),
                List.of(new AgentReviewRequest.FileContext(
                        "src/a.java", "java", "class A {}", null, null)),
                null);
    }

    private static void respondJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** 写出完整 SSE 帧后关闭连接（chunked）。 */
    private static void respondSse(HttpExchange exchange, String frames) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(frames.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private static class CollectingListener implements AgentEventListener {

        final List<AgentStageEvent> stages = new CopyOnWriteArrayList<>();

        final List<AgentFinding> findings = new CopyOnWriteArrayList<>();

        final CountDownLatch terminal = new CountDownLatch(1);

        volatile AgentReviewResult result;

        volatile int errorCode = -1;

        volatile String errorMessage;

        @Override
        public void onStage(AgentStageEvent event) {
            stages.add(event);
        }

        @Override
        public void onFinding(AgentFinding finding) {
            findings.add(finding);
        }

        @Override
        public void onDone(AgentReviewResult result) {
            this.result = result;
            terminal.countDown();
        }

        @Override
        public void onError(AgentErrorEvent error) {
            this.errorCode = error.code();
            this.errorMessage = error.message();
            terminal.countDown();
        }
    }
}
