package cn.csu.crc.jetbrains.service;

/**
 * 业务异常，携带后端错误码（1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统）。
 */
public class ApiException extends RuntimeException {

    private final int code;

    public ApiException(int code, String message) {
        super(message);
        this.code = code;
    }

    public ApiException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
