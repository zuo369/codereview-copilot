package cn.csu.crc.auth.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建插件设备令牌请求（POST /api/v1/auth/tokens）。
 *
 * @param name          令牌名称（设备/用途）
 * @param expiresInDays 有效天数；null 表示长期有效
 */
public record TokenCreateRequest(
        @NotBlank(message = "令牌名称不能为空")
        @Size(max = 64, message = "令牌名称长度不能超过 64")
        String name,

        @Min(value = 1, message = "有效天数至少为 1")
        @Max(value = 3650, message = "有效天数不能超过 3650")
        Integer expiresInDays) {
}
