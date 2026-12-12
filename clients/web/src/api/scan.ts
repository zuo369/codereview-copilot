import http, { toPageResult, unwrap } from './http';
import type { ApiResponse, PageResult, ScanTask } from '@/types/contracts';

/** 后端 ScanTaskView → 前端 ScanTask 归一：
 *  - scanId（32 位十六进制）→ id（列表路由参数）
 *  - report 嵌套结构（findings/byFile/byCategory/bySeverity/summary）→ 扁平字段（C 端扫描契约） */
function normalizeScanTask(data: unknown): ScanTask {
  const raw = (data ?? {}) as Partial<ScanTask> & {
    scanId?: number | string;
    report?: {
      summary?: string;
      findings?: ScanTask['findings'];
      byFile?: Record<string, number>;
      byCategory?: Record<string, number>;
      bySeverity?: Record<string, number>;
    } | null;
  };
  const report = raw.report ?? {};
  const toFileStats = (map?: Record<string, number>) =>
    map ? Object.entries(map).map(([filePath, count]) => ({ filePath, count })) : undefined;
  const toCategoryStats = (map?: Record<string, number>) =>
    map ? Object.entries(map).map(([category, count]) => ({ category: category as never, count })) : undefined;
  const toSeverityStats = (map?: Record<string, number>) =>
    map ? Object.entries(map).map(([severity, count]) => ({ severity: severity as never, count })) : undefined;
  return {
    ...raw,
    id: raw.scanId ?? raw.id ?? '',
    status: raw.status ?? '',
    summary: raw.summary ?? report.summary,
    findings: raw.findings ?? report.findings,
    fileStats: raw.fileStats ?? toFileStats(report.byFile),
    categoryStats: raw.categoryStats ?? toCategoryStats(report.byCategory),
    severityStats: raw.severityStats ?? toSeverityStats(report.bySeverity),
  };
}

/** 扫描任务列表（A2-4） */
export async function fetchScanList(): Promise<PageResult<ScanTask>> {
  const res = await http.get<ApiResponse<PageResult<ScanTask> | ScanTask[]>>('/api/v1/scans');
  const page = toPageResult<ScanTask>(unwrap(res));
  return { ...page, list: page.list.map(normalizeScanTask) };
}

/** 扫描详情（进度 + 报告聚合） */
export async function fetchScanDetail(id: number | string): Promise<ScanTask> {
  const res = await http.get<ApiResponse<ScanTask>>(`/api/v1/scans/${id}`);
  return normalizeScanTask(unwrap(res));
}
