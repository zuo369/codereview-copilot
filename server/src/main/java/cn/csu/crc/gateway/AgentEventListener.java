package cn.csu.crc.gateway;

import cn.csu.crc.gateway.model.AgentErrorEvent;
import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.gateway.model.AgentReviewResult;
import cn.csu.crc.gateway.model.AgentStageEvent;

/**
 * 阶段事件监听器：与 Agent 服务 SSE 事件（stage / finding / done / error）一一对应。
 *
 * <p>回调运行在网关内部线程，实现方应尽快返回、不得阻塞；
 * 监听器抛出的异常会被网关捕获并忽略，不影响其他订阅者。
 * 收到 {@link #onDone} 或 {@link #onError} 后该任务不会再派发事件。
 */
public interface AgentEventListener {

    /** 阶段进度，如 {@code CONTEXT_BUILD / 25 / 构建仓库状态与上下文}。 */
    void onStage(AgentStageEvent event);

    /** 单条评审意见（可多次回调，实现流式回显）。 */
    void onFinding(AgentFinding finding);

    /** 任务完成，携带最终结构化结果。 */
    void onDone(AgentReviewResult result);

    /** 任务失败，code 分段见契约：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统。 */
    void onError(AgentErrorEvent error);

    /** 心跳（服务端每 15s 推送，默认忽略）。 */
    default void onPing() {
    }
}
