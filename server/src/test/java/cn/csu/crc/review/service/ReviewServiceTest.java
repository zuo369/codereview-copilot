package cn.csu.crc.review.service;

import cn.csu.crc.common.cache.ReviewCacheService;
import cn.csu.crc.common.enums.Category;
import cn.csu.crc.common.enums.ReviewStatus;
import cn.csu.crc.common.enums.ReviewTrigger;
import cn.csu.crc.common.enums.Severity;
import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import cn.csu.crc.gateway.AgentGateway;
import cn.csu.crc.gateway.AgentGatewayException;
import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.gateway.model.AgentReviewRequest;
import cn.csu.crc.gateway.model.AgentReviewResult;
import cn.csu.crc.gateway.model.AgentUsage;
import cn.csu.crc.review.domain.Repository;
import cn.csu.crc.review.domain.ReviewFinding;
import cn.csu.crc.review.domain.ReviewTask;
import cn.csu.crc.review.dto.ReviewCreateRequest;
import cn.csu.crc.review.dto.ReviewCreateResponse;
import cn.csu.crc.review.dto.ReviewDetailResponse;
import cn.csu.crc.review.mapper.RepositoryMapper;
import cn.csu.crc.review.mapper.ReviewFindingMapper;
import cn.csu.crc.review.mapper.ReviewTaskMapper;
import cn.csu.crc.rule.service.RuleService;
import cn.csu.crc.usage.service.UsageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ReviewService 单元测试：创建（缓存命中/未命中/校验/网关失败）、详情组装、列表与 SSE 权限。
 */
@ExtendWith(MockitoExtension.class)
class ReviewServiceTest {

    @Mock
    private ReviewTaskMapper taskMapper;
    @Mock
    private ReviewFindingMapper findingMapper;
    @Mock
    private RepositoryMapper repositoryMapper;
    @Mock
    private RuleService ruleService;
    @Mock
    private AgentGateway agentGateway;
    @Mock
    private ReviewCacheService cacheService;
    @Mock
    private UsageService usageService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private ReviewService service;

    @BeforeEach
    void setUp() {
        service = new ReviewService(taskMapper, findingMapper, repositoryMapper, ruleService,
                agentGateway, cacheService, usageService, objectMapper, 300_000L, "default");
    }

    // ------------------------------------------------------------------ 创建

    @Test
    void createShouldSubmitAgentAndQueueTaskWhenCacheMiss() {
        stubCommonCreate();
        when(cacheService.get("hash-1")).thenReturn(Optional.empty());
        when(agentGateway.submitReview(any())).thenReturn("agent-1");
        stubInsert(100L);

        ReviewCreateResponse response = service.create(7L, sampleRequest(null, null));

        assertThat(response.reviewId()).isEqualTo(100L);
        assertThat(response.streamUrl()).isEqualTo("/api/v1/reviews/100/stream");
        ArgumentCaptor<AgentReviewRequest> captor = ArgumentCaptor.forClass(AgentReviewRequest.class);
        verify(agentGateway).submitReview(captor.capture());
        assertThat(captor.getValue().trigger()).isEqualTo("selection");
        assertThat(captor.getValue().files()).hasSize(1);
        verify(findingMapper, never()).batchInsert(any());
        verify(usageService, never()).recordUsage(any(), any(), anyInt(), anyLong(), any());
        ArgumentCaptor<ReviewTask> taskCaptor = ArgumentCaptor.forClass(ReviewTask.class);
        verify(taskMapper).insert(taskCaptor.capture());
        assertThat(taskCaptor.getValue().getStatus()).isEqualTo(ReviewStatus.QUEUED);
        assertThat(taskCaptor.getValue().getTriggerType()).isEqualTo(ReviewTrigger.SELECTION);
    }

