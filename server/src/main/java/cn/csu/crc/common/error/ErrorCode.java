package cn.csu.crc.common.error;

import org.springframework.http.HttpStatus;

/**
 * 统一错误码，契约见 shared/contracts/sse-events.md 与架构说明书 5.1 节。
 *
 * <p>分段约定：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统。
 * SSE {@code error} 事件中的 {@code code} 与本枚举取值一致（如 4201 表示模型服务超时）。</p>
 */
public enum ErrorCode {

    /** 成功 */
    SUCCESS(0, "ok", HttpStatus.OK),

    // ---- 1xxx 认证 ----
    UNAUTHORIZED(1001, "未登录或令牌缺失", HttpStatus.UNAUTHORIZED),
    TOKEN_INVALID(1002, "令牌无效", HttpStatus.UNAUTHORIZED),
    TOKEN_EXPIRED(1003, "令牌已过期", HttpStatus.UNAUTHORIZED),
    FORBIDDEN(1004, "无权访问该资源", HttpStatus.FORBIDDEN),
    LOGIN_FAILED(1005, "用户名或密码错误", HttpStatus.UNAUTHORIZED),

    // ---- 2xxx 参数 ----
    PARAM_INVALID(2001, "请求参数不合法", HttpStatus.BAD_REQUEST),
    PARAM_MISSING(2002, "缺少必要参数", HttpStatus.BAD_REQUEST),
    BODY_UNREADABLE(2003, "请求体格式错误", HttpStatus.BAD_REQUEST),
    RESOURCE_NOT_FOUND(2004, "请求的资源不存在", HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED(2005, "不支持的请求方法", HttpStatus.METHOD_NOT_ALLOWED),
    RATE_LIMITED(2006, "请求过于频繁，请稍后重试", HttpStatus.TOO_MANY_REQUESTS),

    // ---- 3xxx 任务 ----
    TASK_NOT_FOUND(3001, "评审任务不存在", HttpStatus.NOT_FOUND),
    TASK_STATUS_ILLEGAL(3002, "当前任务状态不允许该操作", HttpStatus.CONFLICT),

    // ---- 4xxx 模型服务 ----
    AGENT_UNAVAILABLE(4001, "智能评审服务暂不可用", HttpStatus.SERVICE_UNAVAILABLE),
    MODEL_TIMEOUT(4201, "模型服务超时，请稍后重试", HttpStatus.GATEWAY_TIMEOUT),

    // ---- 5xxx 系统 ----
    INTERNAL_ERROR(5000, "系统内部错误", HttpStatus.INTERNAL_SERVER_ERROR);

    private final int code;
    private final String message;
    private final HttpStatus httpStatus;

    ErrorCode(int code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
