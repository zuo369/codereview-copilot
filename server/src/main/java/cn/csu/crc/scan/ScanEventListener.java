package cn.csu.crc.scan;

import cn.csu.crc.scan.model.ScanReport;
import cn.csu.crc.scan.model.ScanStageEvent;

/**
 * 扫描事件监听器：与扫描 SSE 事件（stage / done / error）一一对应。
 *
 * <p>回调可能运行在网关内部线程，实现方应尽快返回、不得阻塞；
 * 监听器抛出的异常会被 {@link ScanTask} 捕获并忽略，不影响其他订阅者。
 * 收到 {@link #onDone} 或 {@link #onError} 后该任务不会再派发事件。
 */
public interface ScanEventListener {

    /** 阶段进度，如 {@code ANALYZING / 50 / 分批扫描与模型分析}。 */
    void onStage(ScanStageEvent event);

    /** 任务完成，携带聚合后的扫描报告。 */
    void onDone(ScanReport report);

    /** 任务失败，code 分段见契约：3xxx 任务、4xxx 模型服务、5xxx 系统。 */
    void onError(int code, String message);

    /** 心跳（与评审 SSE 一致，默认忽略）。 */
    default void onPing() {
    }
}
