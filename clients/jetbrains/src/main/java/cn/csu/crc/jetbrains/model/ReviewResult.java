package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 评审结果（SSE {@code done} 事件载荷），字段与契约 {@code ReviewResult} 对齐。
 *
 * <p>示例报文可能省略 {@code findings}（流式 finding 已单独推送），此处按空列表兜底。</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReviewResult(long reviewId, List<Finding> findings, String summary, Usage usage) {

    public ReviewResult {
        if (findings == null) {
            findings = List.of();
        }
    }
}
