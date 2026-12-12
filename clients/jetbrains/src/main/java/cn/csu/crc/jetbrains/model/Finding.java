package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 单条评审意见，字段与 {@code shared/contracts} 的 {@code Finding} 对齐。
 *
 * @param severity  BLOCKER / MAJOR / MINOR / INFO
 * @param category  BUG / SECURITY / PERFORMANCE / MAINTAINABILITY / STYLE
 * @param title     一句话问题描述
 * @param message   问题详情与依据
 * @param suggestion 修改建议
 * @param agentSource 产出该意见的 Agent 标识
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Finding(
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
