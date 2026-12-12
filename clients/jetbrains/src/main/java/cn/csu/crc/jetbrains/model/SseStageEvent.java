package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * SSE {@code stage} 事件载荷：阶段进度。
 *
 * <p>阶段枚举：QUEUED → CONTEXT_BUILD → RAG_RETRIEVE → AGENT_REASONING → REVIEW_GENERATE → DONE / ERROR。</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SseStageEvent(String stage, int progress, String detail) {
}
