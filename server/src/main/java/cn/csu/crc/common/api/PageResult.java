package cn.csu.crc.common.api;

import lombok.Getter;

import java.util.List;

/**
 * 分页响应载荷，配合 {@link ApiResponse#ok(Object)} 使用。
 *
 * <p>约定见架构说明书 5.1 节：{@code page} 从 1 起，{@code pageSize} 默认 20、上限 100，响应含 {@code total}。</p>
 *
 * @param <T> 列表元素类型
 */
@Getter
public class PageResult<T> {

    private final long total;
    private final int page;
    private final int pageSize;
    private final List<T> items;

    private PageResult(long total, int page, int pageSize, List<T> items) {
        this.total = total;
        this.page = page;
        this.pageSize = pageSize;
        this.items = items;
    }

    public static <T> PageResult<T> of(long total, int page, int pageSize, List<T> items) {
        return new PageResult<>(total, page, pageSize, items);
    }

    /** 总页数（向上取整），供前端分页组件直接使用。 */
    public int getTotalPages() {
        return pageSize <= 0 ? 0 : (int) ((total + pageSize - 1) / pageSize);
    }
}
