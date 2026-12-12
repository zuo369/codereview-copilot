package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 统一响应体 {@code {code, message, data}}，{@code code=0} 表示成功。
 *
 * <p>契约见 {@code shared/contracts/review.schema.json} 的 {@code ApiResponse} 定义；
 * 错误码分段：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统。</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ApiResponse<T>(int code, String message, T data) {

    public boolean isSuccess() {
        return code == 0;
    }
}
