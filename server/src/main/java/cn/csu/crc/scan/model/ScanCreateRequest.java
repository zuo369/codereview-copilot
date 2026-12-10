package cn.csu.crc.scan.model;

/**
 * 创建扫描任务请求体（{@code POST /api/v1/scans}）。
 *
 * <p>字段对齐架构说明书流程二：仓库地址、分支、增量或全量。
 *
 * @param repositoryUrl 仓库地址（必填，HTTP(S) 或 git 形式）
 * @param branch        目标分支（缺省 {@code main}）
 * @param mode          扫描模式（缺省 {@link ScanMode#INCREMENTAL}）
 */
public record ScanCreateRequest(String repositoryUrl, String branch, ScanMode mode) {

    public ScanCreateRequest {
        if (repositoryUrl == null || repositoryUrl.isBlank()) {
            throw new IllegalArgumentException("repositoryUrl 不能为空");
        }
        if (branch == null || branch.isBlank()) {
            branch = "main";
        }
        if (mode == null) {
            mode = ScanMode.INCREMENTAL;
        }
    }
}
