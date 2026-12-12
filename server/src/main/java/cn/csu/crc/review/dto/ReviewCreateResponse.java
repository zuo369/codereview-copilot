package cn.csu.crc.review.dto;

/**
 * 创建评审任务响应：{@code {reviewId, streamUrl}}，HTTP 202 返回。
 */
public record ReviewCreateResponse(long reviewId, String streamUrl) {
}
