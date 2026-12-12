package cn.csu.crc.scan;

import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.scan.model.ScanCreateRequest;
import cn.csu.crc.scan.model.ScanReport;
import cn.csu.crc.scan.model.ScanStageEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Mock 扫描网关：纯内存实现，按与真实 Agent 扫描服务一致的时序模拟一次仓库扫描，
 * 供全链路联调（Web 控制台发起 → 进度 SSE → 报告聚合）。
 *
 * <p>时序（阶段名与 {@link ScanStatus} 一致）：CONTEXT_BUILD(20) → ANALYZING(50)
 * → REPORTING(85) → done（携带 4 条示例问题，覆盖不同文件 / 类别 / 严重级别），
 * 每阶段间隔默认 200ms。仓库地址包含 {@code invalid} 时模拟拉取失败（error 5001）。
 *
 * <p>本类刻意不依赖 Spring 等框架，便于独立编译与单测；装配为 Bean 时建议
 * {@code destroyMethod = "shutdown"}。
 */
public class MockScanGateway implements ScanGateway {

    private static final long DEFAULT_STAGE_INTERVAL_MS = 200L;

    private static final List<StagePlan> STAGE_PLAN = List.of(
            new StagePlan("CONTEXT_BUILD", 20, "拉取仓库并构建知识图谱"),
            new StagePlan("ANALYZING", 50, "分批扫描与模型分析"),
            new StagePlan("REPORTING", 85, "聚合生成扫描报告"));

    private final long stageIntervalMs;

    private final Map<String, MockScanTask> tasks = new ConcurrentHashMap<>();

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "mock-scan-gateway");
        thread.setDaemon(true);
        return thread;
    });

    public MockScanGateway() {
        this(DEFAULT_STAGE_INTERVAL_MS);
    }

    /** @param stageIntervalMs 阶段间隔（毫秒），单测可调小 */
    public MockScanGateway(long stageIntervalMs) {
        this.stageIntervalMs = Math.max(1L, stageIntervalMs);
    }

    @Override
    public String submitScan(ScanCreateRequest request) {
        String taskId = UUID.randomUUID().toString().replace("-", "");
        MockScanTask task = new MockScanTask();
        tasks.put(taskId, task);
        scheduleTimeline(task, request);
        return taskId;
    }

    @Override
    public void subscribeEvents(String agentScanId, ScanEventListener listener) {
        MockScanTask task = tasks.get(agentScanId);
        if (task == null) {
            throw new IllegalStateException("扫描任务不存在：" + agentScanId);
        }
        task.addListener(listener);
    }

    /** 关闭调度线程（容器销毁时调用）。 */
    public void shutdown() {
        scheduler.shutdownNow();
    }

    private void scheduleTimeline(MockScanTask task, ScanCreateRequest request) {
        long delayMs = stageIntervalMs;
        for (StagePlan plan : STAGE_PLAN) {
            scheduler.schedule(
                    () -> task.dispatch(listener -> listener.onStage(
                            new ScanStageEvent(plan.stage(), plan.progress(), plan.detail()))),
                    delayMs, TimeUnit.MILLISECONDS);
            delayMs += stageIntervalMs;
        }

        boolean invalidRepo = request.repositoryUrl().toLowerCase(Locale.ROOT).contains("invalid");
        scheduler.schedule(() -> {
            if (invalidRepo) {
                task.dispatch(listener -> listener.onError(5001, "mock：无法拉取仓库 " + request.repositoryUrl()));
                return;
            }
            ScanReport report = ScanReportAggregator.aggregate(mockFindings());
            task.dispatch(listener -> listener.onDone(report));
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    private List<AgentFinding> mockFindings() {
        return List.of(
                new AgentFinding("src/main/App.java", 42, 44, "BLOCKER", "BUG",
                        "mock：疑似空指针解引用", "示例阻断问题：useAfterClose 场景下对象可能为 null。",
                        "在调用前判空或使用 Optional 封装。", "scan"),
                new AgentFinding("src/main/App.java", 88, 90, "MAJOR", "SECURITY",
                        "mock：SQL 拼接存在注入风险", "示例严重问题：字符串拼接构造 SQL 语句。",
                        "改用参数化查询（PreparedStatement）。", "scan"),
                new AgentFinding("src/service/UserService.java", 15, 15, "MINOR", "MAINTAINABILITY",
                        "mock：方法圈复杂度过高", "示例次要问题：单方法分支过多，建议拆分。",
                        "按职责拆分为多个私有方法。", "scan"),
                new AgentFinding("src/util/Strings.java", 7, 7, "INFO", "STYLE",
                        "mock：命名不符合规范", "示例提示：常量名建议全大写。",
                        "重命名为全大写常量。", "scan"));
    }

    private record StagePlan(String stage, int progress, String detail) {
    }

    /**
     * 单任务运行态：事件日志（供迟到订阅者回放）+ 监听器集合；
     * dispatch 与 addListener 同为 synchronized，保证「回放 + 注册」原子，不漏不重。
     */
    private static final class MockScanTask {

        private final List<Consumer<ScanEventListener>> eventLog = new ArrayList<>();
        private final List<ScanEventListener> listeners = new ArrayList<>();

        synchronized void dispatch(Consumer<ScanEventListener> action) {
            eventLog.add(action);
            for (ScanEventListener listener : listeners) {
                notifySafely(listener, action);
            }
        }

        synchronized void addListener(ScanEventListener listener) {
            for (Consumer<ScanEventListener> action : eventLog) {
                notifySafely(listener, action);
            }
            listeners.add(listener);
        }

        private static void notifySafely(ScanEventListener listener, Consumer<ScanEventListener> action) {
            try {
                action.accept(listener);
            } catch (RuntimeException ignored) {
                // 监听器异常不影响其他订阅者
            }
        }
    }
}
