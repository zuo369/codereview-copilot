package cn.csu.crc.auth.dto;

/**
 * 当前认证主体信息（GET /api/v1/auth/me），供客户端自测令牌有效性。
 *
 * @param userId   用户 ID
 * @param username 登录名；设备令牌认证时为 null
 * @param authType JWT 或 DEVICE_TOKEN
 */
public record MeResponse(Long userId, String username, String authType) {
}
