package cn.csu.crc.gateway.model;

import java.util.List;

/**
 * 评审最终结果（契约 ReviewResult）。
 *
 * @param reviewId Agent 侧占位值为 0，后端转发时替换为自身 reviewId
 */
public record AgentReviewResult(long reviewId, List<AgentFinding> findings, String summary, AgentUsage usage) {
}
