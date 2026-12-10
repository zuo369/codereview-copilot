import http, { unwrap } from './http';
import type { ApiResponse, UsageSummary } from '@/types/contracts';

/** 用量与费用聚合（A2-6） */
export async function fetchUsageSummary(from?: string, to?: string): Promise<UsageSummary> {
  const res = await http.get<ApiResponse<UsageSummary>>('/api/v1/usage/summary', {
    params: { from, to },
  });
  return unwrap(res);
}
