package cn.csu.crc.review.service;

import cn.csu.crc.common.cache.ReviewCacheService;
import cn.csu.crc.common.enums.Category;
import cn.csu.crc.common.enums.ReviewStatus;
import cn.csu.crc.common.enums.ReviewTrigger;
import cn.csu.crc.common.enums.Severity;
import cn.csu.crc.common.dto.PageResponse;
import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import cn.csu.crc.gateway.AgentEventListener;
import cn.csu.crc.gateway.AgentGateway;
import cn.csu.crc.gateway.AgentGatewayException;
import cn.csu.crc.gateway.model.AgentErrorEvent;
import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.gateway.model.AgentReviewRequest;
import cn.csu.crc.gateway.model.AgentReviewResult;
import cn.csu.crc.gateway.model.AgentStageEvent;
import cn.csu.crc.gateway.model.AgentUsage;
import cn.csu.crc.review.domain.Repository;
import cn.csu.crc.review.domain.ReviewFinding;
import cn.csu.crc.review.domain.ReviewTask;
import cn.csu.crc.review.dto.ReviewCreateRequest;
import cn.csu.crc.review.dto.ReviewCreateResponse;
import cn.csu.crc.review.dto.ReviewDetailResponse;
import cn.csu.crc.review.dto.ReviewListItem;
import cn.csu.crc.review.mapper.RepositoryMapper;
import cn.csu.crc.review.mapper.ReviewFindingMapper;
import cn.csu.crc.review.mapper.ReviewTaskMapper;
import cn.csu.crc.rule.domain.ReviewRule;
import cn.csu.crc.rule.service.RuleService;
import cn.csu.crc.usage.service.UsageService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 评审编排：创建任务 → 查缓存/提交 Agent → SSE 事件转发 → 结果落库与用量结算。
 *
 * <p>面向 {@link AgentGateway} 接口编程（模块 C 提供实现，联调期装配 {@code MockAgentGateway}）。
 * 事件协议见 shared/contracts/sse-events.md；结果字段见 review.schema.json。</p>
 *
 * <p>进行中任务（agentTaskId 与内容哈希）保存在进程内 Map，单实例部署可用；
 * 重启后进行中任务无法续订，SSE 会立即收到 error 提示重新发起。</p>
 */
@Slf4j
@Service
public class ReviewService {

    private static final String STREAM_URL_TEMPLATE = "/api/v1/reviews/%d/stream";

    private final ReviewTaskMapper taskMapper;
    private final ReviewFindingMapper findingMapper;
    private final RepositoryMapper repositoryMapper;
    private final RuleService ruleService;
    private final AgentGateway agentGateway;
    private final ReviewCacheService cacheService;
    private final UsageService usageService;
    private final ObjectMapper objectMapper;
    private final long sseTimeoutMs;
    private final String agentModel;

    /** 运行态：评审任务 ID → agentTaskId / 内容哈希 / 完成标记。 */
    private final Map<Long, RunningTask> runningTasks = new ConcurrentHashMap<>();

    public ReviewService(ReviewTaskMapper taskMapper,
                         ReviewFindingMapper findingMapper,
                         RepositoryMapper repositoryMapper,
                         RuleService ruleService,
                         AgentGateway agentGateway,
                         ReviewCacheService cacheService,
                         UsageService usageService,
                         ObjectMapper objectMapper,
                         @Value("${crc.review.sse-timeout-ms:300000}") long sseTimeoutMs,
                         @Value("${crc.agent.model:default}") String agentModel) {
        this.taskMapper = taskMapper;
        this.findingMapper = findingMapper;
        this.repositoryMapper = repositoryMapper;
        this.ruleService = ruleService;
        this.agentGateway = agentGateway;
        this.cacheService = cacheService;
        this.usageService = usageService;
        this.objectMapper = objectMapper;
        this.sseTimeoutMs = sseTimeoutMs;
        this.agentModel = agentModel;
    }

    // ------------------------------------------------------------------ 创建

