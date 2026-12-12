package cn.csu.crc.gateway.model;

import java.util.List;

/**
 * 评审请求，字段与契约 ReviewCreateRequest 对齐。
 * 未使用的可选字段允许为 null（如 selection / diff / options）。
 */
public record AgentReviewRequest(
        String trigger,
        Repository repository,
        List<FileContext> files,
        Options options) {

    /** 仓库元数据（契约 RepositoryRef）。 */
    public record Repository(long id, String branch, String commit) {
    }

    /** 单文件上下文（契约 FileContext）。 */
    public record FileContext(String path, String languageId, String content, Selection selection, String diff) {
    }

    /** 行号选区（契约 Selection）。 */
    public record Selection(int startLine, int endLine) {
    }

    /** 评审选项（契约 ReviewOptions）。 */
    public record Options(String severityThreshold, List<Long> ruleIds) {
    }
}
