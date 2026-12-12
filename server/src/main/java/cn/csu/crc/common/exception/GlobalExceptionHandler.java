package cn.csu.crc.common.exception;

import cn.csu.crc.common.api.ApiResponse;
import cn.csu.crc.common.error.ErrorCode;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * 全局异常处理：把所有异常收敛为统一响应体 {@code {code, message, data}}。
 *
 * <p>HTTP 状态码由 {@link ErrorCode#getHttpStatus()} 决定，响应体中的 {@code code} 与错误码枚举一致，
 * 便于 IDE 插件与 Web 端统一按业务错误码处理。</p>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 业务异常：按错误码映射 HTTP 状态，5xx 记录 error 日志、4xx 记录 warn 日志。 */
    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBizException(BizException e) {
        ErrorCode errorCode = e.getErrorCode();
        if (errorCode.getHttpStatus().is5xxServerError()) {
            log.error("业务异常(服务端) code={} message={}", errorCode.getCode(), e.getMessage(), e);
        } else {
            log.warn("业务异常 code={} message={}", errorCode.getCode(), e.getMessage());
        }
        return build(errorCode, e.getMessage());
    }

    /** 请求体 DTO 校验失败（@Valid @RequestBody）与表单绑定失败。 */
    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ResponseEntity<ApiResponse<Void>> handleBindException(BindException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .collect(Collectors.joining("; "));
        log.warn("参数校验失败 {}", detail);
        return build(ErrorCode.PARAM_INVALID, detail.isEmpty() ? null : detail);
    }

    /** 方法参数约束失败（@Validated 类上的 @RequestParam / @PathVariable 校验）。 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException e) {
        String detail = e.getConstraintViolations().stream()
                .map(v -> v.getPropertyPath() + " " + v.getMessage())
                .collect(Collectors.joining("; "));
        log.warn("参数约束失败 {}", detail);
        return build(ErrorCode.PARAM_INVALID, detail.isEmpty() ? null : detail);
    }

    /** 缺少必要的查询参数。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParameter(MissingServletRequestParameterException e) {
        String detail = e.getParameterName() + " 不能为空";
        log.warn("缺少必要参数 {}", e.getParameterName());
        return build(ErrorCode.PARAM_MISSING, detail);
    }

    /** 查询参数类型不匹配（如日期格式错误）：按参数错误 2001 返回，而非兜底 5000。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        String detail = e.getName() + " 参数格式不正确";
        log.warn("参数类型不匹配 {}={}", e.getName(), e.getValue());
        return build(ErrorCode.PARAM_INVALID, detail);
    }

    /** 请求体无法解析（JSON 格式错误、字段类型不匹配）。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleBodyUnreadable(HttpMessageNotReadableException e) {
        log.warn("请求体解析失败 {}", e.getMessage());
        return build(ErrorCode.BODY_UNREADABLE, null);
    }

    /** 不支持的 Content-Type。 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        log.warn("不支持的 Content-Type {}", e.getContentType());
        return build(ErrorCode.PARAM_INVALID, "不支持的 Content-Type：" + e.getContentType());
    }

    /** 路径不存在（Spring Boot 3.2 对未匹配路由抛出 NoResourceFoundException）。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException e) {
        log.warn("资源不存在 {}", e.getResourcePath());
        return build(ErrorCode.RESOURCE_NOT_FOUND, null);
    }

    /** 请求方法不支持。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("不支持的请求方法 {}", e.getMethod());
        return build(ErrorCode.METHOD_NOT_ALLOWED, null);
    }

    /** 兜底：未预期异常，记录完整堆栈，对外不泄露内部细节。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception e) {
        log.error("未处理异常", e);
        return build(ErrorCode.INTERNAL_ERROR, null);
    }

    private ResponseEntity<ApiResponse<Void>> build(ErrorCode errorCode, String message) {
        return ResponseEntity.status(errorCode.getHttpStatus()).body(ApiResponse.fail(errorCode, message));
    }
}
