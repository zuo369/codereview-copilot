import http, { unwrap } from './http';
import type { ApiResponse, PageResult, ScanTask } from '@/types/contracts';

/** 扫描任务列表（A2-4） */
export async function fetchScanList(): Promise<PageResult<ScanTask>> {
  const res = await http.get<ApiResponse<PageResult<ScanTask> | ScanTask[]>>('/api/v1/scans');
  const data = unwrap(res) as PageResult<ScanTask>;
  if (Array.isArray(data)) {
    return { list: data, total: data.length, page: 1, pageSize: data.length };
  }
  return data;
}

/** 扫描详情（进度 + 报告聚合） */
export async function fetchScanDetail(id: number): Promise<ScanTask> {
  const res = await http.get<ApiResponse<ScanTask>>(`/api/v1/scans/${id}`);
  return unwrap(res);
}