    /**
     * 创建评审任务：缓存命中直接产出 DONE 结果；未命中提交 Agent 并等待 SSE 订阅消费事件。
     */
    public ReviewCreateResponse create(Long userId, ReviewCreateRequest request) {
        ReviewTrigger trigger = parseTrigger(request.trigger());
        Long repositoryId = resolveRepository(userId, request.repository());
        List<Long> effectiveRuleIds = resolveRules(userId, request.options());
        validateSelections(request.files());
        String severityThreshold = normalizeThreshold(request.options());
        String contentHash = contentHashOf(request, effectiveRuleIds, severityThreshold);

        ReviewTask task = newTask(userId, repositoryId, trigger);
        taskMapper.insert(task);

        // 1) 缓存命中：不调用 Agent，直接按结果落库（不重复结算用量）
        Optional<AgentReviewResult> cached = readCache(contentHash);
        if (cached.isPresent()) {
            completeTask(task, cached.get(), null, false);
            log.info("评审缓存命中 reviewId={} hash={}", task.getId(), contentHash);
            return new ReviewCreateResponse(task.getId(), streamUrl(task.getId()));
        }

        // 2) 未命中：提交 Agent，创建后立即注册内部生命周期监听器（
        //    阶段推进与终态落库不依赖客户端订阅，支持轮询降级与断线重连）
        String agentTaskId;
        try {
            agentTaskId = agentGateway.submitReview(toGatewayRequest(trigger, request, effectiveRuleIds, repositoryId, severityThreshold));
        } catch (AgentGatewayException e) {
            finishError(task, e.getCode(), e.getMessage());
            throw new BizException(mapErrorCode(e.getCode()), "评审任务提交失败：" + e.getMessage());
        }
        RunningTask running = new RunningTask(agentTaskId, contentHash);
        runningTasks.put(task.getId(), running);
        agentGateway.subscribeEvents(agentTaskId, new LifecycleListener(task, running));
        return new ReviewCreateResponse(task.getId(), streamUrl(task.getId()));
    }

    // ------------------------------------------------------------------ 查询

    /** 任务详情（轮询降级端点）：DONE 时返回 findings/summary/usage。 */
    public ReviewDetailResponse get(Long userId, Long reviewId) {
        ReviewTask task = requireOwned(userId, reviewId);
        boolean done = task.getStatus() == ReviewStatus.DONE;
        List<ReviewFinding> findings = done ? findingMapper.findByTaskId(reviewId) : List.of();
        return new ReviewDetailResponse(
                task.getId(),
                task.getStatus() != null ? task.getStatus().name() : null,
                task.getTriggerType() != null ? task.getTriggerType().name().toLowerCase(Locale.ROOT) : null,
                task.getRepositoryId(),
                task.getModelId(),
                task.getCreatedAt(),
                task.getFinishedAt(),
                findings.stream().map(this::toFindingDto).toList(),
                done ? buildSummary(findings) : null,
                done ? toUsageDto(task) : null);
    }

    /** 历史列表（按用户隔离，可按状态过滤，分页）。 */
    public PageResponse<ReviewListItem> list(Long userId, String status, int page, int pageSize) {
        if (page < 1) {
            throw new BizException(ErrorCode.PARAM_INVALID, "page 从 1 起");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw new BizException(ErrorCode.PARAM_INVALID, "pageSize 取值 1-100");
        }
        ReviewStatus filter = null;
        if (status != null && !status.isBlank()) {
            try {
                filter = ReviewStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new BizException(ErrorCode.PARAM_INVALID, "status 取值不合法：" + status);
            }
        }
        long total = taskMapper.countByUser(userId, filter);
        List<ReviewTask> rows = taskMapper.findPageByUser(userId, filter, (page - 1) * pageSize, pageSize);
        // 列表页"发现"列：按任务统计 findings 数量（分页最多 100 行，逐行轻量 count）
        return new PageResponse<>(rows.stream()
                .map(row -> ReviewListItem.from(row, findingMapper.countByTaskId(row.getId())))
                .toList(), total, page, pageSize);
    }

    // ------------------------------------------------------------------ SSE

