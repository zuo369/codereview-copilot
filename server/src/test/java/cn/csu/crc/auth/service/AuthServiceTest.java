package cn.csu.crc.auth.service;

import cn.csu.crc.auth.domain.ApiToken;
import cn.csu.crc.auth.domain.User;
import cn.csu.crc.auth.dto.LoginResponse;
import cn.csu.crc.auth.dto.TokenCreatedResponse;
import cn.csu.crc.auth.dto.TokenSummary;
import cn.csu.crc.auth.mapper.ApiTokenMapper;
import cn.csu.crc.auth.mapper.UserMapper;
import cn.csu.crc.auth.security.AuthPrincipal;
import cn.csu.crc.auth.security.JwtProperties;
import cn.csu.crc.auth.security.JwtService;
import cn.csu.crc.auth.security.TokenHasher;
import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AuthService 单元测试：登录成功/失败、设备令牌哈希存储与生命周期、设备令牌校验。
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private ApiTokenMapper apiTokenMapper;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private JwtService jwtService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret("unit-test-secret");
        properties.setExpireMinutes(720);
        jwtService = new JwtService(properties, Clock.systemUTC());
        authService = new AuthService(userMapper, apiTokenMapper, passwordEncoder, jwtService);
    }

    @Test
    void loginShouldIssueParsableJwtForCorrectPassword() {
        User user = new User();
        user.setId(7L);
        user.setUsername("admin");
        user.setPasswordHash(passwordEncoder.encode("admin123"));
        user.setEmail("admin@example.com");
        when(userMapper.findByUsername("admin")).thenReturn(user);

        LoginResponse response = authService.login("admin", "admin123");

        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresInSeconds()).isEqualTo(43200);
        assertThat(response.user().id()).isEqualTo(7L);
        assertThat(response.user().email()).isEqualTo("admin@example.com");

        JwtService.JwtPayload payload = jwtService.parse(response.accessToken());
        assertThat(payload.userId()).isEqualTo(7L);
        assertThat(payload.username()).isEqualTo("admin");
    }

    @Test
    void loginShouldFailWith1005OnWrongPassword() {
        User user = new User();
        user.setId(7L);
        user.setUsername("admin");
        user.setPasswordHash(passwordEncoder.encode("admin123"));
        when(userMapper.findByUsername("admin")).thenReturn(user);

        assertThatThrownBy(() -> authService.login("admin", "wrong-pass"))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_FAILED));
    }

    @Test
    void loginShouldFailWith1005ForUnknownUser() {
        when(userMapper.findByUsername("ghost")).thenReturn(null);

        assertThatThrownBy(() -> authService.login("ghost", "whatever"))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LOGIN_FAILED));
    }

    @Test
    void createDeviceTokenShouldReturnPlaintextOnceAndStoreOnlyHash() {
        when(apiTokenMapper.insert(any(ApiToken.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, ApiToken.class).setId(9L);
            return 1;
        });

        TokenCreatedResponse response = authService.createDeviceToken(7L, "JetBrains", 30);

        assertThat(response.token()).startsWith(AuthService.DEVICE_TOKEN_PREFIX);
        assertThat(response.token()).hasSize(AuthService.DEVICE_TOKEN_PREFIX.length() + 64);
        assertThat(response.expiresAt()).isNotNull();

        ArgumentCaptor<ApiToken> captor = ArgumentCaptor.forClass(ApiToken.class);
        verify(apiTokenMapper).insert(captor.capture());
        ApiToken stored = captor.getValue();
        assertThat(stored.getUserId()).isEqualTo(7L);
        assertThat(stored.getTokenHash())
                .hasSize(64)
                .isEqualTo(TokenHasher.sha256Hex(response.token()))
                .isNotEqualTo(response.token());
    }

    @Test
    void createDeviceTokenWithoutDaysShouldNeverExpire() {
        when(apiTokenMapper.insert(any(ApiToken.class))).thenReturn(1);

        TokenCreatedResponse response = authService.createDeviceToken(7L, "CLI", null);

        assertThat(response.expiresAt()).isNull();
    }

    @Test
    void listTokensShouldMapToSummaries() {
        ApiToken token = new ApiToken();
        token.setId(3L);
        token.setName("VS Code");
        token.setTokenHash("a".repeat(64));
        when(apiTokenMapper.findByUserId(7L)).thenReturn(List.of(token));

        List<TokenSummary> summaries = authService.listTokens(7L);

        assertThat(summaries).containsExactly(new TokenSummary(3L, "VS Code", null));
    }

    @Test
    void revokeShouldFailWith2004WhenTokenMissing() {
        when(apiTokenMapper.findById(99L)).thenReturn(null);

        assertThatThrownBy(() -> authService.revokeToken(7L, 99L))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
        verify(apiTokenMapper, never()).deleteById(99L);
    }

    @Test
    void revokeShouldFailWith1004WhenTokenBelongsToAnotherUser() {
        ApiToken token = new ApiToken();
        token.setId(5L);
        token.setUserId(8L);
        when(apiTokenMapper.findById(5L)).thenReturn(token);

        assertThatThrownBy(() -> authService.revokeToken(7L, 5L))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        verify(apiTokenMapper, never()).deleteById(5L);
    }

    @Test
    void revokeShouldDeleteOwnToken() {
        ApiToken token = new ApiToken();
        token.setId(5L);
        token.setUserId(7L);
        when(apiTokenMapper.findById(5L)).thenReturn(token);

        authService.revokeToken(7L, 5L);

        verify(apiTokenMapper).deleteById(5L);
    }

    @Test
    void resolveDeviceTokenShouldReturnPrincipalForValidToken() {
        String plaintext = "crc_" + "b".repeat(64);
        ApiToken token = new ApiToken();
        token.setId(1L);
        token.setUserId(7L);
        token.setExpiresAt(LocalDateTime.now().plusDays(1));
        when(apiTokenMapper.findByTokenHash(TokenHasher.sha256Hex(plaintext))).thenReturn(token);

        AuthPrincipal principal = authService.resolveDeviceToken(plaintext);

        assertThat(principal.userId()).isEqualTo(7L);
        assertThat(principal.username()).isNull();
        assertThat(principal.authType()).isEqualTo(AuthPrincipal.AuthType.DEVICE_TOKEN);
    }

    @Test
    void resolveDeviceTokenShouldFailWith1002WhenUnknown() {
        when(apiTokenMapper.findByTokenHash(any())).thenReturn(null);

        assertThatThrownBy(() -> authService.resolveDeviceToken("crc_unknown"))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOKEN_INVALID));
    }

    @Test
    void resolveDeviceTokenShouldFailWith1003WhenExpired() {
        String plaintext = "crc_" + "c".repeat(64);
        ApiToken token = new ApiToken();
        token.setUserId(7L);
        token.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        when(apiTokenMapper.findByTokenHash(TokenHasher.sha256Hex(plaintext))).thenReturn(token);

        assertThatThrownBy(() -> authService.resolveDeviceToken(plaintext))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOKEN_EXPIRED));
    }
}
