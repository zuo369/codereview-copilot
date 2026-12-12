package cn.csu.crc.scan;

import cn.csu.crc.scan.model.ScanCreateRequest;
import cn.csu.crc.scan.model.ScanPageView;
import cn.csu.crc.scan.model.ScanReport;
import cn.csu.crc.scan.model.ScanStageEvent;
import cn.csu.crc.scan.model.ScanTaskView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 扫描服务全链路：创建 → 阶段推进 → 报告聚合 / 失败降级。 */
class InMemoryScanServiceTest {

    private MockScanGateway gateway;

    private InMemoryScanService service;

    @BeforeEach
    void setUp() {
        gateway = new MockScanGateway(30L); // 阶段间隔压到 30ms，加速测试
        service = new InMemoryScanService(gateway);
    }

    @AfterEach
    void tearDown() {
        gateway.shutdown();
    }

    /** 事件收集器：记录阶段序列，并在终态释放 latch。 */
    private static final class CollectingListener implements ScanEventListener {

        final List<String> stages = new CopyOnWriteArrayList<>();
        final List<Integer> progresses = new CopyOnWriteArrayList<>();
        final CountDownLatch terminal = new CountDownLatch(1);
        final AtomicReference<ScanReport> report = new AtomicReference<>();
        final AtomicReference<int[]> error = new AtomicReference<>();

        @Override
        public void onStage(ScanStageEvent event) {
            stages.add(event.stage());
            progresses.add(event.progress());
        }

        @Override
        public void onDone(ScanReport doneReport) {
            report.set(doneReport);
            terminal.countDown();
        }

        @Override
        public void onError(int code, String message) {
            error.set(new int[]{code});
            terminal.countDown();
        }

        void awaitTerminal() throws InterruptedException {
            assertTrue(terminal.await(5, TimeUnit.SECONDS), "扫描任务未在 5s 内到达终态");
        }
    }

    @Test
    void fullScanFlowAggregatesReport() throws Exception {
        ScanTaskView created = service.createScan(
                new ScanCreateRequest("https://example.com/repo.git", "main", null));
        // 任务为异步推进：创建返回时可能已越过 QUEUED，仅要求未到终态
        assertFalse(created.status().isTerminal());
        assertNotNull(created.scanId());

        CollectingListener listener = new CollectingListener();
        service.subscribe(created.scanId(), listener);
        listener.awaitTerminal();

        // 阶段事件序列完整且有序（QUEUED 为任务创建时的初始事件）
        assertEquals(List.of("QUEUED", "CONTEXT_BUILD", "ANALYZING", "REPORTING"), listener.stages);
        // 完成后报告已聚合
        ScanReport report = listener.report.get();
        assertNotNull(report, "应收到 done 事件");
        assertEquals(4, report.findings().size());
        assertEquals(2L, report.byFile().get("src/main/App.java"));
        assertEquals(1L, report.bySeverity().get("BLOCKER"));
        assertEquals("共发现 4 个问题（1 阻断 / 1 严重 / 1 次要 / 1 提示）", report.summary());

        // 轮询降级接口返回最终状态
        ScanTaskView view = service.getTask(created.scanId());
        assertEquals(ScanStatus.DONE, view.status());
        assertEquals(100, view.progress());
        assertNotNull(view.report());
        assertEquals(report.summary(), view.summary());
    }

    @Test
    void lateSubscriberGetsFullReplay() throws Exception {
        ScanTaskView created = service.createScan(
                new ScanCreateRequest("https://example.com/repo.git", null, null));

        // 先等任务跑完，再订阅：应只靠回放拿到完整事件序列
        CollectingListener first = new CollectingListener();
        service.subscribe(created.scanId(), first);
        first.awaitTerminal();

        CollectingListener late = new CollectingListener();
        service.subscribe(created.scanId(), late);
        assertEquals(List.of("QUEUED", "CONTEXT_BUILD", "ANALYZING", "REPORTING"), late.stages);
        // 回放快照校验：progress 必须是事件发生时的值，而非任务最终值
        assertEquals(List.of(5, 20, 50, 85), late.progresses);
        assertNotNull(late.report.get());
    }

