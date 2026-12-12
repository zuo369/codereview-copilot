package cn.csu.crc.auth.controller;

import cn.csu.crc.auth.dto.LoginRequest;
import cn.csu.crc.auth.dto.LoginResponse;
import cn.csu.crc.auth.dto.MeResponse;
import cn.csu.crc.auth.dto.TokenCreateRequest;
import cn.csu.crc.auth.dto.TokenCreatedResponse;
import cn.csu.crc.auth.dto.TokenSummary;
import cn.csu.crc.auth.security.AuthPrincipal;
import cn.csu.crc.auth.security.UserContext;
import cn.csu.crc.auth.service.AuthService;
import cn.csu.crc.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 认证接口，契约见架构说明书 5.2 节「认证」。
 *
 * <p>除 {@code POST /login} 外均需 Bearer 令牌（JWT 或设备令牌），当前用户取自 {@link UserContext}。</p>
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /** 账号密码登录，返回 JWT。 */
    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request.username(), request.password()));
    }

    /** 创建插件设备令牌（明文仅返回一次）。 */
    @PostMapping("/tokens")
    public ApiResponse<TokenCreatedResponse> createToken(@Valid @RequestBody TokenCreateRequest request) {
        AuthPrincipal principal = UserContext.require();
        return ApiResponse.ok(authService.createDeviceToken(principal.userId(), request.name(), request.expiresInDays()));
    }

    /** 当前用户的令牌列表（脱敏）。 */
    @GetMapping("/tokens")
    public ApiResponse<List<TokenSummary>> listTokens() {
        return ApiResponse.ok(authService.listTokens(UserContext.require().userId()));
    }

    /** 吊销令牌。 */
    @DeleteMapping("/tokens/{id}")
    public ApiResponse<Void> revokeToken(@PathVariable("id") Long id) {
        authService.revokeToken(UserContext.require().userId(), id);
        return ApiResponse.ok();
    }

    /** 自测辅助：返回当前令牌对应的用户与认证方式，供插件/Web 校验令牌有效性。 */
    @GetMapping("/me")
    public ApiResponse<MeResponse> me() {
        AuthPrincipal principal = UserContext.require();
        return ApiResponse.ok(new MeResponse(principal.userId(), principal.username(), principal.authType().name()));
    }
}
