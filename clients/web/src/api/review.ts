import http, { toPageResult, unwrap } from './http';
import type { ApiResponse, PageResult, ReviewTask, ReviewTrigger } from '@/types/contracts';

export interface ReviewHistoryQuery {
  page: number;
  pageSize: number;
  status?: string;
  trigger?: ReviewTrigger | '';
  repositoryId?: number;
}

/** 评审历史（A2-3）：分页 + 筛选 */
export async function fetchReviewHistory(query: ReviewHistoryQuery): Promise<PageResult<ReviewTask>> {
  const params: Record<string, unknown> = {
    page: query.page,
    pageSize: query.pageSize,
  };
  if (query.status) {
    params.status = query.status;
  }
  if (query.trigger) {
    params.trigger = query.trigger;
  }
  if (query.repositoryId) {
    params.repositoryId = query.repositoryId;
  }
  const res = await http.get<ApiResponse<PageResult<ReviewTask> | ReviewTask[]>>('/api/v1/reviews', { params });
  return toPageResult<ReviewTask>(unwrap(res));
}

/** 评审详情（含 findings） */
export async function fetchReviewDetail(id: number): Promise<ReviewTask> {
  const res = await http.get<ApiResponse<ReviewTask>>(`/api/v1/reviews/${id}`);
  return unwrap(res);
}
