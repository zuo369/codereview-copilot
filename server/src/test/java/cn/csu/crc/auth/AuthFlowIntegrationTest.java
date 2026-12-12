package cn.csu.crc.auth;

import cn.csu.crc.auth.domain.User;
import cn.csu.crc.auth.mapper.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 认证全链路集成测试（H2 + 完整上下文 + 真实过滤器）：
 * 登录 → JWT 访问受保护接口 → 创建设备令牌 → 设备令牌访问 → 吊销失效。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql(scripts = "/schema-h2.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class AuthFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void jwtAndDeviceTokenLifecycleShouldWorkEndToEnd() throws Exception {
        String username = "it_user_" + System.nanoTime();
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode("pass1234"));
        user.setEmail(username + "@example.com");
        userMapper.insert(user);

        // 1. 无令牌访问受保护接口 → 1001
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));

        // 2. 错误密码 → 1005
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(username, "wrong-pass")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1005));

        // 3. 登录成功，拿到 JWT
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(username, "pass1234")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andReturn();
        String jwt = readJson(loginResult).path("data").path("accessToken").asText();
        assertThat(jwt).isNotBlank();

        // 4. JWT 访问 /me → 返回当前用户
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.username").value(username))
                .andExpect(jsonPath("$.data.authType").value("JWT"));

        // 5. 创建设备令牌（明文仅返回一次）
        MvcResult tokenResult = mockMvc.perform(post("/api/v1/auth/tokens")
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"JetBrains 插件\",\"expiresInDays\":30}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andReturn();
        JsonNode tokenData = readJson(tokenResult).path("data");
        String deviceToken = tokenData.path("token").asText();
        long tokenId = tokenData.path("id").asLong();
        assertThat(deviceToken).startsWith("crc_");

        // 6. 令牌列表包含刚创建的令牌
        mockMvc.perform(get("/api/v1/auth/tokens").header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(tokenId))
                .andExpect(jsonPath("$.data[0].name").value("JetBrains 插件"));

        // 7. 设备令牌访问 /me → DEVICE_TOKEN 认证方式
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + deviceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.authType").value("DEVICE_TOKEN"));

        // 8. 吊销令牌后设备令牌立即失效 → 1002
        mockMvc.perform(delete("/api/v1/auth/tokens/" + tokenId).header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + deviceToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1002));

        // 9. 吊销不存在的令牌 → 2004
        mockMvc.perform(delete("/api/v1/auth/tokens/" + (tokenId + 100)).header("Authorization", "Bearer " + jwt))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));
    }

    private String loginBody(String username, String password) throws Exception {
        return objectMapper.writeValueAsString(java.util.Map.of("username", username, "password", password));
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
