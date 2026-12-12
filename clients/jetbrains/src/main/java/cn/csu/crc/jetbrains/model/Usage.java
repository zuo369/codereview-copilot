package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 用量信息（token / 费用 / 耗时），字段与契约 {@code Usage} 对齐。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Usage(int promptTokens, int completionTokens, double cost, Integer durationMs) {
}
