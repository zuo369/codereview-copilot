package cn.csu.crc.review.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 创建评审任务请求，字段与 shared/contracts/review.schema.json 的 ReviewCreateRequest 对齐。
 *
 * <p>{@code trigger} 用小写契约值（selection / file / save / scan）；
 * {@code repository} 可空（插件未关联仓库时），提供时校验归属。</p>
 */
public record ReviewCreateRequest(
        @NotBlank(message = "trigger 不能为空")
        @Pattern(regexp = "selection|file|save|scan", message = "trigger 取值不合法")
        String trigger,

        @Valid
        RepositoryRef repository,

        @NotNull(message = "files 不能为空")
        @Size(min = 1, max = 20, message = "files 数量须在 1-20 之间")
        @Valid
        List<FileContext> files,

        @Valid
        Options options) {

    /** 仓库引用（契约 RepositoryRef）。 */
    public record RepositoryRef(@NotNull(message = "repository.id 不能为空") Long id, String branch, String commit) {
    }

    /** 单文件上下文（契约 FileContext）。 */
    public record FileContext(
            @NotBlank(message = "path 不能为空") String path,
            @NotBlank(message = "languageId 不能为空") String languageId,
            @NotBlank(message = "content 不能为空") String content,
            @Valid Selection selection,
            String diff) {
    }

    /** 行号选区（契约 Selection，行号从 1 起）。 */
    public record Selection(
            @Min(value = 1, message = "startLine 从 1 起") int startLine,
            @Min(value = 1, message = "endLine 从 1 起") int endLine) {
    }

    /** 评审选项（契约 ReviewOptions）。 */
    public record Options(String severityThreshold, List<Long> ruleIds) {
    }
}
