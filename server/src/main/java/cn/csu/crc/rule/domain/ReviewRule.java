package cn.csu.crc.rule.domain;

import cn.csu.crc.common.enums.Severity;
import lombok.Data;

/**
 * 自定义评审规则实体，对应表 {@code review_rule}。
 */
@Data
public class ReviewRule {

    private Long id;

    private Long userId;

    private String name;

    private String description;

    /** 该规则问题的默认严重级别 */
    private Severity severity;

    private Boolean enabled;

    /** 注入评审提示词的规则片段 */
    private String promptFragment;
}
