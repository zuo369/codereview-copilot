package cn.csu.crc.auth.security;

import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;

/**
 * JWT 签发与解析（HS256）。
 *
 * <p>密钥由 {@code crc.jwt.secret} 经 SHA-256 派生，任意长度的配置值均可使用；
 * 解析失败区分 {@link ErrorCode#TOKEN_EXPIRED}（1003）与 {@link ErrorCode#TOKEN_INVALID}（1002）。</p>
 */
@Service
public class JwtService {

    private final SecretKey key;
    private final long expireMinutes;
    private final Clock clock;

    public JwtService(JwtProperties properties, Clock clock) {
        this.key = new SecretKeySpec(TokenHasher.sha256(properties.getSecret()), "HmacSHA256");
        this.expireMinutes = properties.getExpireMinutes();
        this.clock = clock;
    }

    /** 签发令牌：sub=userId，附加 username 声明。 */
    public String generate(Long userId, String username) {
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(expiresInSeconds());
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key)
                .compact();
    }

    /** 解析并校验令牌；过期抛 1003，非法/篡改抛 1002。 */
    public JwtPayload parse(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build()
                    .parseSignedClaims(token).getPayload();
            return new JwtPayload(Long.valueOf(claims.getSubject()), claims.get("username", String.class));
        } catch (ExpiredJwtException e) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED);
        } catch (JwtException | NumberFormatException e) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
    }

    public long expiresInSeconds() {
        return expireMinutes * 60;
    }

    /** 令牌载荷 */
    public record JwtPayload(Long userId, String username) {
    }
}
