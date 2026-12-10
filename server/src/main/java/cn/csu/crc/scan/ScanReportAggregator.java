package cn.csu.crc.scan;

import cn.csu.crc.gateway.model.AgentFinding;
import cn.csu.crc.scan.model.ScanReport;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 扫描报告聚合器：把问题列表按文件 / 类别 / 严重级别聚合，并生成一句话摘要
 * （说明书流程二第 4 步：问题列表、按文件/类别/严重级别聚合）。
 *
 * <p>纯函数、无状态、不依赖框架，便于独立单测。
 */
public final class ScanReportAggregator {

    /** 严重级别契约顺序（BLOCKER 最重）。 */
    private static final List<String> SEVERITY_ORDER = List.of("BLOCKER", "MAJOR", "MINOR", "INFO");

    /** 类别契约顺序。 */
    private static final List<String> CATEGORY_ORDER =
            List.of("BUG", "SECURITY", "PERFORMANCE", "MAINTAINABILITY", "STYLE");

    /** 摘要中文标签（对齐评审 done 事件文案）。 */
    private static final Map<String, String> SEVERITY_LABEL = Map.of(
            "BLOCKER", "阻断",
            "MAJOR", "严重",
            "MINOR", "次要",
            "INFO", "提示");

    public static final String OTHER = "OTHER";

    private ScanReportAggregator() {
    }

    /**
     * 聚合问题列表（入参不允许为 null；未知枚举值归入 {@link #OTHER}，不丢弃）。
     */
    public static ScanReport aggregate(List<AgentFinding> findings) {
        if (findings == null) {
            throw new IllegalArgumentException("findings 不能为 null");
        }
        List<AgentFinding> all = List.copyOf(findings);

        Map<String, Long> byFile = new TreeMap<>();
        Map<String, Long> byCategory = orderedCounts(all, AgentFinding::category, CATEGORY_ORDER);
        Map<String, Long> bySeverity = orderedCounts(all, AgentFinding::severity, SEVERITY_ORDER);
        for (AgentFinding finding : all) {
            byFile.merge(finding.filePath(), 1L, Long::sum);
        }

        return new ScanReport(all, byFile, byCategory, bySeverity, summarize(all.size(), bySeverity));
    }

    private static Map<String, Long> orderedCounts(
            List<AgentFinding> findings,
            java.util.function.Function<AgentFinding, String> classifier,
            List<String> order) {
        Map<String, Long> raw = new TreeMap<>();
        for (AgentFinding finding : findings) {
            String key = classifier.apply(finding);
            if (key == null || !order.contains(key)) {
                key = OTHER;
            }
            raw.merge(key, 1L, Long::sum);
        }
        Map<String, Long> ordered = new LinkedHashMap<>();
        for (String key : order) {
            if (raw.containsKey(key)) {
                ordered.put(key, raw.get(key));
            }
        }
        if (raw.containsKey(OTHER)) {
            ordered.put(OTHER, raw.get(OTHER));
        }
        return ordered;
    }

    /** 示例：「共发现 4 个问题（1 阻断 / 1 严重 / 1 次要 / 1 提示）」；无问题返回「未发现问题」。 */
    private static String summarize(int total, Map<String, Long> bySeverity) {
        if (total == 0) {
            return "未发现问题";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Long> entry : bySeverity.entrySet()) {
            if (OTHER.equals(entry.getKey())) {
                continue;
            }
            parts.add(entry.getValue() + " " + SEVERITY_LABEL.get(entry.getKey()));
        }
        return "共发现 " + total + " 个问题（" + String.join(" / ", parts) + "）";
    }
}
