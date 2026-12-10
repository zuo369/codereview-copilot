package cn.csu.crc.scan.model;

/**
 * 扫描阶段进度事件（SSE {@code event: stage}，阶段值与 {@link cn.csu.crc.scan.ScanStatus} 枚举一致）。
 *
 * @param stage    阶段枚举名，如 {@code ANALYZING}
 * @param progress 进度百分比 0-100（单调不减）
 * @param detail   阶段说明文案
 */
public record ScanStageEvent(String stage, int progress, String detail) {
}
