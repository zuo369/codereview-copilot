package cn.csu.crc.usage;

import cn.csu.crc.auth.domain.User;
import cn.csu.crc.auth.mapper.UserMapper;
import cn.csu.crc.usage.service.UsageService;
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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用量全链路集成测试（H2 + 完整上下文 + 真实过滤器）：
 * 上报累加（upsert）→ 按区间聚合 → 稀疏日明细 → 区间校验 2001 → 跨用户隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql(scripts = "/schema-h2.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class UsageFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private UsageService usageService;

    @Test
    void usageShouldAggregateRecordedCallsEndToEnd() throws Exception {
        String username = "usage_user_" + System.nanoTime();
        register(username);
        JsonNode login = login(username);
        String token = login.path("data").path("accessToken").asText();
        long userId = login.path("data").path("user").path("id").asLong();

        // 1. 未认证 → 1001
        mockMvc.perform(get("/api/v1/usage/summary"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));

        // 2. 同一天两次上报累加；另一天单独记录（H2 验证 ON DUPLICATE KEY UPDATE）
        LocalDate day1 = LocalDate.of(2026, 12, 1);
        LocalDate day3 = LocalDate.of(2026, 12, 3);
        usageService.recordUsage(userId, day1, 2, 300, new BigDecimal("0.50"));
        usageService.recordUsage(userId, day1, 2, 200, new BigDecimal("0.25"));
        usageService.recordUsage(userId, day3, 1, 100, new BigDecimal("0.10"));

        // 3. 聚合查询：合计 5 次 / 600 tokens / 0.85 元，稀疏两天
        mockMvc.perform(get("/api/v1/usage/summary")
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-05")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.from").value("2026-12-01"))
                .andExpect(jsonPath("$.data.to").value("2026-12-05"))
                .andExpect(jsonPath("$.data.totals.requests").value(5))
                .andExpect(jsonPath("$.data.totals.tokens").value(600))
                .andExpect(jsonPath("$.data.totals.cost").value(0.85))
                .andExpect(jsonPath("$.data.daily.length()").value(2))
                .andExpect(jsonPath("$.data.daily[0].date").value("2026-12-01"))
                .andExpect(jsonPath("$.data.daily[0].requests").value(4))
                .andExpect(jsonPath("$.data.daily[1].date").value("2026-12-03"));

        // 4. 区间过滤：只有 12-02 当天时无数据
        mockMvc.perform(get("/api/v1/usage/summary")
                        .param("from", "2026-12-02")
                        .param("to", "2026-12-02")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.totals.requests").value(0))
                .andExpect(jsonPath("$.data.daily.length()").value(0));

        // 5. 区间非法：from > to → 2001；超过 366 天 → 2001
        mockMvc.perform(get("/api/v1/usage/summary")
                        .param("from", "2026-12-10")
                        .param("to", "2026-12-01")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2001))
                .andExpect(jsonPath("$.message").value("起始日期不能晚于结束日期"));
        mockMvc.perform(get("/api/v1/usage/summary")
                        .param("from", "2025-12-01")
                        .param("to", "2026-12-12")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2001));

        // 6. 跨用户隔离：他人上报不影响本用户汇总
        String other = "usage_other_" + System.nanoTime();
        register(other);
        long otherId = login(other).path("data").path("user").path("id").asLong();
        usageService.recordUsage(otherId, day1, 9, 900, new BigDecimal("9.99"));

        mockMvc.perform(get("/api/v1/usage/summary")
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-05")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.totals.requests").value(5))
                .andExpect(jsonPath("$.data.totals.cost").value(0.85));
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
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
