package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 当前认证主体（GET /api/v1/auth/me 的 {@code data}），用于设置页“测试连接”。
 *
 * @param username 设备令牌认证时为 null
 * @param authType JWT 或 DEVICE_TOKEN
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MeInfo(Long userId, String username, String authType) {
}
