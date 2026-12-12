package cn.csu.crc.review.domain;

import cn.csu.crc.common.enums.ReviewStatus;
import cn.csu.crc.common.enums.ReviewTrigger;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 评审任务实体，对应表 {@code review_task}（选区/文件/保存/扫描共用）。
 */
@Data
public class ReviewTask {

    private Long id;

    private Long userId;

    /** 关联仓库，插件未关联仓库时为空 */
    private Long repositoryId;

    private ReviewTrigger triggerType;

    private ReviewStatus status;

    private String modelId;

    private Integer promptTokens;

    private Integer completionTokens;

    /** 估算费用（元） */
    private BigDecimal cost;

    private Long durationMs;

    private LocalDateTime createdAt;

    private LocalDateTime finishedAt;
}
