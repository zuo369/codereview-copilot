package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 评审任务详情（GET /api/v1/reviews/{id} 的 {@code data}）。
 *
 * <p>轮询降级时使用：DONE 后从 findings / summary / usage 组装 {@link ReviewResult}。</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReviewDetail(
        long id,
        String status,
        String trigger,
        Long repositoryId,
        String modelId,
        String createdAt,
        String finishedAt,
        List<Finding> findings,
        String summary,
        Usage usage) {

    public ReviewDetail {
        if (findings == null) {
            findings = List.of();
        }
    }
}
