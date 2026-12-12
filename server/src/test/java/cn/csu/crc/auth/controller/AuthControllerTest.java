package cn.csu.crc.auth.controller;

import cn.csu.crc.auth.dto.LoginResponse;
import cn.csu.crc.auth.dto.TokenCreatedResponse;
import cn.csu.crc.auth.security.AuthPrincipal;
import cn.csu.crc.auth.security.UserContext;
import cn.csu.crc.auth.service.AuthService;
import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import cn.csu.crc.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AuthController 契约测试：统一响应体形状、参数校验 2001、登录失败 1005、未认证 1001。
 */
class AuthControllerTest {

    private AuthService authService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void loginShouldReturnTokenInUnifiedEnvelope() throws Exception {
        when(authService.login("admin", "admin123")).thenReturn(new LoginResponse(
                "jwt-token", "Bearer", 43200,
                new LoginResponse.UserProfile(1L, "admin", "admin@example.com")));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.accessToken").value("jwt-token"))
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(43200))
                .andExpect(jsonPath("$.data.user.username").value("admin"));
    }

    @Test
    void blankPasswordShouldFailWith2001() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAM_INVALID.getCode()));
    }

    @Test
    void wrongCredentialsShouldFailWith1005() throws Exception {
        when(authService.login("admin", "bad")).thenThrow(new BizException(ErrorCode.LOGIN_FAILED));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"bad\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1005));
    }

    @Test
    void createTokenWithoutAuthenticationShouldFailWith1001() throws Exception {
        mockMvc.perform(post("/api/v1/auth/tokens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"JetBrains\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void createTokenShouldUseCurrentUserAndReturnPlaintextOnce() throws Exception {
        UserContext.set(new AuthPrincipal(5L, "admin", AuthPrincipal.AuthType.JWT));
        when(authService.createDeviceToken(eq(5L), eq("JetBrains"), isNull()))
                .thenReturn(new TokenCreatedResponse(9L, "JetBrains", "crc_plaintext", null));

        mockMvc.perform(post("/api/v1/auth/tokens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"JetBrains\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(9))
                .andExpect(jsonPath("$.data.token").value("crc_plaintext"));

        verify(authService).createDeviceToken(eq(5L), eq("JetBrains"), any());
    }
}
