package cn.csu.crc.common.api;

import cn.csu.crc.common.error.ErrorCode;

/**
 * 统一响应体，契约见 shared/contracts/review.schema.json 的 ApiResponse 定义。
 *
 * <p>结构固定为 {@code {code, message, data}}：{@code code=0} 表示成功，
 * 非 0 错误码分段见 {@link ErrorCode}（1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统）。</p>
 *
 * @param <T> 业务数据类型
 */
public class ApiResponse<T> {

    private final int code;
    private final String message;
    private final T data;

    private ApiResponse(int code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    /** 成功响应（携带数据）。 */
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(ErrorCode.SUCCESS.getCode(), ErrorCode.SUCCESS.getMessage(), data);
    }

    /** 成功响应（无数据）。 */
    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(ErrorCode.SUCCESS.getCode(), ErrorCode.SUCCESS.getMessage(), null);
    }

    /** 失败响应：使用错误码默认提示。 */
    public static <T> ApiResponse<T> fail(ErrorCode errorCode) {
        return new ApiResponse<>(errorCode.getCode(), errorCode.getMessage(), null);
    }

    /** 失败响应：覆盖提示信息（用于携带具体校验原因）。 */
    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message) {
        return new ApiResponse<>(errorCode.getCode(), message != null ? message : errorCode.getMessage(), null);
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public T getData() {
        return data;
    }
}
