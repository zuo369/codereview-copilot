package cn.csu.crc.gateway.model;

/**
 * 模型调用用量（契约 Usage），cost 为估算费用（元）。
 */
public record AgentUsage(long promptTokens, long completionTokens, double cost, long durationMs) {
}
