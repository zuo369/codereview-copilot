package cn.csu.crc.jetbrains;

import cn.csu.crc.jetbrains.model.ApiResponse;
import cn.csu.crc.jetbrains.model.Finding;
import cn.csu.crc.jetbrains.model.ReviewCreateRequest;
import cn.csu.crc.jetbrains.model.ReviewCreateResponse;
import cn.csu.crc.jetbrains.model.ReviewDetail;
import cn.csu.crc.jetbrains.model.ReviewResult;
import cn.csu.crc.jetbrains.model.SseStageEvent;
import cn.csu.crc.jetbrains.service.SseParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 契约测试：共享示例报文（{@code shared/contracts/examples}）→ Java DTO 反序列化。
 *
 * <p>Gradle 测试工作目录为 {@code clients/jetbrains}，示例目录相对其上两级。</p>
 */
class ContractDeserializationTest {

    private static final Path EXAMPLES = Path.of("..", "..", "shared", "contracts", "examples");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void createRequestMatchesContractExample() throws IOException {
        String json = Files.readString(EXAMPLES.resolve("review-create-request.json"), StandardCharsets.UTF_8);
        ReviewCreateRequest request = objectMapper.readValue(json, ReviewCreateRequest.class);

        assertEquals("selection", request.trigger());
        assertNotNull(request.repository());
        assertEquals(1L, request.repository().id());
        assertEquals("main", request.repository().branch());
        assertEquals("abc123f", request.repository().commit());

        assertEquals(1, request.files().size());
        ReviewCreateRequest.FileContext file = request.files().get(0);
        assertEquals("src/service/user.ts", file.path());
        assertEquals("typescript", file.languageId());
        assertTrue(file.content().contains("findUser"));
        assertNotNull(file.selection());
        assertEquals(1, file.selection().startLine());
        assertEquals(4, file.selection().endLine());

        assertNotNull(request.options());
        assertEquals("INFO", request.options().severityThreshold());
        assertEquals(List.of(1L, 2L), request.options().ruleIds());
    }

    @Test
    void findingMatchesContractExample() throws IOException {
        String json = Files.readString(EXAMPLES.resolve("finding-example.json"), StandardCharsets.UTF_8);
        Finding finding = objectMapper.readValue(json, Finding.class);

        assertEquals("src/service/user.ts", finding.filePath());
        assertEquals(3, finding.startLine());
        assertEquals(3, finding.endLine());
        assertEquals("MAJOR", finding.severity());
        assertEquals("BUG", finding.category());
        assertEquals("review-agent", finding.agentSource());
        assertTrue(finding.message().contains("users.find"));
        assertFalse(finding.suggestion().isBlank());
    }

    @Test
    void sseStreamExampleParsesIntoEvents() throws IOException {
        List<String[]> events = new ArrayList<>();
        try (Reader reader = Files.newBufferedReader(EXAMPLES.resolve("sse-stream-example.txt"),
                StandardCharsets.UTF_8)) {
            SseParser.parse(reader, (event, data) -> {
                events.add(new String[]{event, data});
                return true;
            });
        }

        // 示例含 # 注释行与 ping，注释应被忽略
        assertEquals(List.of("stage", "stage", "stage", "ping", "stage", "finding", "stage", "done"),
                events.stream().map(e -> e[0]).toList());

        SseStageEvent stage = objectMapper.readValue(events.get(0)[1], SseStageEvent.class);
        assertEquals("QUEUED", stage.stage());
        assertEquals(0, stage.progress());

        assertEquals("{}", events.get(3)[1]);

        Finding finding = objectMapper.readValue(events.get(5)[1], Finding.class);
        assertEquals("MAJOR", finding.severity());
        assertEquals(3, finding.startLine());

        ReviewResult done = objectMapper.readValue(events.get(7)[1], ReviewResult.class);
        assertEquals(101L, done.reviewId());
        assertTrue(done.summary().contains("1 个问题"));
        assertTrue(done.findings().isEmpty());
        assertNotNull(done.usage());
        assertEquals(3200, done.usage().promptTokens());
        assertEquals(850, done.usage().completionTokens());
    }

    @Test
    void apiEnvelopeWrapsCreateResponse() throws IOException {
        String json = "{\"code\":0,\"message\":\"ok\","
                + "\"data\":{\"reviewId\":101,\"streamUrl\":\"/api/v1/reviews/101/stream\"}}";
        ApiResponse<ReviewCreateResponse> envelope = objectMapper.readValue(json,
                new TypeReference<ApiResponse<ReviewCreateResponse>>() {
                });

        assertTrue(envelope.isSuccess());
        assertEquals(101L, envelope.data().reviewId());
        assertEquals("/api/v1/reviews/101/stream", envelope.data().streamUrl());
    }

    @Test
    void errorEnvelopeCarriesCodes() throws IOException {
        String json = "{\"code\":1001,\"message\":\"缺少访问令牌\",\"data\":null}";
        ApiResponse<Object> envelope = objectMapper.readValue(json,
                new TypeReference<ApiResponse<Object>>() {
                });

        assertFalse(envelope.isSuccess());
        assertEquals(1001, envelope.code());
        assertEquals("缺少访问令牌", envelope.message());
    }

    @Test
    void detailResponseMatchesPollingShape() throws IOException {
        String json = "{\"code\":0,\"message\":\"ok\",\"data\":{"
                + "\"id\":101,\"status\":\"DONE\",\"trigger\":\"selection\",\"repositoryId\":1,"
                + "\"modelId\":\"default\",\"createdAt\":\"2026-12-12T10:00:00\","
                + "\"finishedAt\":\"2026-12-12T10:00:20\","
                + "\"findings\":[{\"filePath\":\"src/service/user.ts\",\"startLine\":3,\"endLine\":3,"
                + "\"severity\":\"MAJOR\",\"category\":\"BUG\",\"title\":\"t\",\"message\":\"m\","
                + "\"suggestion\":\"s\",\"agentSource\":\"review-agent\"}],"
                + "\"summary\":\"共发现 1 个问题\","
                + "\"usage\":{\"promptTokens\":3200,\"completionTokens\":850,\"cost\":0.12,\"durationMs\":18500}}}";
        ApiResponse<ReviewDetail> envelope = objectMapper.readValue(json,
                new TypeReference<ApiResponse<ReviewDetail>>() {
                });

        ReviewDetail detail = envelope.data();
        assertEquals(101L, detail.id());
        assertEquals("DONE", detail.status());
        assertEquals(1, detail.findings().size());
        assertEquals("MAJOR", detail.findings().get(0).severity());
        assertEquals("共发现 1 个问题", detail.summary());
        assertEquals(0.12, detail.usage().cost(), 1e-9);
    }
}