    /**
     * SSE 订阅：终态任务立即回放（done/error 后关闭）；进行中任务转发网关事件。
     *
     * <p>网关对迟到订阅者回放全量历史事件，断线重连天然获得完整流；
     * 多个订阅者并发时结果落库通过 {@link RunningTask} 内同步保证幂等。</p>
     */
    public SseEmitter stream(Long userId, Long reviewId) {
        ReviewTask task = requireOwned(userId, reviewId);
        SseEmitter emitter = new SseEmitter(sseTimeoutMs);

        if (task.getStatus() == ReviewStatus.DONE) {
            List<ReviewFinding> findings = findingMapper.findByTaskId(reviewId);
            send(emitter, "done", toGatewayResult(task, findings));
            emitter.complete();
            return emitter;
        }
        if (task.getStatus() != null && task.getStatus().isTerminal()) {
            send(emitter, "error", new AgentErrorEvent(ErrorCode.INTERNAL_ERROR.getCode(), "评审任务已失败，请重新发起"));
            emitter.complete();
            return emitter;
        }

        RunningTask running = runningTasks.get(reviewId);
        if (running == null) {
            send(emitter, "error", new AgentErrorEvent(ErrorCode.INTERNAL_ERROR.getCode(), "任务运行态已丢失，请重新发起评审"));
            emitter.complete();
            return emitter;
        }

        emitter.onTimeout(() -> log.debug("SSE 超时断开 reviewId={}", reviewId));
        emitter.onError(e -> log.debug("SSE 连接异常 reviewId={}: {}", reviewId, e.getMessage()));
        try {
            agentGateway.subscribeEvents(running.agentTaskId(), new StreamListener(emitter, reviewId));
        } catch (AgentGatewayException e) {
            send(emitter, "error", new AgentErrorEvent(e.getCode(), e.getMessage()));
            emitter.complete();
        }
        return emitter;
    }

    /**
     * 内部生命周期监听器：推进任务状态，并在终态完成落库、用量结算与缓存写入。
     *
     * <p>与客户端订阅无关地运行，保证不订阅/断线期间任务仍能完成落库（轮询降级与重连都依赖于此）。</p>
     */
    private final class LifecycleListener implements AgentEventListener {

        private final ReviewTask task;
        private final RunningTask running;

        private LifecycleListener(ReviewTask task, RunningTask running) {
            this.task = task;
            this.running = running;
        }

        @Override
        public void onStage(AgentStageEvent event) {
            updateStatusQuietly(task.getId(), event.stage());
        }

        @Override
        public void onFinding(AgentFinding finding) {
            // findings 在 done 时全量落库，过程中不持久化
        }

        @Override
        public void onDone(AgentReviewResult result) {
            synchronized (running) {
                if (!running.finished) {
                    running.finished = true;
                    completeTask(task, result, running.contentHash, true);
                }
            }
        }

        @Override
        public void onError(AgentErrorEvent error) {
            synchronized (running) {
                if (!running.finished) {
                    running.finished = true;
                    finishError(task, error.code(), error.message());
                }
            }
        }
    }

    /** SSE 事件转发监听器：只转发网关事件，终态落库由 {@link LifecycleListener} 负责。 */
    private final class StreamListener implements AgentEventListener {

        private final SseEmitter emitter;
        private final long reviewId;

        private StreamListener(SseEmitter emitter, long reviewId) {
            this.emitter = emitter;
            this.reviewId = reviewId;
        }

        @Override
        public void onStage(AgentStageEvent event) {
            send(emitter, "stage", event);
        }

        @Override
        public void onFinding(AgentFinding finding) {
            send(emitter, "finding", finding);
        }

        @Override
        public void onDone(AgentReviewResult result) {
            List<AgentFinding> findings = result.findings() != null ? result.findings() : List.of();
            send(emitter, "done", new AgentReviewResult(reviewId, findings,
                    buildSummaryOfAgentFindings(findings), result.usage()));
            emitter.complete();
        }

        @Override
        public void onError(AgentErrorEvent error) {
            send(emitter, "error", error);
            emitter.complete();
        }

        @Override
        public void onPing() {
            send(emitter, "ping", Map.of());
        }
    }

    // ------------------------------------------------------------------ 落库与结算

