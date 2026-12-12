package cn.csu.crc.gateway.model;

/**
 * 单条评审意见（契约 Finding）。
 *
 * @param severity  BLOCKER / MAJOR / MINOR / INFO
 * @param category  BUG / SECURITY / PERFORMANCE / MAINTAINABILITY / STYLE
 * @param title     一句话问题描述（≤120 字符）
 * @param message   问题详情与依据
 * @param suggestion 修改建议
 * @param agentSource 产出该意见的 Agent 标识
 */
public record AgentFinding(
        String filePath,
        int startLine,
        int endLine,
        String severity,
        String category,
        String title,
        String message,
        String suggestion,
        String agentSource) {
}
