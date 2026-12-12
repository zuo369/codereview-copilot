package cn.csu.crc.scan.model;

import cn.csu.crc.scan.ScanStatus;

/**
 * 扫描任务视图（{@code GET /api/v1/scans/{id}} 返回：进度与报告摘要）。
 *
 * @param scanId       后端扫描任务 ID
 * @param status       当前状态
 * @param progress     进度百分比 0-100
 * @param report       完成后为完整报告，进行中为 null
 * @param errorCode    失败时的错误码（分段见契约：3xxx 任务、4xxx 模型服务、5xxx 系统）
 * @param errorMessage 失败原因
 */
public record ScanTaskView(
        String scanId,
        ScanStatus status,
        int progress,
        ScanReport report,
        Integer errorCode,
        String errorMessage) {

    /** 列表页展示用的一句话摘要：报告摘要 > 错误信息 > 状态名。 */
    public String summary() {
        if (report != null) {
            return report.summary();
        }
        if (errorMessage != null) {
            return errorMessage;
        }
        return status.name();
    }
}
