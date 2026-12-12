import type {
  ApiResponse,
  Finding,
  PageResult,
  ReviewCreateRequest,
  ReviewCreateResponse,
  ReviewRule,
  ReviewTask,
  ScanTask,
  Usage,
} from '../types/contracts';

/** API 调用错误：携带后端错误码分段（1xxx 认证 / 2xxx 参数 / 3xxx 任务 / 4xxx 模型 / 5xxx 系统） */
export class ApiError extends Error {
  constructor(
    public readonly code: number,
    message: string,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

/** SSE 事件处理器 */
export interface SseHandlers {
  onStage?: (stage: string, progress: number, detail: string) => void;
  onFinding?: (finding: Finding) => void;
  onDone?: (reviewId: number, summary: string, usage?: Usage) => void;
  onError?: (code: number, message: string) => void;
  onPing?: () => void;
}

export interface ScanCreateResponse {
  scanId: number;
}

/** 评审 API 客户端抽象：真实后端实现 + mock 实现（联调前自测）共用同一接口 */
export interface ReviewApiClient {
  createReview(req: ReviewCreateRequest): Promise<ReviewCreateResponse>;
  getReview(id: number): Promise<ReviewTask>;
  /** SSE 订阅；内部实现断线重连一次 + 轮询降级 */
  streamReview(id: number, handlers: SseHandlers): Promise<void>;
  createScan(body: unknown): Promise<ScanCreateResponse>;
  getScan(id: number): Promise<ScanTask>;
  listRules(): Promise<ReviewRule[]>;
}

/**
 * 统一解析后端响应体 { code, message, data }。
 * code !== 0 时抛出 ApiError。
 */
export function unwrap<T>(res: ApiResponse<T>): T {
  if (res.code !== 0) {
    throw new ApiError(res.code, res.message || '未知错误');
  }
  return res.data as T;
}

/** 解析分页响应（后端无分页字段时兜底） */
export function unwrapPage<T>(res: ApiResponse<PageResult<T> | T[]>): { list: T[]; total: number } {
  const data = unwrap(res);
  if (Array.isArray(data)) {
    return { list: data, total: data.length };
  }
  return { list: data.list ?? [], total: data.total ?? 0 };
}
