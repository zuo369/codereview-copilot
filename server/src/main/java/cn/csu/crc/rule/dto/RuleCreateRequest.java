package cn.csu.crc.rule.dto;

import cn.csu.crc.common.enums.Severity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建自定义规则请求（POST /api/v1/rules）。
 *
 * @param name           规则名称，同一用户下唯一
 * @param description    规则说明
 * @param severity       默认严重级别，null 时取 MINOR（与表默认值一致）
 * @param enabled        是否启用，null 时默认启用
 * @param promptFragment 注入评审提示词的规则片段
 */
public record RuleCreateRequest(
        @NotBlank(message = "规则名称不能为空")
        @Size(max = 64, message = "规则名称长度不能超过 64")
        String name,

        @Size(max = 512, message = "规则说明长度不能超过 512")
        String description,

        Severity severity,

        Boolean enabled,

        @NotBlank(message = "规则提示词片段不能为空")
        @Size(max = 4000, message = "规则提示词片段长度不能超过 4000")
        String promptFragment) {
}
