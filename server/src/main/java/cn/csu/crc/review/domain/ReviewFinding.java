package cn.csu.crc.review.domain;

import cn.csu.crc.common.enums.Category;
import cn.csu.crc.common.enums.Severity;
import lombok.Data;

/**
 * 评审意见明细实体，对应表 {@code review_finding}。
 *
 * <p>字段与 shared/contracts/review.schema.json 的 Finding 一一对应。</p>
 */
@Data
public class ReviewFinding {

    private Long id;

    private Long taskId;

    private String filePath;

    /** 起始行（从 1 起） */
    private Integer startLine;

    /** 结束行（从 1 起） */
    private Integer endLine;

    private Severity severity;

    private Category category;

    private String title;

    private String message;

    private String suggestion;

    /** 产出该意见的 Agent 标识，如 review-agent */
    private String agentSource;
}
