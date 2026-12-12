package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * SSE {@code error} 事件载荷：任务失败原因。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SseErrorEvent(int code, String message) {
}
