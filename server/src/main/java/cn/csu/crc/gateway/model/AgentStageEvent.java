package cn.csu.crc.gateway.model;

/**
 * 阶段进度事件（契约 SSE stage 事件）。
 *
 * @param stage    阶段枚举：QUEUED / CONTEXT_BUILD / RAG_RETRIEVE / AGENT_REASONING / REVIEW_GENERATE
 * @param progress 总进度 0-100
 * @param detail   面向用户的中文说明
 */
public record AgentStageEvent(String stage, int progress, String detail) {
}
