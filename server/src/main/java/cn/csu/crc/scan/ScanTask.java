package cn.csu.crc.scan;

import cn.csu.crc.scan.model.ScanCreateRequest;
import cn.csu.crc.scan.model.ScanReport;
import cn.csu.crc.scan.model.ScanStageEvent;
import cn.csu.crc.scan.model.ScanTaskView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 扫描任务领域对象：状态机约束 + 进度事件日志（回放）+ 监听器广播。
 *
 * <p>事件回放与监听器注册同为 synchronized，保证迟到订阅者收到从任务创建以来的
 * 完整事件序列且不漏不重（与 MockAgentGateway 的事件模型一致）。
 */
public final class ScanTask {

    private static final int INITIAL_PROGRESS = 5;

    private final String scanId;
    private final ScanCreateRequest request;
    private final long createdAt = System.currentTimeMillis();

    private ScanStatus status = ScanStatus.QUEUED;
    private int progress = INITIAL_PROGRESS;
    private ScanReport report;
    private Integer errorCode;
    private String errorMessage;

    private final List<Consumer<ScanEventListener>> eventLog = new ArrayList<>();
    private final List<ScanEventListener> listeners = new ArrayList<>();

    public ScanTask(String scanId, ScanCreateRequest request) {
        this.scanId = scanId;
        this.request = request;
        dispatch(listener -> listener.onStage(
                new ScanStageEvent(ScanStatus.QUEUED.name(), INITIAL_PROGRESS, "任务已创建，等待调度")));
    }

    public String scanId() {
        return scanId;
    }

    public ScanCreateRequest request() {
        return request;
    }

    public long createdAt() {
        return createdAt;
    }

    public synchronized ScanStatus status() {
        return status;
    }

    public synchronized ScanReport report() {
        return report;
    }

    /**
     * 推进阶段（严格按状态机，非法迁移视为内部错误抛出）。
     * 由 ScanGateway 的阶段事件驱动。
     *
     * <p>同阶段事件视为进度细化：progress 前移时更新并派发，不换状态；
     * progress 未前移（如 Agent 回放 {@code QUEUED}）则幂等忽略。
     */
    public synchronized void advance(ScanStatus next, int progress, String detail) {
        if (next == null) {
            throw new IllegalArgumentException("next 不能为 null（" + scanId + "）");
        }
        if (next == status) {
            int target = clamp(progress);
            if (target <= this.progress) {
                return; // 迟到/重复事件：忽略
            }
            this.progress = target;
            int snapshot = target;
            dispatch(listener -> listener.onStage(
                    new ScanStageEvent(next.name(), snapshot, detail)));
            return;
        }
        if (!status.canTransitionTo(next)) {
            throw new IllegalStateException(
                    "非法状态迁移：" + scanId + " " + status + " → " + next);
        }
        this.status = next;
        this.progress = clamp(progress);
        // 捕获当前快照：回放执行 lambda 时字段可能已被后续阶段覆盖
        int snapshot = this.progress;
        dispatch(listener -> listener.onStage(
                new ScanStageEvent(next.name(), snapshot, detail)));
    }

    /** 任务完成：仅允许从 REPORTING 进入，携带聚合报告。 */
    public synchronized void complete(ScanReport report) {
        if (status != ScanStatus.REPORTING) {
            throw new IllegalStateException(
                    "非法完成：任务须处于 REPORTING 才能完成，当前 " + status + "（" + scanId + "）");
        }
        this.status = ScanStatus.DONE;
        this.progress = 100;
        this.report = report;
        dispatch(listener -> listener.onDone(report));
    }

    /** 任务失败：任意非终态可进入；重复失败调用被忽略。 */
    public synchronized void fail(int code, String message) {
        if (status.isTerminal()) {
            return;
        }
        this.status = ScanStatus.FAILED;
        this.errorCode = code;
        this.errorMessage = message;
        dispatch(listener -> listener.onError(code, message));
    }

    /** 订阅事件：先回放历史事件，再接收后续实时事件。 */
    public synchronized void subscribe(ScanEventListener listener) {
        for (Consumer<ScanEventListener> action : eventLog) {
            notifySafely(listener, action);
        }
        listeners.add(listener);
    }

    public synchronized ScanTaskView view() {
        return new ScanTaskView(scanId, status, progress, report, errorCode, errorMessage);
    }

    private synchronized void dispatch(Consumer<ScanEventListener> action) {
        eventLog.add(action);
        for (ScanEventListener listener : listeners) {
            notifySafely(listener, action);
        }
    }

    private static void notifySafely(ScanEventListener listener, Consumer<ScanEventListener> action) {
        try {
            action.accept(listener);
        } catch (RuntimeException ignored) {
            // 监听器异常不影响其他订阅者
        }
    }

    private static int clamp(int progress) {
        return Math.max(0, Math.min(100, progress));
    }
}
