import http, { unwrap } from './http';
import type { ApiResponse, PageResult, ReviewRule } from '@/types/contracts';

/** 规则列表（A2-5） */
export async function fetchRules(): Promise<PageResult<ReviewRule>> {
  const res = await http.get<ApiResponse<PageResult<ReviewRule> | ReviewRule[]>>('/api/v1/rules', {
    params: { page: 1, pageSize: 100 },
  });
  const data = unwrap(res) as PageResult<ReviewRule>;
  if (Array.isArray(data)) {
    return { list: data, total: data.length, page: 1, pageSize: data.length };
  }
  return data;
}

/** 新建规则 */
export async function createRule(rule: Partial<ReviewRule>): Promise<ReviewRule> {
  const res = await http.post<ApiResponse<ReviewRule>>('/api/v1/rules', rule);
  return unwrap(res);
}

/** 更新规则 */
export async function updateRule(id: number, rule: Partial<ReviewRule>): Promise<ReviewRule> {
  const res = await http.put<ApiResponse<ReviewRule>>(`/api/v1/rules/${id}`, rule);
  return unwrap(res);
}

/** 删除规则 */
export async function deleteRule(id: number): Promise<void> {
  const res = await http.delete<ApiResponse<null>>(`/api/v1/rules/${id}`);
  unwrap(res);
}
