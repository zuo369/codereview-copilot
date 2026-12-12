package cn.csu.crc.gateway.model;

/**
 * 任务失败事件（契约 SSE error 事件）。
 *
 * @param code    错误码：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统
 * @param message 面向用户的错误说明
 */
public record AgentErrorEvent(int code, String message) {
}
