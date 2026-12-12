package cn.csu.crc.jetbrains.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 创建评审任务请求（POST /api/v1/reviews），字段与 {@code shared/contracts} 的
 * {@code ReviewCreateRequest} 对齐。
 *
 * <p>{@code repository} 可选：后端在缺省时按无仓库任务处理（本地临时评审场景）；
 * {@code options} 可选：缺省使用默认规则集与阈值。</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReviewCreateRequest(
        String trigger,
        RepositoryRef repository,
        List<FileContext> files,
        Options options) {

    /** 仓库元数据；id 由后端分配，本地评审可不传。 */
    public record RepositoryRef(long id, String branch, String commit) {
    }

    /** 单文件上下文：path 为仓库相对路径，统一使用 / 分隔。 */
    public record FileContext(String path, String languageId, String content, Selection selection, String diff) {
    }

    /** 行号选区，1 起始。 */
    public record Selection(int startLine, int endLine) {
    }

    /** 评审选项：低于 threshold 的问题不回传；ruleIds 为空表示使用默认规则集。 */
    public record Options(String severityThreshold, List<Long> ruleIds) {
    }
}