    @Test
    void createShouldReturnCachedResultWithoutCallingAgent() throws Exception {
        stubCommonCreate();
        AgentReviewResult cached = new AgentReviewResult(0L, sampleFindings(), "ignored",
                new AgentUsage(100, 50, 0.01, 900));
        when(cacheService.get("hash-1")).thenReturn(Optional.of(objectMapper.writeValueAsString(cached)));
        stubInsert(101L);

        ReviewCreateResponse response = service.create(7L, sampleRequest(null, null));

        assertThat(response.reviewId()).isEqualTo(101L);
        verify(agentGateway, never()).submitReview(any());
        verify(findingMapper).batchInsert(any());
        verify(taskMapper).finish(org.mockito.ArgumentMatchers.argThat(t -> t.getStatus() == ReviewStatus.DONE));
        // 缓存命中不再重复结算用量，也不再回写缓存
        verify(usageService, never()).recordUsage(any(), any(), anyInt(), anyLong(), any());
        verify(cacheService, never()).put(anyString(), anyString());
    }

    @Test
    void createShouldRejectForeignRepository() {
        Repository repo = new Repository();
        repo.setId(5L);
        repo.setUserId(8L);
        when(repositoryMapper.findById(5L)).thenReturn(repo);

        ReviewCreateRequest request = sampleRequest(new ReviewCreateRequest.RepositoryRef(5L, "main", "abc1234"), null);
        assertBizCode(() -> service.create(7L, request), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void createShouldRejectReversedSelection() {
        lenient().when(ruleService.resolveEnabledRules(7L, null)).thenReturn(List.of());
        ReviewCreateRequest request = sampleRequest(null,
                new ReviewCreateRequest.Selection(10, 3));
        assertBizCode(() -> service.create(7L, request), ErrorCode.PARAM_INVALID);
    }

    @Test
    void createShouldRejectInvalidSeverityThreshold() {
        lenient().when(ruleService.resolveEnabledRules(7L, null)).thenReturn(List.of());
        ReviewCreateRequest request = sampleRequest(null, null,
                new ReviewCreateRequest.Options("FATAL", null));
        assertBizCode(() -> service.create(7L, request), ErrorCode.PARAM_INVALID);
    }

    @Test
    void createShouldMarkTaskErrorWhenGatewayFails() {
        stubCommonCreate();
        when(cacheService.get("hash-1")).thenReturn(Optional.empty());
        when(agentGateway.submitReview(any())).thenThrow(new AgentGatewayException(4001, "网关不可用"));
        stubInsert(102L);

        assertBizCode(() -> service.create(7L, sampleRequest(null, null)), ErrorCode.AGENT_UNAVAILABLE);
        verify(taskMapper).finish(org.mockito.ArgumentMatchers.argThat(t -> t.getStatus() == ReviewStatus.ERROR));
    }

    // ------------------------------------------------------------------ 详情与列表

    @Test
    void getShouldAssembleDoneResult() {
        ReviewTask task = task(100L, 7L, ReviewStatus.DONE);
        task.setPromptTokens(1200);
        task.setCompletionTokens(300);
        task.setCost(new BigDecimal("0.0500"));
        task.setDurationMs(1600L);
        when(taskMapper.findById(100L)).thenReturn(task);
        when(findingMapper.findByTaskId(100L)).thenReturn(List.of(
                finding(Severity.MAJOR, Category.BUG, "问题一"),
                finding(Severity.INFO, Category.STYLE, "问题二")));

        ReviewDetailResponse response = service.get(7L, 100L);

        assertThat(response.status()).isEqualTo("DONE");
        assertThat(response.trigger()).isEqualTo("selection");
        assertThat(response.findings()).hasSize(2);
        assertThat(response.summary()).isEqualTo("共发现 2 个问题（1 严重 / 1 提示）");
        assertThat(response.usage().promptTokens()).isEqualTo(1200);
        assertThat(response.usage().cost()).isEqualByComparingTo("0.0500");
    }

    @Test
    void getShouldRejectForeignOrMissingTask() {
        when(taskMapper.findById(100L)).thenReturn(null);
        assertBizCode(() -> service.get(7L, 100L), ErrorCode.RESOURCE_NOT_FOUND);

        when(taskMapper.findById(101L)).thenReturn(task(101L, 8L, ReviewStatus.DONE));
        assertBizCode(() -> service.get(7L, 101L), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void listShouldFilterByStatusAndPage() {
        when(taskMapper.countByUser(7L, ReviewStatus.DONE)).thenReturn(1L);
        when(taskMapper.findPageByUser(7L, ReviewStatus.DONE, 20, 20))
                .thenReturn(List.of(task(100L, 7L, ReviewStatus.DONE)));
        // 列表"发现"列：逐行统计 findings 数（Mock 默认返回 0，需显式打桩验证）
        when(findingMapper.countByTaskId(any())).thenReturn(2L);

        var page = service.list(7L, "done", 2, 20);

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).status()).isEqualTo("DONE");
        assertThat(page.items().get(0).findingsCount()).isEqualTo(2);
    }

    @Test
    void listShouldRejectInvalidParams() {
        assertBizCode(() -> service.list(7L, null, 0, 20), ErrorCode.PARAM_INVALID);
        assertBizCode(() -> service.list(7L, null, 1, 0), ErrorCode.PARAM_INVALID);
        assertBizCode(() -> service.list(7L, null, 1, 101), ErrorCode.PARAM_INVALID);
        assertBizCode(() -> service.list(7L, "RUNNING", 1, 20), ErrorCode.PARAM_INVALID);
    }

    // ------------------------------------------------------------------ SSE

    @Test
    void streamShouldRejectForeignTask() {
        when(taskMapper.findById(100L)).thenReturn(task(100L, 8L, ReviewStatus.DONE));
        assertBizCode(() -> service.stream(7L, 100L), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void streamShouldReplayDoneForTerminalTask() {
        when(taskMapper.findById(100L)).thenReturn(task(100L, 7L, ReviewStatus.DONE));
        when(findingMapper.findByTaskId(100L)).thenReturn(sampleFindings().stream()
                .map(f -> finding(Severity.valueOf(f.severity()), Category.valueOf(f.category()), f.title()))
                .toList());

        assertThat(service.stream(7L, 100L)).isNotNull();
    }

    // ------------------------------------------------------------------ 辅助

    private void stubCommonCreate() {
        lenient().when(ruleService.resolveEnabledRules(7L, null)).thenReturn(List.of());
        lenient().when(cacheService.hashOf(anyString())).thenReturn("hash-1");
    }

    private void stubInsert(long id) {
        doAnswer(inv -> {
            ((ReviewTask) inv.getArgument(0)).setId(id);
            return 1;
        }).when(taskMapper).insert(any());
    }

    private ReviewCreateRequest sampleRequest(ReviewCreateRequest.RepositoryRef repo,
                                              ReviewCreateRequest.Selection selection) {
        return sampleRequest(repo, selection, null);
    }

    private ReviewCreateRequest sampleRequest(ReviewCreateRequest.RepositoryRef repo,
                                              ReviewCreateRequest.Selection selection,
                                              ReviewCreateRequest.Options options) {
        return new ReviewCreateRequest("selection", repo,
                List.of(new ReviewCreateRequest.FileContext("src/Test.java", "java", "class Test {}", selection, null)),
                options);
    }

    private List<AgentFinding> sampleFindings() {
        return List.of(
                new AgentFinding("src/Test.java", 1, 1, "MAJOR", "BUG", "空指针风险", "存在空指针", "加判空", "review-agent"),
                new AgentFinding("src/Test.java", 2, 2, "INFO", "STYLE", "命名建议", "命名不规范", "重命名", "review-agent"));
    }

    private ReviewTask task(long id, long userId, ReviewStatus status) {
        ReviewTask task = new ReviewTask();
        task.setId(id);
        task.setUserId(userId);
        task.setTriggerType(ReviewTrigger.SELECTION);
        task.setStatus(status);
        return task;
    }

    private ReviewFinding finding(Severity severity, Category category, String title) {
        ReviewFinding finding = new ReviewFinding();
        finding.setTaskId(100L);
        finding.setFilePath("src/Test.java");
        finding.setStartLine(1);
        finding.setEndLine(1);
        finding.setSeverity(severity);
        finding.setCategory(category);
        finding.setTitle(title);
        finding.setMessage("msg");
        finding.setSuggestion("fix");
        finding.setAgentSource("review-agent");
        return finding;
    }

    private void assertBizCode(org.junit.jupiter.api.function.Executable executable, ErrorCode expected) {
        assertThatThrownBy(executable::execute)
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).getErrorCode()).isEqualTo(expected));
    }
}
