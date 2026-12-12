package cn.csu.crc.scan.model;

import java.util.List;

/**
 * 扫描任务分页视图（{@code GET /api/v1/scans}）。
 *
 * <p>字段与前端分页契约 {@code PageResult {list, total, page, pageSize}} 对齐。
 *
 * @param list     当前页任务视图（按创建时间倒序）
 * @param total    任务总数
 * @param page     当前页码（从 1 起）
 * @param pageSize 每页条数
 */
public record ScanPageView(List<ScanTaskView> list, long total, int page, int pageSize) {
}
