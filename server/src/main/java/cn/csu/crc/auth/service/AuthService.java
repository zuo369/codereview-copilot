package cn.csu.crc.auth.service;

import cn.csu.crc.auth.domain.ApiToken;
import cn.csu.crc.auth.domain.User;
import cn.csu.crc.auth.dto.LoginResponse;
import cn.csu.crc.auth.dto.TokenCreatedResponse;
import cn.csu.crc.auth.dto.TokenSummary;
import cn.csu.crc.auth.mapper.ApiTokenMapper;
import cn.csu.crc.auth.mapper.UserMapper;
import cn.csu.crc.auth.security.AuthPrincipal;
import cn.csu.crc.auth.security.JwtService;
import cn.csu.crc.auth.security.TokenHasher;
import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;

/**
 * 认证业务：登录（JWT 签发）、插件设备令牌（仅存 SHA-256 哈希）。
 */
@Slf4j
@Service
public class AuthService {

    /** 设备令牌明文前缀，用于与 JWT 区分 */
    public static final String DEVICE_TOKEN_PREFIX = "crc_";

    /** 用户不存在时仍做一次哈希比对，消除用户名枚举的时间差 */
    private static final String DUMMY_HASH =
            "$2a$10$eHbK70L2Gundg2wiCmKC4eOe1UDI2HAMgEDNydzA9xj7KKQLaWO0W";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserMapper userMapper;
    private final ApiTokenMapper apiTokenMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserMapper userMapper,
                       ApiTokenMapper apiTokenMapper,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService) {
        this.userMapper = userMapper;
        this.apiTokenMapper = apiTokenMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    /** 账号密码登录：BCrypt 校验通过后签发 JWT。 */
    public LoginResponse login(String username, String password) {
        User user = userMapper.findByUsername(username);
        String passwordHash = user != null ? user.getPasswordHash() : DUMMY_HASH;
        boolean matched = passwordEncoder.matches(password, passwordHash);
        if (user == null || !matched) {
            throw new BizException(ErrorCode.LOGIN_FAILED);
        }
        String token = jwtService.generate(user.getId(), user.getUsername());
        return new LoginResponse(token, "Bearer", jwtService.expiresInSeconds(),
                new LoginResponse.UserProfile(user.getId(), user.getUsername(), user.getEmail()));
    }

    /** 创建设备令牌：明文仅返回一次，数据库只存哈希。 */
    public TokenCreatedResponse createDeviceToken(Long userId, String name, Integer expiresInDays) {
        String plaintext = DEVICE_TOKEN_PREFIX + HexFormat.of().formatHex(randomBytes(32));

        ApiToken token = new ApiToken();
        token.setUserId(userId);
        token.setName(name);
        token.setTokenHash(TokenHasher.sha256Hex(plaintext));
        token.setExpiresAt(expiresInDays == null ? null : LocalDateTime.now().plusDays(expiresInDays));
        apiTokenMapper.insert(token);

        return new TokenCreatedResponse(token.getId(), token.getName(), plaintext, token.getExpiresAt());
    }

    /** 当前用户的令牌列表（脱敏）。 */
    public List<TokenSummary> listTokens(Long userId) {
        return apiTokenMapper.findByUserId(userId).stream()
                .map(t -> new TokenSummary(t.getId(), t.getName(), t.getExpiresAt()))
                .toList();
    }

    /** 吊销令牌：仅限本人，不存在返回 2004，越权返回 1004。 */
    public void revokeToken(Long userId, Long tokenId) {
        ApiToken token = apiTokenMapper.findById(tokenId);
        if (token == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "令牌不存在");
        }
        if (!token.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        apiTokenMapper.deleteById(tokenId);
    }

    /** 校验设备令牌明文：查哈希、判过期；认证过滤器使用。 */
    public AuthPrincipal resolveDeviceToken(String plaintext) {
        ApiToken token = apiTokenMapper.findByTokenHash(TokenHasher.sha256Hex(plaintext));
        if (token == null) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        if (token.getExpiresAt() != null && token.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED);
        }
        return new AuthPrincipal(token.getUserId(), null, AuthPrincipal.AuthType.DEVICE_TOKEN);
    }

    private byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }
}