    /**
     * 完成任务：findings 落库 + 任务终态与用量 + 结算 usage（可选）+ 写结果缓存（可选）。
     *
     * @param cacheHash 非空时写入结果缓存（仅 Agent 真实产出的结果写入）
     * @param billUsage 是否结算用量（Agent 真实调用才记 token/费用）
     */
    private void completeTask(ReviewTask task, AgentReviewResult result, String cacheHash, boolean billUsage) {
        List<AgentFinding> rawFindings = result.findings() != null ? result.findings() : List.of();
        if (!rawFindings.isEmpty()) {
            findingMapper.batchInsert(rawFindings.stream().map(f -> toFindingEntity(task.getId(), f)).toList());
        }

        AgentUsage usage = result.usage();
        ReviewTask finish = new ReviewTask();
        finish.setId(task.getId());
        finish.setStatus(ReviewStatus.DONE);
        if (usage != null) {
            finish.setPromptTokens(safeInt(usage.promptTokens()));
            finish.setCompletionTokens(safeInt(usage.completionTokens()));
            finish.setCost(BigDecimal.valueOf(usage.cost()).setScale(4, RoundingMode.HALF_UP));
            finish.setDurationMs(usage.durationMs());
        }
        taskMapper.finish(finish);

        if (billUsage && usage != null) {
            usageService.recordUsage(task.getUserId(), null, 1,
                    usage.promptTokens() + usage.completionTokens(), finish.getCost());
        }
        if (cacheHash != null) {
            try {
                cacheService.put(cacheHash, objectMapper.writeValueAsString(result));
            } catch (JsonProcessingException e) {
                log.warn("评审结果缓存序列化失败 reviewId={}: {}", task.getId(), e.getMessage());
            }
        }
    }

    private void finishError(ReviewTask task, int code, String message) {
        ReviewTask finish = new ReviewTask();
        finish.setId(task.getId());
        finish.setStatus(ReviewStatus.ERROR);
        taskMapper.finish(finish);
        log.warn("评审任务失败 reviewId={} code={} message={}", task.getId(), code, message);
    }

    // ------------------------------------------------------------------ 组装辅助

    private ReviewTask newTask(Long userId, Long repositoryId, ReviewTrigger trigger) {
        ReviewTask task = new ReviewTask();
        task.setUserId(userId);
        task.setRepositoryId(repositoryId);
        task.setTriggerType(trigger);
        task.setStatus(ReviewStatus.QUEUED);
        return task;
    }

