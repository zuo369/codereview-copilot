package cn.csu.crc.jetbrains.service;

import cn.csu.crc.jetbrains.model.Finding;
import cn.csu.crc.jetbrains.model.ReviewResult;
import cn.csu.crc.jetbrains.model.SseErrorEvent;
import cn.csu.crc.jetbrains.model.SseStageEvent;

/**
 * SSE 事件回调，默认实现均为空，调用方按需覆写。
 *
 * <p>协议见 {@code shared/contracts/sse-events.md}：已知事件 stage / finding / done / error / ping，
 * 未知事件由客户端忽略。</p>
 */
public interface SseListener {

    /** 流连接建立成功（可用于刷新状态）。 */
    default void onStreamOpened() {
    }

    /** 阶段进度事件（QUEUED / CONTEXT_BUILD / RAG_RETRIEVE / AGENT_REASONING / REVIEW_GENERATE）。 */
    default void onStage(SseStageEvent event) {
    }

    /** 单条评审意见（流式增量）。 */
    default void onFinding(Finding finding) {
    }

    /** 评审完成，携带最终结果。 */
    default void onDone(ReviewResult result) {
    }

    /** 服务端错误事件（终态）。 */
    default void onError(SseErrorEvent error) {
    }

    /** 心跳，可忽略。 */
    default void onPing() {
    }

    /** 发生降级（重连或切换轮询）时的提示。 */
    default void onFallback(String reason) {
    }
}
