package cn.csu.crc.auth.security;

/**
 * 已认证的请求主体，随请求生命周期存放于 {@link UserContext}。
 *
 * @param userId   用户 ID
 * @param username 登录名；设备令牌认证时为 null（令牌只关联 userId）
 * @param authType 认证方式
 */
public record AuthPrincipal(Long userId, String username, AuthType authType) {

    /** 认证方式：Web/接口用 JWT，插件用设备令牌 */
    public enum AuthType {
        JWT,
        DEVICE_TOKEN
    }
}
