package cn.csu.crc.review;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 评审全链路集成测试（H2 + 完整上下文 + 真实过滤器 + MockAgentGateway）：
 * 创建 202 → SSE 事件流（stage/finding/done）→ 结果落库与轮询 → 用量结算 → 列表 → 跨用户隔离 →
 * access_token 仅 SSE 路径生效；并验证不依赖客户端订阅的任务完成与终态回放（断线重连）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql(scripts = "/schema-h2.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class ReviewFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void reviewLifecycleShouldWorkEndToEnd() throws Exception {
        String username = "review_user_" + System.nanoTime();
        register(username);
        String token = login(username).path("data").path("accessToken").asText();

        // 1. 未认证 → 401 / 1001
        mockMvc.perform(post("/api/v1/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("selection")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));

        // 2. 参数校验：files 为空 → 2001
        mockMvc.perform(post("/api/v1/reviews")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trigger\":\"selection\",\"files\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2001));

        // 3. 创建 → 202 { reviewId, streamUrl }
        MvcResult created = mockMvc.perform(post("/api/v1/reviews")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("selection")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        long reviewId = body(created).path("data").path("reviewId").asLong();
        assertThat(body(created).path("data").path("streamUrl").asText())
                .isEqualTo("/api/v1/reviews/" + reviewId + "/stream");

        // 4. SSE 订阅：Mock 网关约 1.6s 走完全流程
        MvcResult stream = mockMvc.perform(get("/api/v1/reviews/" + reviewId + "/stream")
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        String sse = awaitContent(stream, "event:done", 15_000);
        assertThat(sse).contains("event:stage");
        assertThat(sse).contains("event:finding");
        assertThat(sse).contains("event:done");
        assertThat(sse).contains("\"reviewId\":" + reviewId);
        assertThat(sse).contains("mock：示例评审意见一");

        // 5. 详情：DONE + 2 条 findings + 统计摘要 + usage（mock 固定 1200/300）
        mockMvc.perform(get("/api/v1/reviews/" + reviewId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DONE"))
                .andExpect(jsonPath("$.data.trigger").value("selection"))
                .andExpect(jsonPath("$.data.findings.length()").value(2))
                .andExpect(jsonPath("$.data.summary").value("共发现 2 个问题（1 次要 / 1 提示）"))
                .andExpect(jsonPath("$.data.usage.promptTokens").value(1200))
                .andExpect(jsonPath("$.data.usage.completionTokens").value(300));

        // 6. 历史列表：当前用户 1 条
        mockMvc.perform(get("/api/v1/reviews").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value((int) reviewId))
                .andExpect(jsonPath("$.data.items[0].status").value("DONE"));

        // 7. 用量结算：请求 1 次、token 1200+300=1500
        mockMvc.perform(get("/api/v1/usage/summary").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totals.requests").value(1))
                .andExpect(jsonPath("$.data.totals.tokens").value(1500));

        // 8. 迟到订阅（断线重连场景）：任务已 DONE，立即回放 done 事件
        MvcResult replay = mockMvc.perform(get("/api/v1/reviews/" + reviewId + "/stream")
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(replay.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("event:done");

        // 9. access_token 仅 SSE 路径生效：普通接口忽略 query 令牌
        mockMvc.perform(get("/api/v1/reviews?access_token=" + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1001));
        MvcResult queryStream = mockMvc.perform(get("/api/v1/reviews/" + reviewId + "/stream?access_token=" + token))
                .andReturn();
        assertThat(queryStream.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("event:done");
    }

    @Test
    void taskShouldCompleteWithoutClientSubscription() throws Exception {
        String username = "review_nosub_" + System.nanoTime();
        register(username);
        String token = login(username).path("data").path("accessToken").asText();

        long reviewId = createReview(token, "file");

        // 不订阅 SSE，轮询等待生命周期监听器完成落库（验证不依赖客户端订阅）
        JsonNode detail = awaitDone(token, reviewId, 15_000);
        assertThat(detail.path("data").path("status").asText()).isEqualTo("DONE");
        assertThat(detail.path("data").path("findings").size()).isEqualTo(2);
        assertThat(detail.path("data").path("finishedAt").isNull()).isFalse();
    }

    @Test
    void reviewsShouldBeIsolatedBetweenUsers() throws Exception {
        String owner = "review_owner_" + System.nanoTime();
        register(owner);
        String ownerToken = login(owner).path("data").path("accessToken").asText();
        long reviewId = createReview(ownerToken, "selection");
        awaitDone(ownerToken, reviewId, 15_000);

        String intruder = "review_intruder_" + System.nanoTime();
        register(intruder);
        String intruderToken = login(intruder).path("data").path("accessToken").asText();

        // 他人任务详情与 SSE 均 2004，不暴露存在性
        mockMvc.perform(get("/api/v1/reviews/" + reviewId).header("Authorization", "Bearer " + intruderToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));
        mockMvc.perform(get("/api/v1/reviews/" + reviewId + "/stream")
                        .header("Authorization", "Bearer " + intruderToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));

        // 他人列表为空
        mockMvc.perform(get("/api/v1/reviews").header("Authorization", "Bearer " + intruderToken))
                .andExpect(jsonPath("$.data.total").value(0));
    }

    // ------------------------------------------------------------------ 辅助

    private String createBody(String trigger) {
        return "{\"trigger\":\"" + trigger + "\","
                + "\"files\":[{\"path\":\"src/Test.java\",\"languageId\":\"java\",\"content\":\"class Test {}\"}]}";
    }

    private long createReview(String token, String trigger) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/reviews")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(trigger)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return body(created).path("data").path("reviewId").asLong();
    }

    /** 轮询详情直至 DONE（轮询降级端点 + 生命周期监听器完成落库）。 */
    private JsonNode awaitDone(String token, long reviewId, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            MvcResult result = mockMvc.perform(get("/api/v1/reviews/" + reviewId)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn();
            last = body(result);
            if ("DONE".equals(last.path("data").path("status").asText())) {
                return last;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("任务未在超时内完成，最后状态：" + (last != null ? last.path("data").path("status").asText() : "null"));
    }

    /** 轮询 SSE 响应内容直至出现指定标记（SseEmitter 由异步线程写入）。 */
    private String awaitContent(MvcResult result, String marker, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        String content = "";
        while (System.currentTimeMillis() < deadline) {
            content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
            if (content.contains(marker)) {
                return content;
            }
            Thread.sleep(100);
        }
        return content;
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
