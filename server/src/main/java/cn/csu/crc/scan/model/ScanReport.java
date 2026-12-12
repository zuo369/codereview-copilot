package cn.csu.crc.scan.model;

import cn.csu.crc.gateway.model.AgentFinding;

import java.util.List;
import java.util.Map;

/**
 * 扫描报告：原始问题列表 + 按文件 / 类别 / 严重级别的聚合视图（说明书流程二第 4 步）。
 *
 * @param findings   全部问题（按代理返回顺序）
 * @param byFile     文件路径 → 问题数（按路径字典序）
 * @param byCategory 类别 → 问题数（契约枚举顺序，未知名追加末尾）
 * @param bySeverity 严重级别 → 问题数（BLOCKER → MAJOR → MINOR → INFO）
 * @param summary    一句话摘要，如「共发现 4 个问题（1 阻断 / 1 严重 / 1 次要 / 1 提示）」
 */
public record ScanReport(
        List<AgentFinding> findings,
        Map<String, Long> byFile,
        Map<String, Long> byCategory,
        Map<String, Long> bySeverity,
        String summary) {
}
