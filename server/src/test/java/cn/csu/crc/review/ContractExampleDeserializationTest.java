package cn.csu.crc.review;

import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.gateway.model.AgentReviewRequest;
import cn.csu.crc.review.dto.ReviewCreateRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 契约示例报文反序列化测试（B2-8）：shared/contracts/examples 下的示例必须能被
 * 服务端 DTO / 网关模型反序列化并通过 Bean Validation，防止契约与实现漂移。
 *
 * <p>示例路径按仓库布局解析（Maven 测试工作目录为 server/）。</p>
 */
class ContractExampleDeserializationTest {

    private static final Path EXAMPLES = Path.of("..", "shared", "contracts", "examples");

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void reviewCreateRequestExampleShouldDeserializeAndValidate() throws Exception {
        String json = Files.readString(EXAMPLES.resolve("review-create-request.json"));

        ReviewCreateRequest request = objectMapper.readValue(json, ReviewCreateRequest.class);

        assertThat(request.trigger()).isEqualTo("selection");
        assertThat(request.repository()).isNotNull();
        assertThat(request.repository().id()).isEqualTo(1L);
        assertThat(request.files()).hasSize(1);
        assertThat(request.files().get(0).languageId()).isEqualTo("typescript");
        assertThat(request.files().get(0).selection().startLine()).isEqualTo(1);
        assertThat(request.files().get(0).selection().endLine()).isEqualTo(4);
        assertThat(request.options().severityThreshold()).isEqualTo("INFO");
        assertThat(request.options().ruleIds()).containsExactly(1L, 2L);
        assertThat(validator.validate(request)).isEmpty();

        // 同构的网关请求模型（模块 B 提交给 Agent 的报文形状）同样必须可反序列化
        AgentReviewRequest agentRequest = objectMapper.readValue(json, AgentReviewRequest.class);
        assertThat(agentRequest.repository().commit()).isEqualTo("abc123f");
        assertThat(agentRequest.files().get(0).languageId()).isEqualTo("typescript");
    }

    @Test
    void findingExampleShouldDeserializeIntoAgentFinding() throws Exception {
        String json = Files.readString(EXAMPLES.resolve("finding-example.json"));

        AgentFinding finding = objectMapper.readValue(json, AgentFinding.class);

        assertThat(finding.filePath()).isEqualTo("src/service/user.ts");
        assertThat(finding.startLine()).isEqualTo(3);
        assertThat(finding.severity()).isEqualTo("MAJOR");
        assertThat(finding.category()).isEqualTo("BUG");
        assertThat(finding.title()).contains("空指针");
        assertThat(finding.suggestion()).contains("判空");
    }
}
