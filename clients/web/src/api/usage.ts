import http, { unwrap } from './http';
import type { ApiResponse, UsageDaily, UsageSummary } from '@/types/contracts';

/** 后端 summary 响应（B 端契约：totals 嵌套，无 byModel） */
interface BackendUsageSummary {
  totals?: { requests?: number; tokens?: number; cost?: number };
  daily?: UsageDaily[];
  byModel?: UsageDaily[];
}

/** 用量与费用聚合（A2-6）——totals 嵌套归一为前端扁平字段 */
export async function fetchUsageSummary(from?: string, to?: string): Promise<UsageSummary> {
  const res = await http.get<ApiResponse<BackendUsageSummary>>('/api/v1/usage/summary', {
    params: { from, to },
  });
  const data = unwrap(res) ?? {};
  const totals = data.totals ?? {};
  return {
    totalRequests: totals.requests ?? 0,
    totalTokens: totals.tokens ?? 0,
    totalCost: totals.cost ?? 0,
    daily: data.daily ?? [],
    byModel: data.byModel ?? [],
  };
}
