package cn.csu.crc.scan;

import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.scan.model.ScanReport;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 报告聚合：按文件 / 类别 / 严重级别计数 + 摘要文案。 */
class ScanReportAggregatorTest {

    private static AgentFinding finding(String file, String severity, String category) {
        return new AgentFinding(file, 1, 1, severity, category, "t", "m", "s", "scan");
    }

    @Test
    void emptyFindings() {
        ScanReport report = ScanReportAggregator.aggregate(List.of());
        assertEquals(0, report.findings().size());
        assertTrue(report.byFile().isEmpty());
        assertTrue(report.byCategory().isEmpty());
        assertTrue(report.bySeverity().isEmpty());
        assertEquals("未发现问题", report.summary());
    }

    @Test
    void aggregatesByFileCategoryAndSeverity() {
        ScanReport report = ScanReportAggregator.aggregate(List.of(
                finding("src/b.java", "MAJOR", "BUG"),
                finding("src/a.java", "BLOCKER", "SECURITY"),
                finding("src/a.java", "INFO", "STYLE"),
                finding("src/b.java", "MAJOR", "BUG")));

        assertEquals(4, report.findings().size());
        // 文件按字典序
        assertEquals(List.of("src/a.java", "src/b.java"), List.copyOf(report.byFile().keySet()));
        assertEquals(2L, report.byFile().get("src/a.java"));
        assertEquals(2L, report.byFile().get("src/b.java"));
        // 严重级别按契约顺序（BLOCKER → MAJOR → MINOR → INFO），零值不出现
        assertEquals(List.of("BLOCKER", "MAJOR", "INFO"), List.copyOf(report.bySeverity().keySet()));
        assertEquals(2L, report.bySeverity().get("MAJOR"));
        // 类别按契约顺序（BUG → SECURITY → …）
        assertEquals(List.of("BUG", "SECURITY", "STYLE"), List.copyOf(report.byCategory().keySet()));
        assertEquals("共发现 4 个问题（1 阻断 / 2 严重 / 1 提示）", report.summary());
    }

    @Test
    void unknownValuesFallIntoOther() {
        ScanReport report = ScanReportAggregator.aggregate(List.of(
                finding("src/a.java", "UNKNOWN_SEVERITY", "UNKNOWN_CATEGORY"),
                finding("src/a.java", "INFO", "STYLE")));

        assertEquals(1L, report.bySeverity().get(ScanReportAggregator.OTHER));
        assertEquals(1L, report.byCategory().get(ScanReportAggregator.OTHER));
        // OTHER 不计入摘要标签，但总数包含
        assertEquals("共发现 2 个问题（1 提示）", report.summary());
    }

    @Test
    void nullFindingsRejected() {
        assertThrows(IllegalArgumentException.class, () -> ScanReportAggregator.aggregate(null));
    }
}