    @Test
    void invalidRepositoryFailsWithErrorCode() throws Exception {
        ScanTaskView created = service.createScan(
                new ScanCreateRequest("https://invalid.example.com/repo.git", "main", null));

        CollectingListener listener = new CollectingListener();
        service.subscribe(created.scanId(), listener);
        listener.awaitTerminal();

        assertNotNull(listener.error.get(), "应收到 error 事件");
        assertEquals(5001, listener.error.get()[0]);
        ScanTaskView view = service.getTask(created.scanId());
        assertEquals(ScanStatus.FAILED, view.status());
        assertEquals(5001, view.errorCode());
    }

    @Test
    void submitFailureMarksTaskFailed() {
        ScanGateway brokenGateway = new ScanGateway() {
            @Override
            public String submitScan(ScanCreateRequest request) {
                throw new IllegalStateException("agent service down");
            }

            @Override
            public void subscribeEvents(String agentScanId, ScanEventListener listener) {
            }
        };
        InMemoryScanService brokenService = new InMemoryScanService(brokenGateway);
        ScanTaskView view = brokenService.createScan(
                new ScanCreateRequest("https://example.com/repo.git", null, null));
        assertEquals(ScanStatus.FAILED, view.status());
        assertEquals(5002, view.errorCode());
    }

    @Test
    void agentReplayQueuedStageIsIdempotent() throws Exception {
        // Agent 侧事件流从 QUEUED 开始回放（与 server 本地初始事件重复）：应幂等忽略、不中断流程；
        // 同阶段进度细化（CONTEXT_BUILD 20 → 30）应作为新事件记录
        ScanGateway replayingGateway = new ScanGateway() {
            @Override
            public String submitScan(ScanCreateRequest request) {
                return "agent-1";
            }

            @Override
            public void subscribeEvents(String agentScanId, ScanEventListener listener) {
                listener.onStage(new ScanStageEvent("QUEUED", 5, "任务已创建"));
                listener.onStage(new ScanStageEvent("CONTEXT_BUILD", 20, "拉取仓库"));
                listener.onStage(new ScanStageEvent("CONTEXT_BUILD", 30, "文件清单就绪"));
                listener.onStage(new ScanStageEvent("ANALYZING", 50, "分批扫描"));
                listener.onStage(new ScanStageEvent("REPORTING", 85, "汇总结果"));
                listener.onDone(ScanReportAggregator.aggregate(List.of()));
            }
        };
        InMemoryScanService replayService = new InMemoryScanService(replayingGateway);
        ScanTaskView created = replayService.createScan(
                new ScanCreateRequest("https://example.com/repo.git", null, null));

        assertEquals(ScanStatus.DONE, replayService.getTask(created.scanId()).status());
        assertNotNull(replayService.getTask(created.scanId()).report());

        CollectingListener listener = new CollectingListener();
        replayService.subscribe(created.scanId(), listener);
        listener.awaitTerminal();
        assertEquals(List.of("QUEUED", "CONTEXT_BUILD", "CONTEXT_BUILD", "ANALYZING", "REPORTING"),
                listener.stages);
        assertEquals(List.of(5, 20, 30, 50, 85), listener.progresses);
    }

    @Test
    void unknownTaskThrowsNotFound() {
        assertThrows(ScanNotFoundException.class, () -> service.getTask("no-such-scan"));
        assertThrows(ScanNotFoundException.class,
                () -> service.subscribe("no-such-scan", new CollectingListener()));
    }

    @Test
    void listScansReturnsNewestFirstWithPaging() throws Exception {
        ScanTaskView first = service.createScan(
                new ScanCreateRequest("https://example.com/a.git", null, null));
        // 保证 createdAt 毫秒级区分，使倒序断言稳定
        Thread.sleep(5);
        ScanTaskView second = service.createScan(
                new ScanCreateRequest("https://example.com/b.git", null, null));

        ScanPageView page1 = service.listScans(1, 1);
        assertEquals(2, page1.total());
        assertEquals(second.scanId(), page1.list().get(0).scanId(), "最新任务应排在第一页首位");

        ScanPageView page2 = service.listScans(2, 1);
        assertEquals(first.scanId(), page2.list().get(0).scanId());

        // 超出末页：返回空列表而非报错
        assertTrue(service.listScans(9, 10).list().isEmpty());
    }

    @Test
    void listScansValidatesPageParams() {
        assertThrows(IllegalArgumentException.class, () -> service.listScans(0, 20));
        assertThrows(IllegalArgumentException.class, () -> service.listScans(1, 0));
        assertThrows(IllegalArgumentException.class, () -> service.listScans(1, 101));
    }
}
