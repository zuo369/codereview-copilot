package cn.csu.crc.review.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 评审任务详情（轮询降级端点 {@code GET /api/v1/reviews/{id}}）。
 *
 * <p>非终态时 {@code findings/summary/usage} 为空；终态 DONE 时返回完整结果。
 * {@code summary} 由落库 findings 统计生成，格式与契约示例一致（如「共发现 5 个问题（1 阻断 / 2 严重）」。</p>
 */
public record ReviewDetailResponse(
        long id,
        String status,
        String trigger,
        Long repositoryId,
        String modelId,
        LocalDateTime createdAt,
        LocalDateTime finishedAt,
        List<FindingDto> findings,
        String summary,
        UsageDto usage) {

    /** 单条评审意见（契约 Finding）。 */
    public record FindingDto(
            String filePath,
            int startLine,
            int endLine,
            String severity,
            String category,
            String title,
            String message,
            String suggestion,
            String agentSource) {
    }

    /** 用量信息（契约 Usage，cost 保留 4 位小数）。 */
    public record UsageDto(long promptTokens, long completionTokens, BigDecimal cost, Long durationMs) {
    }
}
