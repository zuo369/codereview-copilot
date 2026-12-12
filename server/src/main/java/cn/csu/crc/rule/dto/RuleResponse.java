package cn.csu.crc.rule.dto;

import cn.csu.crc.common.enums.Severity;
import cn.csu.crc.rule.domain.ReviewRule;

/**
 * 规则响应体（列表与详情共用）。
 *
 * @param id             规则 ID
 * @param name           规则名称
 * @param description    规则说明
 * @param severity       默认严重级别
 * @param enabled        是否启用
 * @param promptFragment 提示词片段
 */
public record RuleResponse(Long id, String name, String description, Severity severity,
                           Boolean enabled, String promptFragment) {

    public static RuleResponse from(ReviewRule rule) {
        return new RuleResponse(rule.getId(), rule.getName(), rule.getDescription(),
                rule.getSeverity(), rule.getEnabled(), rule.getPromptFragment());
    }
}
