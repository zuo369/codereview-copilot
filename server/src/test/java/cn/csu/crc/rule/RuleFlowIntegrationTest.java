package cn.csu.crc.rule;

import cn.csu.crc.auth.domain.User;
import cn.csu.crc.auth.mapper.UserMapper;
import cn.csu.crc.rule.domain.ReviewRule;
import cn.csu.crc.rule.service.RuleService;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 规则全链路集成测试（H2 + 完整上下文 + 真实过滤器）：
 * 登录 → 创建 → 重名 2001 → 选择性更新 → 列表 → 删除 → 404/越权 2004 → 生效规则解析。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql(scripts = "/schema-h2.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class RuleFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RuleService ruleService;

    @Test
    void ruleCrudLifecycleShouldWorkEndToEnd() throws Exception {
        String username = "rule_user_" + System.nanoTime();
        register(username);
        JsonNode login = login(username);
        String token = login.path("data").path("accessToken").asText();
        long userId = login.path("data").path("user").path("id").asLong();

        // 1. 未认证 → 1001
        mockMvc.perform(get("/api/v1/rules"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));

        // 2. 新用户规则列表为空
        mockMvc.perform(get("/api/v1/rules").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(0));

        // 3. 创建规则 A（显式严重级别）
        MvcResult created = mockMvc.perform(post("/api/v1/rules")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"空指针严格检查\",\"description\":\"检查空引用\","
                                + "\"severity\":\"MAJOR\",\"promptFragment\":\"重点检查 null 使用\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("空指针严格检查"))
                .andExpect(jsonPath("$.data.severity").value("MAJOR"))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andReturn();
        long ruleA = body(created).path("data").path("id").asLong();

        // 4. 重名创建 → 2001
        mockMvc.perform(post("/api/v1/rules")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"空指针严格检查\",\"promptFragment\":\"重复\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2001))
                .andExpect(jsonPath("$.message").value("规则名称已存在"));

        // 5. 创建规则 B（默认严重级别 MINOR、默认启用）
        mockMvc.perform(post("/api/v1/rules")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"资源释放检查\",\"promptFragment\":\"检查资源释放\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.severity").value("MINOR"))
                .andExpect(jsonPath("$.data.enabled").value(true));

        // 6. 列表按 id 倒序，共 2 条
        mockMvc.perform(get("/api/v1/rules").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[1].id").value((int) ruleA));

        // 7. 选择性更新 A：仅关闭启用，其余字段保持不变
        mockMvc.perform(put("/api/v1/rules/" + ruleA)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.name").value("空指针严格检查"))
                .andExpect(jsonPath("$.data.severity").value("MAJOR"))
                .andExpect(jsonPath("$.data.promptFragment").value("重点检查 null 使用"));

        // 8. 生效规则解析：ruleIds 为空时只返回启用规则
        assertThat(ruleService.resolveEnabledRules(userId, null))
                .extracting(ReviewRule::getName).containsExactly("资源释放检查");
        assertThat(ruleService.resolveEnabledRules(userId, List.of(ruleA))).isEmpty();

        // 9. 删除 A → 再删/再更新均 2004
        mockMvc.perform(delete("/api/v1/rules/" + ruleA).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(delete("/api/v1/rules/" + ruleA).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));
        mockMvc.perform(put("/api/v1/rules/" + ruleA)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));
    }

    @Test
    void rulesShouldBeIsolatedBetweenUsers() throws Exception {
        String owner = "rule_owner_" + System.nanoTime();
        register(owner);
        String ownerToken = login(owner).path("data").path("accessToken").asText();
        MvcResult created = mockMvc.perform(post("/api/v1/rules")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"仅归属者的规则\",\"promptFragment\":\"片段\"}"))
                .andExpect(status().isOk())
                .andReturn();
        long ruleId = body(created).path("data").path("id").asLong();

        String intruder = "rule_intruder_" + System.nanoTime();
        register(intruder);
        String intruderToken = login(intruder).path("data").path("accessToken").asText();

        // 他人规则不可见
        mockMvc.perform(get("/api/v1/rules").header("Authorization", "Bearer " + intruderToken))
                .andExpect(jsonPath("$.data.length()").value(0));
        // 他人规则不可改、不可删（统一 2004，不暴露存在性）
        mockMvc.perform(put("/api/v1/rules/" + ruleId)
                        .header("Authorization", "Bearer " + intruderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));
        mockMvc.perform(delete("/api/v1/rules/" + ruleId).header("Authorization", "Bearer " + intruderToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));
    }

    private void register(String username) {
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode("pass1234"));
        user.setEmail(username + "@example.com");
        userMapper.insert(user);
    }

    private JsonNode login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"pass1234\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return body(result);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
