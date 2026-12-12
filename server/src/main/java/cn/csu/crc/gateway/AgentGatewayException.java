package cn.csu.crc.gateway;

/**
 * 网关异常：code 与契约 ApiResponse 错误码分段一致
 * （1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统）。
 */
public class AgentGatewayException extends RuntimeException {

    private final int code;

    public AgentGatewayException(int code, String message) {
        super(message);
        this.code = code;
    }

    public AgentGatewayException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
