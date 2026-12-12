package cn.csu.crc.common.dto;

import java.util.List;

/**
 * 通用分页响应体（作为 {@code ApiResponse.data} 的载荷）。
 *
 * @param items    当前页数据
 * @param total    总记录数
 * @param page     当前页码（从 1 起）
 * @param pageSize 每页条数
 * @param <T>      条目类型
 */
public record PageResponse<T>(List<T> items, long total, int page, int pageSize) {
}
