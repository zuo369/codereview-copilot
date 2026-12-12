package cn.csu.crc.auth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * JWT 配置，前缀 {@code crc.jwt}（见 application.yml）。
 */
@Component
@ConfigurationProperties(prefix = "crc.jwt")
public class JwtProperties {

    /** 签名密钥明文，任意长度；内部经 SHA-256 派生为 HS256 密钥。生产必须用 JWT_SECRET 覆盖 */
    private String secret = "change-me-in-local";

    /** 令牌有效期（分钟） */
    private long expireMinutes = 720;

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public long getExpireMinutes() {
        return expireMinutes;
    }

    public void setExpireMinutes(long expireMinutes) {
        this.expireMinutes = expireMinutes;
    }
}
