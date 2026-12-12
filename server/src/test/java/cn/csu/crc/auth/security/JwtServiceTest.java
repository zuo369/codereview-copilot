package cn.csu.crc.auth.security;

import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JWT 签发与解析测试：载荷往返、篡改识别、过期区分（固定时钟构造过期令牌）。
 */
class JwtServiceTest {

    private JwtProperties properties;

    @BeforeEach
    void setUp() {
        properties = new JwtProperties();
        properties.setSecret("unit-test-secret");
        properties.setExpireMinutes(60);
    }

    @Test
    void generateAndParseShouldRoundTripClaims() {
        JwtService service = new JwtService(properties, Clock.systemUTC());

        String token = service.generate(42L, "alice");
        JwtService.JwtPayload payload = service.parse(token);

        assertThat(payload.userId()).isEqualTo(42L);
        assertThat(payload.username()).isEqualTo("alice");
        assertThat(service.expiresInSeconds()).isEqualTo(3600);
        assertThat(token.split("\\.")).hasSize(3);
    }

    @Test
    void tamperedTokenShouldFailWith1002() {
        JwtService service = new JwtService(properties, Clock.systemUTC());
        String tampered = service.generate(1L, "bob") + "x";

        assertThatThrownBy(() -> service.parse(tampered))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOKEN_INVALID));
    }

    @Test
    void garbageTokenShouldFailWith1002() {
        JwtService service = new JwtService(properties, Clock.systemUTC());

        assertThatThrownBy(() -> service.parse("not-a-jwt-at-all"))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOKEN_INVALID));
    }

    @Test
    void expiredTokenShouldFailWith1003() {
        // 用两小时前的固定时钟签发（有效期 60 分钟），令牌天然处于过期状态
        Clock twoHoursAgo = Clock.fixed(Instant.now().minusSeconds(7200), ZoneOffset.UTC);
        String expired = new JwtService(properties, twoHoursAgo).generate(3L, "carol");

        JwtService current = new JwtService(properties, Clock.systemUTC());
        assertThatThrownBy(() -> current.parse(expired))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOKEN_EXPIRED));
    }
}
