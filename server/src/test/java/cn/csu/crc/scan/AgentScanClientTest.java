package cn.csu.crc.scan;

import cn.csu.crc.scan.model.ScanCreateRequest;
import cn.csu.crc.scan.model.ScanMode;
import cn.csu.crc.scan.model.ScanReport;
import cn.csu.crc.scan.model.ScanStageEvent;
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
 * AgentScanClient 测试：用 JDK 内置 {@link HttpServer} 模拟 Agent 服务，
 * 覆盖提交（成功 / 5xx 重试）、SSE 消费（stage → done 聚合）与流订阅失败。
 */
class AgentScanClientTest {

    private static final String TOKEN = "test-token";

    private static final String DONE_PAYLOAD = "{\"scanId\":0,\"summary\":\"共扫描 2 个文件，发现 2 个问题\",\"usage\":null,\"findings\":[" +
            "{\"filePath\":\"src/a.java\",\"startLine\":3,\"endLine\":3,\"severity\":\"BLOCKER\",\"category\":\"BUG\"," +
            "\"title\":\"t1\",\"message\":\"m1\",\"suggestion\":\"s1\",\"agentSource\":\"scan\"}," +
            "{\"filePath\":\"src/b.java\",\"startLine\":8,\"endLine\":9,\"severity\":\"MAJOR\",\"category\":\"SECURITY\"," +
            "\"title\":\"t2\",\"message\":\"m2\",\"suggestion\":\"s2\",\"agentSource\":\"scan\"}]}";

    private HttpServer server;

    private AgentScanClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        client = new AgentScanClient(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/", TOKEN);
    }

    @AfterEach
    void tearDown() {
        client.shutdown();
        server.stop(0);
    }

    @Test
    void submitAndConsumeStreamAggregatesReport() throws Exception {
        List<String> submittedBodies = new CopyOnWriteArrayList<>();
        List<String> tokens = new CopyOnWriteArrayList<>();
        server.createContext("/internal/v1/scans", exchange -> {
            submittedBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            tokens.add(exchange.getRequestHeaders().getFirst("X-Internal-Token"));
            respondJson(exchange, 201, "{\"agentScanId\":\"scan-1\"}");
        });
        server.createContext("/internal/v1/scans/scan-1/stream", exchange ->
                respondSse(exchange,
                        "event: stage\ndata: {\"stage\":\"CONTEXT_BUILD\",\"progress\":20,\"detail\":\"拉取仓库\"}\n\n"
                                + "event: ping\ndata: {}\n\n"
                                + "event: stage\ndata: {\"stage\":\"ANALYZING\",\"progress\":50,\"detail\":\"分批扫描\"}\n\n"
                                + "event: done\ndata: " + DONE_PAYLOAD + "\n\n"));
        server.start();

        String agentScanId = client.submitScan(
                new ScanCreateRequest("https://example.com/repo.git", "dev", ScanMode.FULL));
        assertEquals("scan-1", agentScanId);
        assertTrue(submittedBodies.get(0).contains("https://example.com/repo.git"));
        assertTrue(submittedBodies.get(0).contains("\"mode\":\"FULL\""));
        assertEquals(TOKEN, tokens.get(0));

        CollectingListener listener = new CollectingListener();
        client.subscribeEvents(agentScanId, listener);
        assertTrue(listener.terminal.await(5, TimeUnit.SECONDS), "未在超时时间内收到终态事件");

        assertEquals(List.of("CONTEXT_BUILD", "ANALYZING"),
                listener.stages.stream().map(ScanStageEvent::stage).toList());
        assertEquals(20, listener.stages.get(0).progress());
        assertNotNull(listener.report);
        assertEquals(2, listener.report.findings().size());
        assertEquals(1, listener.report.bySeverity().get("BLOCKER"));
        assertEquals("src/a.java", listener.report.findings().get(0).filePath());
        // done 事件只携带原始 findings，summary 由后端聚合器重新生成
        assertEquals("共发现 2 个问题（1 阻断 / 1 严重）", listener.report.summary());
    }

    @Test
    void submitRetriesOnServerErrorsThenThrows() {
        AtomicInteger attempts = new AtomicInteger();
        server.createContext("/internal/v1/scans", exchange -> {
            attempts.incrementAndGet();
            respondJson(exchange, 500, "{\"code\":5001,\"message\":\"boom\"}");
        });
        server.start();

        RuntimeException error = assertThrows(RuntimeException.class,
                () -> client.submitScan(new ScanCreateRequest("https://example.com/repo.git", null, null)));
        assertTrue(error.getMessage().contains("500"));
        assertEquals(3, attempts.get(), "5xx 应按 3 次（首次 + 2 次重试）尝试");
    }

    @Test
    void streamSubscriptionFailureReportsError() throws Exception {
        server.createContext("/internal/v1/scans/scan-x/stream", exchange ->
                respondJson(exchange, 404, "{\"code\":3001,\"message\":\"扫描任务不存在\"}"));
        server.start();

        CollectingListener listener = new CollectingListener();
        client.subscribeEvents("scan-x", listener);
        assertTrue(listener.terminal.await(5, TimeUnit.SECONDS));
        assertEquals(5003, listener.errorCode);
    }

    @Test
    void listenerExceptionDoesNotKillStream() throws Exception {
        // 监听器在 stage 回调抛异常：不得杀死消费线程，done 仍必须到达
        server.createContext("/internal/v1/scans/scan-1/stream", exchange ->
                respondSse(exchange,
                        "event: stage\ndata: {\"stage\":\"CONTEXT_BUILD\",\"progress\":20,\"detail\":\"x\"}\n\n"
                                + "event: done\ndata: " + DONE_PAYLOAD + "\n\n"));
        server.start();

        CollectingListener listener = new CollectingListener() {
            @Override
            public void onStage(ScanStageEvent event) {
                super.onStage(event);
                throw new IllegalStateException("监听器故意抛错");
            }
        };
        client.subscribeEvents("scan-1", listener);
        assertTrue(listener.terminal.await(5, TimeUnit.SECONDS), "监听器抛错后 done 应仍到达");
        assertNotNull(listener.report);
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

    private static class CollectingListener implements ScanEventListener {

        final List<ScanStageEvent> stages = new CopyOnWriteArrayList<>();

        final CountDownLatch terminal = new CountDownLatch(1);

        volatile ScanReport report;

        volatile int errorCode = -1;

        @Override
        public void onStage(ScanStageEvent event) {
            stages.add(event);
        }

        @Override
        public void onDone(ScanReport report) {
            this.report = report;
            terminal.countDown();
        }

        @Override
        public void onError(int code, String message) {
            this.errorCode = code;
            terminal.countDown();
        }
    }
}
