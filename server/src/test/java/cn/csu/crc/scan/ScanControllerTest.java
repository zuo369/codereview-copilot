package cn.csu.crc.scan;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 扫描 REST 接口（standalone MockMvc，不启动 Spring 上下文）。
 * 覆盖：创建任务 201、参数校验 400、任务查询 404/200、SSE 异步流。
 */
class ScanControllerTest {

    private MockScanGateway gateway;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        gateway = new MockScanGateway(30L);
        ScanController controller = new ScanController(new InMemoryScanService(gateway), new ObjectMapper());
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach
    void tearDown() {
        gateway.shutdown();
    }

    @Test
    void createScanReturnsIdAndStreamUrl() throws Exception {
        mockMvc.perform(post("/api/v1/scans")
                        .contentType("application/json")
                        .content("{\"repositoryUrl\":\"https://example.com/repo.git\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.scanId").isNotEmpty())
                .andExpect(jsonPath("$.streamUrl").value(org.hamcrest.Matchers.matchesPattern(
                        "^/api/v1/scans/[0-9a-f]+/stream$")));
    }

    @Test
    void missingRepositoryUrlReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/scans")
                        .contentType("application/json")
                        .content("{\"branch\":\"main\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void unknownScanReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/scans/no-such-scan"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(3001));
    }

    @Test
    void getTaskReturnsStatusAndReport() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/scans")
                        .contentType("application/json")
                        .content("{\"repositoryUrl\":\"https://example.com/repo.git\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String scanId = new ObjectMapper()
                .readTree(created.getResponse().getContentAsString()).get("scanId").asText();

        // 等待 mock 时间线走完（5 × 30ms，留足余量）
        Thread.sleep(600);

        mockMvc.perform(get("/api/v1/scans/" + scanId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.progress").value(100))
                .andExpect(jsonPath("$.report.findings.length()").value(4))
                .andExpect(jsonPath("$.report.bySeverity.BLOCKER").value(1));
    }

    @Test
    void streamPushesStageEventsUntilDone() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/scans")
                        .contentType("application/json")
                        .content("{\"repositoryUrl\":\"https://example.com/repo.git\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String scanId = new ObjectMapper()
                .readTree(created.getResponse().getContentAsString()).get("scanId").asText();

        MvcResult stream = mockMvc.perform(get("/api/v1/scans/" + scanId + "/stream"))
                .andExpect(request().asyncStarted())
                .andReturn();

        // mock 时间线约 150ms 走完，SseEmitter 在 done 后 complete
        Thread.sleep(600);
        stream.getAsyncResult(5_000);

        String body = mockMvc.perform(asyncDispatch(stream))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/event-stream"))
                .andReturn().getResponse().getContentAsString();

        assertTrue(body.contains("event:stage"), "SSE 应包含 stage 事件：" + body);
        assertTrue(body.contains("event:done"), "SSE 应包含 done 事件：" + body);
        assertTrue(body.contains("CONTEXT_BUILD"));
        assertTrue(body.contains("\"scanId\"") || body.contains("\"summary\"") || body.contains("bySeverity"),
                "done 事件应携带聚合报告");
    }
}
