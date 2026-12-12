package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 创建评审任务响应（HTTP 202）：{@code {reviewId, streamUrl}}。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReviewCreateResponse(long reviewId, String streamUrl) {
}
