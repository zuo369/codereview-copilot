package cn.csu.crc.gateway.mock;

import cn.csu.crc.gateway.AgentEventListener;
import cn.csu.crc.gateway.AgentGateway;
import cn.csu.crc.gateway.AgentGatewayException;
import cn.csu.crc.gateway.model.AgentErrorEvent;
import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.gateway.model.AgentReviewRequest;
import cn.csu.crc.gateway.model.AgentReviewResult;
import cn.csu.crc.gateway.model.AgentStageEvent;
import cn.csu.crc.gateway.model.AgentUsage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Mock 网关：纯内存实现，按与真实服务一致的事件时序模拟一次完整评审，
 * 供模块 B 在真实 Agent 服务接入前联调（行为对齐 shared/contracts/sse-events.md）。
 *
 * <p>本类刻意不依赖 Spring 等框架，便于独立编译与单测；
 * 模块 B 初始化 server 工程后，通过 {@code @Component} 或配置类 {@code @Bean}
 * 装配本类（作为 Bean 时建议 {@code destroyMethod = "shutdown"}）。
 *
 * <p>时序：QUEUED → CONTEXT_BUILD → RAG_RETRIEVE → AGENT_REASONING → REVIEW_GENERATE
 * → finding × 2 → done，每阶段间隔 200ms，总耗时约 1.6s。
 */
public class MockAgentGateway implements AgentGateway {

    private static final long STAGE_INTERVAL_MS = 200L;

    private static final List<StagePlan> STAGE_PLAN = List.of(
            new StagePlan("QUEUED", 5, "任务已入队，等待调度"),
            new StagePlan("CONTEXT_BUILD", 25, "构建仓库状态与上下文"),
            new StagePlan("RAG_RETRIEVE", 50, "知识图谱检索相关代码"),
            new StagePlan("AGENT_REASONING", 75, "多 Agent 推理中（ReAct + CoT）"),
            new StagePlan("REVIEW_GENERATE", 90, "生成结构化评审意见"));

    private final Map<String, MockTask> tasks = new ConcurrentHashMap<>();

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "mock-agent-gateway");
        thread.setDaemon(true);
        return thread;
    });

    @Override
    public String submitReview(AgentReviewRequest request) {
        String taskId = UUID.randomUUID().toString().replace("-", "");
        MockTask task = new MockTask();
        tasks.put(taskId, task);
        scheduleTimeline(task, request);
        return taskId;
    }

    @Override
    public void subscribeEvents(String agentTaskId, AgentEventListener listener) {
        requireTask(agentTaskId).addListener(listener);
    }

    @Override
    public AgentReviewResult fetchResult(String agentTaskId) {
        AgentReviewResult result = requireTask(agentTaskId).result;
        if (result == null) {
            throw new AgentGatewayException(3002, "任务尚未完成：" + agentTaskId);
        }
        return result;
    }

    /** 关闭调度线程（容器销毁时调用）。 */
    public void shutdown() {
        scheduler.shutdownNow();
    }

    private MockTask requireTask(String agentTaskId) {
        MockTask task = tasks.get(agentTaskId);
        if (task == null) {
            throw new AgentGatewayException(3001, "任务不存在：" + agentTaskId);
        }
        return task;
    }

    private void scheduleTimeline(MockTask task, AgentReviewRequest request) {
        long delayMs = STAGE_INTERVAL_MS;
        for (StagePlan plan : STAGE_PLAN) {
            AgentStageEvent event = new AgentStageEvent(plan.stage(), plan.progress(), plan.detail());
            scheduler.schedule(() -> task.dispatch(listener -> listener.onStage(event)), delayMs,
                    TimeUnit.MILLISECONDS);
            delayMs += STAGE_INTERVAL_MS;
        }

        List<AgentFinding> findings = mockFindings(request);
        for (AgentFinding finding : findings) {
            scheduler.schedule(() -> task.dispatch(listener -> listener.onFinding(finding)), delayMs,
                    TimeUnit.MILLISECONDS);
            delayMs += STAGE_INTERVAL_MS / 2;
        }

        long startedAt = System.currentTimeMillis();
        scheduler.schedule(() -> {
            AgentReviewResult result = new AgentReviewResult(
                    0L,
                    findings,
                    "共发现 " + findings.size() + " 个问题（mock 网关输出）",
                    new AgentUsage(1200, 300, 0.0, System.currentTimeMillis() - startedAt));
            task.result = result;
            task.dispatch(listener -> listener.onDone(result));
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    private List<AgentFinding> mockFindings(AgentReviewRequest request) {
        String path = "unknown";
        if (request != null && request.files() != null && !request.files().isEmpty()
                && request.files().get(0) != null) {
            path = request.files().get(0).path();
        }
        return List.of(
                new AgentFinding(path, 1, 1, "MINOR", "MAINTAINABILITY",
                        "mock：示例评审意见一", "这是 mock 网关产出的示例意见，用于联调 SSE 链路。",
                        "接入真实 AgentClient 后由模型推理结果替换。", "review-agent"),
                new AgentFinding(path, 1, 1, "INFO", "STYLE",
                        "mock：示例评审意见二", "第二条示例意见，验证同一任务可流式推送多条 finding。",
                        "无。", "review-agent"));
    }

    private record StagePlan(String stage, int progress, String detail) {
    }

    /**
     * 单任务运行态：事件日志（供迟到订阅者回放）+ 监听器集合。
     * dispatch 与 addListener 同为 synchronized，保证「回放 + 注册」原子，不漏不重。
     */
    private static final class MockTask {

        private final List<Consumer<AgentEventListener>> eventLog = new ArrayList<>();
        private final List<AgentEventListener> listeners = new ArrayList<>();
        private volatile AgentReviewResult result;

        synchronized void dispatch(Consumer<AgentEventListener> action) {
            eventLog.add(action);
            for (AgentEventListener listener : listeners) {
                notifySafely(listener, action);
            }
        }

        synchronized void addListener(AgentEventListener listener) {
            for (Consumer<AgentEventListener> action : eventLog) {
                notifySafely(listener, action);
            }
            listeners.add(listener);
        }

        private static void notifySafely(AgentEventListener listener, Consumer<AgentEventListener> action) {
            try {
                action.accept(listener);
            } catch (RuntimeException ignored) {
                // 监听器异常不影响其他订阅者（与契约「客户端不得因未知事件崩溃」对称保护）
            }
        }
    }
}
