package cn.csu.crc.auth.dto;

/**
 * 登录响应：JWT 与用户基本信息。
 *
 * @param accessToken      签发好的 JWT
 * @param tokenType        固定 Bearer，放入 Authorization 头
 * @param expiresInSeconds 有效期（秒）
 * @param user             当前用户信息
 */
public record LoginResponse(String accessToken, String tokenType, long expiresInSeconds, UserProfile user) {

    /** 用户公开信息（不含任何密码字段） */
    public record UserProfile(Long id, String username, String email) {
    }
}
