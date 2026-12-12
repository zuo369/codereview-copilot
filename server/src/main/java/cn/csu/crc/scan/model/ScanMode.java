package cn.csu.crc.scan.model;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * 扫描模式（说明书 5.2：创建扫描任务时指定增量或全量）。
 *
 * <p>请求体兼容前端小写（{@code incremental} / {@code full}）：反序列化忽略大小写。
 */
public enum ScanMode {

    /** 增量扫描：仅评审与最近一次提交的差异部分。 */
    INCREMENTAL,

    /** 全量扫描：评审仓库全部源码。 */
    FULL;

    /**
     * 宽松解析（忽略大小写与首尾空白），非法值抛 {@link IllegalArgumentException}
     * （经控制器转为 400 / 2001）。
     */
    @JsonCreator
    public static ScanMode fromValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("mode 不能为空（INCREMENTAL / FULL）");
        }
        try {
            return valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "不支持的扫描模式：" + value + "（可选 INCREMENTAL / FULL）");
        }
    }
}
