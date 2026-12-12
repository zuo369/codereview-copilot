package cn.csu.crc.review.dto;

import cn.csu.crc.review.domain.ReviewTask;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * 历史列表条目（{@code GET /api/v1/reviews}），不含 findings 明细，仅含发现数。
 */
public record ReviewListItem(
        long id,
        String status,
        String trigger,
        Long repositoryId,
        String modelId,
        long promptTokens,
        long completionTokens,
        BigDecimal cost,
        long findingsCount,
        Long durationMs,
        LocalDateTime createdAt,
        LocalDateTime finishedAt) {

    public static ReviewListItem from(ReviewTask task, long findingsCount) {
        return new ReviewListItem(
                task.getId(),
                task.getStatus() != null ? task.getStatus().name() : null,
                task.getTriggerType() != null ? task.getTriggerType().name().toLowerCase(Locale.ROOT) : null,
                task.getRepositoryId(),
                task.getModelId(),
                task.getPromptTokens() != null ? task.getPromptTokens() : 0,
                task.getCompletionTokens() != null ? task.getCompletionTokens() : 0,
                task.getCost() != null ? task.getCost() : BigDecimal.ZERO,
                findingsCount,
                task.getDurationMs(),
                task.getCreatedAt(),
                task.getFinishedAt());
    }
}
