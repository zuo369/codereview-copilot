package cn.csu.crc.auth.security;

import cn.csu.crc.auth.domain.ApiToken;
import cn.csu.crc.auth.mapper.ApiTokenMapper;
import cn.csu.crc.auth.mapper.UserMapper;
import cn.csu.crc.auth.service.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * JwtAuthFilter 行为测试：缺失/无效/过期令牌的错误码、JWT 与设备令牌放行、白名单免认证、
 * SSE 路径的 query 令牌（仅 /stream 结尾生效）。
 */
class JwtAuthFilterTest {

    private static final String SECRET = "filter-test-secret";

    private JwtProperties properties;

    private JwtService jwtService;

    private ApiTokenMapper apiTokenMapper;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        properties = new JwtProperties();
        properties.setSecret(SECRET);
        properties.setExpireMinutes(60);
        jwtService = new JwtService(properties, Clock.systemUTC());

        UserMapper userMapper = mock(UserMapper.class);
        apiTokenMapper = mock(ApiTokenMapper.class);
        AuthService authService = new AuthService(userMapper, apiTokenMapper, new BCryptPasswordEncoder(), jwtService);
        JwtAuthFilter filter = new JwtAuthFilter(jwtService, authService, new AuthProperties(), new ObjectMapper());

        mockMvc = MockMvcBuilders.standaloneSetup(new StubController())
                .addFilter(filter)
                .build();
    }

    @Test
    void missingHeaderShouldReturn1001() throws Exception {
        mockMvc.perform(get("/secure"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void nonBearerHeaderShouldReturn1001() throws Exception {
        mockMvc.perform(get("/secure").header("Authorization", "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void invalidJwtShouldReturn1002() throws Exception {
        mockMvc.perform(get("/secure").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1002));
    }

    @Test
    void validJwtShouldPassAndExposePrincipal() throws Exception {
        String token = jwtService.generate(1L, "alice");

        mockMvc.perform(get("/secure").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().string("1:JWT:alice"));
    }

    @Test
    void expiredJwtShouldReturn1003() throws Exception {
        Clock twoHoursAgo = Clock.fixed(Instant.now().minusSeconds(7200), ZoneOffset.UTC);
        String expired = new JwtService(properties, twoHoursAgo).generate(1L, "alice");

        mockMvc.perform(get("/secure").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1003));
    }

    @Test
    void validDeviceTokenShouldPassWithDeviceAuthType() throws Exception {
        String plaintext = "crc_" + "d".repeat(64);
        ApiToken token = new ApiToken();
        token.setId(3L);
        token.setUserId(9L);
        token.setExpiresAt(LocalDateTime.now().plusDays(30));
        when(apiTokenMapper.findByTokenHash(TokenHasher.sha256Hex(plaintext))).thenReturn(token);

        mockMvc.perform(get("/secure").header("Authorization", "Bearer " + plaintext))
                .andExpect(status().isOk())
                .andExpect(content().string("9:DEVICE_TOKEN:null"));
    }

    @Test
    void expiredDeviceTokenShouldReturn1003() throws Exception {
        String plaintext = "crc_" + "e".repeat(64);
        ApiToken token = new ApiToken();
        token.setUserId(9L);
        token.setExpiresAt(LocalDateTime.now().minusDays(1));
        when(apiTokenMapper.findByTokenHash(TokenHasher.sha256Hex(plaintext))).thenReturn(token);

        mockMvc.perform(get("/secure").header("Authorization", "Bearer " + plaintext))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1003));
    }

    @Test
    void unknownDeviceTokenShouldReturn1002() throws Exception {
        when(apiTokenMapper.findByTokenHash(any())).thenReturn(null);

        mockMvc.perform(get("/secure").header("Authorization", "Bearer crc_unknown"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1002));
    }

    @Test
    void queryTokenShouldOnlyWorkOnStreamPaths() throws Exception {
        String token = jwtService.generate(1L, "alice");

        // 非 stream 路径忽略 query 令牌，避免令牌进入普通接口 URL
        mockMvc.perform(get("/secure").param("access_token", token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));

        // SSE 路径（浏览器 EventSource 无法自定义请求头）允许 ?access_token=
        mockMvc.perform(get("/secure/stream").param("access_token", token))
                .andExpect(status().isOk())
                .andExpect(content().string("1:JWT:alice"));

        // 兼容 A 端 useSse 的 ?token= 参数名（联调 C3-3）
        mockMvc.perform(get("/secure/stream").param("token", token))
                .andExpect(status().isOk())
                .andExpect(content().string("1:JWT:alice"));
    }

    @Test
    void excludedPathShouldSkipAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/auth/login"))
                .andExpect(status().isOk())
                .andExpect(content().string("login"));
    }

    /** 测试桩：受保护接口把当前主体拼进响应体，便于断言上下文是否正确写入。 */
    @RestController
    static class StubController {

        @GetMapping("/secure")
        String secure() {
            AuthPrincipal principal = UserContext.require();
            return principal.userId() + ":" + principal.authType() + ":" + principal.username();
        }

        @GetMapping("/secure/stream")
        String secureStream() {
            AuthPrincipal principal = UserContext.require();
            return principal.userId() + ":" + principal.authType() + ":" + principal.username();
        }

        @GetMapping("/api/v1/auth/login")
        String login() {
            return "login";
        }
    }
}
