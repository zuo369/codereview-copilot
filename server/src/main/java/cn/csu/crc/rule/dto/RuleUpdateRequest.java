package cn.csu.crc.rule.dto;

import cn.csu.crc.common.enums.Severity;
import jakarta.validation.constraints.Size;

/**
 * 更新自定义规则请求（PUT /api/v1/rules/{id}），选择性更新：null 字段保持不变。
 *
 * @param name           新名称，null 不修改；改名时仍需用户内唯一
 * @param description    新说明，null 不修改
 * @param severity       新严重级别，null 不修改
 * @param enabled        启用开关，null 不修改
 * @param promptFragment 新提示词片段，null 不修改
 */
public record RuleUpdateRequest(
        @Size(max = 64, message = "规则名称长度不能超过 64")
        String name,

        @Size(max = 512, message = "规则说明长度不能超过 512")
        String description,

        Severity severity,

        Boolean enabled,

        @Size(max = 4000, message = "规则提示词片段长度不能超过 4000")
        String promptFragment) {
}