    private ReviewTask requireOwned(Long userId, Long reviewId) {
        ReviewTask task = reviewId != null ? taskMapper.findById(reviewId) : null;
        if (task == null || !Objects.equals(task.getUserId(), userId)) {
            // 不存在与他人任务统一 2004，不暴露存在性
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "评审任务不存在");
        }
        return task;
    }

    /** 终态（或回放）任务 → 契约 ReviewResult，reviewId 替换为后端自身 ID。 */
    private AgentReviewResult toGatewayResult(ReviewTask task, List<ReviewFinding> findings) {
        List<AgentFinding> agentFindings = findings.stream().map(this::toAgentFinding).toList();
        return new AgentReviewResult(task.getId(), agentFindings, buildSummary(findings), toAgentUsage(task));
    }

    private AgentUsage toAgentUsage(ReviewTask task) {
        return new AgentUsage(
                task.getPromptTokens() != null ? task.getPromptTokens() : 0,
                task.getCompletionTokens() != null ? task.getCompletionTokens() : 0,
                task.getCost() != null ? task.getCost().doubleValue() : 0.0,
                task.getDurationMs() != null ? task.getDurationMs() : 0L);
    }

    private ReviewDetailResponse.UsageDto toUsageDto(ReviewTask task) {
        return new ReviewDetailResponse.UsageDto(
                task.getPromptTokens() != null ? task.getPromptTokens() : 0,
                task.getCompletionTokens() != null ? task.getCompletionTokens() : 0,
                task.getCost() != null ? task.getCost() : BigDecimal.ZERO,
                task.getDurationMs());
    }

    private ReviewDetailResponse.FindingDto toFindingDto(ReviewFinding f) {
        return new ReviewDetailResponse.FindingDto(
                f.getFilePath(), f.getStartLine(), f.getEndLine(),
                f.getSeverity() != null ? f.getSeverity().name() : null,
                f.getCategory() != null ? f.getCategory().name() : null,
                f.getTitle(), f.getMessage(), f.getSuggestion(), f.getAgentSource());
    }

    private AgentFinding toAgentFinding(ReviewFinding f) {
        return new AgentFinding(
                f.getFilePath(), f.getStartLine(), f.getEndLine(),
                f.getSeverity() != null ? f.getSeverity().name() : null,
                f.getCategory() != null ? f.getCategory().name() : null,
                f.getTitle(), f.getMessage(), f.getSuggestion(), f.getAgentSource());
    }

    private ReviewFinding toFindingEntity(Long taskId, AgentFinding f) {
        ReviewFinding entity = new ReviewFinding();
        entity.setTaskId(taskId);
        entity.setFilePath(f.filePath());
        entity.setStartLine(f.startLine());
        entity.setEndLine(f.endLine());
        entity.setSeverity(parseEnum(Severity.class, f.severity(), Severity.INFO));
        entity.setCategory(parseEnum(Category.class, f.category(), Category.MAINTAINABILITY));
        entity.setTitle(f.title());
        entity.setMessage(f.message());
        entity.setSuggestion(f.suggestion());
        entity.setAgentSource(f.agentSource());
        return entity;
    }

    /** 统计摘要（实体来源），如「共发现 3 个问题（1 阻断 / 2 提示）」；空结果为「未发现问题」。 */
    private String buildSummary(List<ReviewFinding> findings) {
        Map<String, Long> counts = findings.stream()
                .filter(f -> f.getSeverity() != null)
                .collect(Collectors.groupingBy(f -> f.getSeverity().name(), Collectors.counting()));
        return summarize(findings.size(), counts);
    }

    /** 统计摘要（Agent 事件来源，SSE done 仅针对本次结果，不依赖落库时序）。 */
    private String buildSummaryOfAgentFindings(List<AgentFinding> findings) {
        Map<String, Long> counts = findings.stream()
                .filter(f -> f.severity() != null)
                .collect(Collectors.groupingBy(AgentFinding::severity, Collectors.counting()));
        return summarize(findings.size(), counts);
    }

    private String summarize(int total, Map<String, Long> counts) {
        if (total == 0) {
            return "未发现问题";
        }
        StringBuilder detail = new StringBuilder();
        appendCount(detail, counts.get(Severity.BLOCKER.name()), "阻断");
        appendCount(detail, counts.get(Severity.MAJOR.name()), "严重");
        appendCount(detail, counts.get(Severity.MINOR.name()), "次要");
        appendCount(detail, counts.get(Severity.INFO.name()), "提示");
        return "共发现 " + total + " 个问题（" + detail + "）";
    }

    private void appendCount(StringBuilder sb, Long count, String label) {
        if (count == null || count == 0) {
            return;
        }
        if (sb.length() > 0) {
            sb.append(" / ");
        }
        sb.append(count).append(' ').append(label);
    }

    // ------------------------------------------------------------------ 请求解析与缓存

    private ReviewTrigger parseTrigger(String trigger) {
        try {
            return ReviewTrigger.valueOf(trigger.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "trigger 取值不合法：" + trigger);
        }
    }

    private Long resolveRepository(Long userId, ReviewCreateRequest.RepositoryRef repo) {
        if (repo == null || repo.id() == null) {
            return null;
        }
        Repository repository = repositoryMapper.findById(repo.id());
        if (repository == null || !Objects.equals(repository.getUserId(), userId)) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "仓库不存在");
        }
        return repo.id();
    }

    private List<Long> resolveRules(Long userId, ReviewCreateRequest.Options options) {
        List<Long> ruleIds = options != null ? options.ruleIds() : null;
        List<ReviewRule> rules = ruleService.resolveEnabledRules(userId, ruleIds);
        return rules.stream().map(ReviewRule::getId).toList();
    }

    private void validateSelections(List<ReviewCreateRequest.FileContext> files) {
        for (ReviewCreateRequest.FileContext file : files) {
            ReviewCreateRequest.Selection selection = file.selection();
            if (selection != null && selection.startLine() > selection.endLine()) {
                throw new BizException(ErrorCode.PARAM_INVALID, "selection 行号不合法：startLine 不能大于 endLine");
            }
        }
    }

    private String normalizeThreshold(ReviewCreateRequest.Options options) {
        if (options == null || options.severityThreshold() == null || options.severityThreshold().isBlank()) {
            return null;
        }
        try {
            return Severity.valueOf(options.severityThreshold().trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "severityThreshold 取值不合法：" + options.severityThreshold());
        }
    }

    /** 缓存键输入：请求内容 + 生效规则集 + 严重度阈值 + 模型，任一变化即未命中。 */
    private String contentHashOf(ReviewCreateRequest request, List<Long> ruleIds, String severityThreshold) {
        try {
            String payload = request.trigger() + '|' + objectMapper.writeValueAsString(request)
                    + '|' + ruleIds + '|' + severityThreshold + '|' + agentModel;
            return cacheService.hashOf(payload);
        } catch (JsonProcessingException e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "评审内容序列化失败");
        }
    }

    private Optional<AgentReviewResult> readCache(String contentHash) {
        return cacheService.get(contentHash).flatMap(json -> {
            try {
                return Optional.of(objectMapper.readValue(json, AgentReviewResult.class));
            } catch (JsonProcessingException e) {
                log.warn("评审缓存内容不可解析，按未命中处理: {}", e.getMessage());
                return Optional.empty();
            }
        });
    }

    private AgentReviewRequest toGatewayRequest(ReviewTrigger trigger,
                                                ReviewCreateRequest request,
                                                List<Long> ruleIds,
                                                Long repositoryId,
                                                String severityThreshold) {
        // 契约要求 repository 必填（id/branch/commit 均为 required）：未关联仓库时用占位 id=0，
        // branch/commit 缺省用空串（契约类型为 string）；Agent 端 rag/summary 等依赖 repository.id
        String branch = request.repository() != null && request.repository().branch() != null
                ? request.repository().branch() : "";
        String commit = request.repository() != null && request.repository().commit() != null
                ? request.repository().commit() : "";
        AgentReviewRequest.Repository repo = new AgentReviewRequest.Repository(
                repositoryId != null ? repositoryId : 0L, branch, commit);
        List<AgentReviewRequest.FileContext> files = request.files().stream()
                .map(f -> new AgentReviewRequest.FileContext(
                        f.path(), f.languageId(), f.content(),
                        f.selection() != null
                                ? new AgentReviewRequest.Selection(f.selection().startLine(), f.selection().endLine())
                                : null,
                        f.diff()))
                .toList();
        AgentReviewRequest.Options options = new AgentReviewRequest.Options(severityThreshold, ruleIds);
        return new AgentReviewRequest(trigger.name().toLowerCase(Locale.ROOT), repo, files, options);
    }

    // ------------------------------------------------------------------ 通用辅助

    private void updateStatusQuietly(Long taskId, String stage) {
        if (stage == null) {
            return;
        }
        try {
            ReviewStatus status = ReviewStatus.valueOf(stage.trim().toUpperCase(Locale.ROOT));
            if (!status.isTerminal()) {
                taskMapper.updateStatus(taskId, status);
            }
        } catch (IllegalArgumentException e) {
            log.debug("忽略未知阶段 reviewId={} stage={}", taskId, stage);
        }
    }

    private void send(SseEmitter emitter, String eventName, Object data) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // 客户端已断开属正常情况，事件日志由网关保留供重连回放
            log.debug("SSE 发送失败 event={}: {}", eventName, e.getMessage());
        }
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, E fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static int safeInt(long value) {
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }

    private static ErrorCode mapErrorCode(int code) {
        for (ErrorCode errorCode : ErrorCode.values()) {
            if (errorCode.getCode() == code) {
                return errorCode;
            }
        }
        return ErrorCode.AGENT_UNAVAILABLE;
    }

    private static String streamUrl(Long reviewId) {
        return String.format(STREAM_URL_TEMPLATE, reviewId);
    }

    /** 进行中任务运行态。 */
    private static final class RunningTask {

        private final String agentTaskId;
        private final String contentHash;

        /** 终态处理标记：多订阅者并发收到 done/error 时只落库一次。 */
        private boolean finished;

        private RunningTask(String agentTaskId, String contentHash) {
            this.agentTaskId = agentTaskId;
            this.contentHash = contentHash;
        }

        private String agentTaskId() {
            return agentTaskId;
        }
    }
}
