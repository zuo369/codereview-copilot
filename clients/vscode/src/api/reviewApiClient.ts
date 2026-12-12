import type {
  Finding,
  ReviewCreateRequest,
  ReviewCreateResponse,
  ReviewRule,
  ReviewTask,
  ScanTask,
  SseEvent,
} from '../types/contracts';
import { consumeSseStream } from './sseClient';
import {
  ApiError,
  ReviewApiClient,
  ScanCreateResponse,
  SseHandlers,
  unwrap,
  unwrapPage,
} from './types';

const REQUEST_TIMEOUT_MS = 30000;
/** 轮询降级间隔与上限 */
const POLL_INTERVAL_MS = 2000;
const POLL_MAX_ATTEMPTS = 90;
/** 轮询结束的任务状态 */
const TERMINAL_STATUS = new Set(['DONE', 'SUCCESS', 'COMPLETED', 'FAILED', 'ERROR', 'CANCELLED']);

/**
 * 真实后端 REST 客户端（A1-5）。
 * 所有请求注入 Bearer 设备令牌；错误统一转为 ApiError。
 */
export class HttpReviewApiClient implements ReviewApiClient {
  constructor(
    private readonly serverUrl: string,
    private readonly token: string,
  ) {}

  private async request<T>(path: string, init: RequestInit = {}): Promise<T> {
    const res = await fetch(`${this.serverUrl}${path}`, {
      ...init,
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json',
        Authorization: `Bearer ${this.token}`,
        ...(init.headers ?? {}),
      },
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
    let body: unknown;
    try {
      body = await res.json();
    } catch {
      throw new ApiError(5000, `后端响应异常（HTTP ${res.status}）`);
    }
    return unwrap(body as { code: number; message: string; data: T });
  }

  async createReview(req: ReviewCreateRequest): Promise<ReviewCreateResponse> {
    return this.request<ReviewCreateResponse>('/api/v1/reviews', {
      method: 'POST',
      body: JSON.stringify(req),
    });
  }

  async getReview(id: number): Promise<ReviewTask> {
    return this.request<ReviewTask>(`/api/v1/reviews/${id}`);
  }

  async createScan(body: unknown): Promise<ScanCreateResponse> {
    return this.request<ScanCreateResponse>('/api/v1/scans', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  async getScan(id: number): Promise<ScanTask> {
    return this.request<ScanTask>(`/api/v1/scans/${id}`);
  }

  async listRules(): Promise<ReviewRule[]> {
    const page = await this.request<{ list?: ReviewRule[]; total?: number } | ReviewRule[]>(
      '/api/v1/rules?page=1&pageSize=100',
    );
    const parsed = unwrapPage<ReviewRule>({
      code: 0,
      message: 'ok',
      data: page as never,
    } as never);
    return parsed.list;
  }

  /**
   * SSE 订阅：断线后自动重连一次，仍失败回退轮询 GET /api/v1/reviews/{id}。
   */
  async streamReview(id: number, handlers: SseHandlers): Promise<void> {
    const url = `${this.serverUrl}/api/v1/reviews/${id}/stream`;
    let attempt = 0;
    for (;;) {
      attempt++;
      try {
        await this.consumeSseOnce(url, handlers);
        return; // 正常收尾（done / error / 服务端关流）
      } catch {
        if (attempt >= 2) {
          // 已重连一次仍失败 → 轮询降级
          await this.pollUntilDone(id, handlers);
          return;
        }
        // 第一次失败：短暂等待后重连
        await new Promise((r) => setTimeout(r, 1000));
      }
    }
  }

  private async consumeSseOnce(url: string, handlers: SseHandlers): Promise<void> {
    const res = await fetch(url, {
      headers: {
        Accept: 'text/event-stream',
        Authorization: `Bearer ${this.token}`,
      },
    });
    if (!res.ok) {
      let message = `SSE 订阅失败（HTTP ${res.status}）`;
      try {
        const body = (await res.json()) as { message?: string };
        if (body.message) {
          message = body.message;
        }
      } catch {
        // 忽略解析失败
      }
      throw new ApiError(3000 + res.status, message);
    }
    if (res.headers.get('content-type')?.includes('text/event-stream') !== true) {
      // 非事件流（如直接返回 JSON 结果）→ 走轮询
      throw new ApiError(3000, '服务端未返回事件流');
    }

    let finished = false;
    await consumeSseStream(
      res,
      (event: SseEvent) => {
        switch (event.type) {
          case 'stage':
            handlers.onStage?.(event.data.stage, event.data.progress, event.data.detail);
            break;
          case 'finding':
            handlers.onFinding?.(event.data as Finding);
            break;
          case 'done':
            finished = true;
            handlers.onDone?.(event.data.reviewId, event.data.summary, event.data.usage);
            break;
          case 'error':
            finished = true;
            handlers.onError?.(event.data.code, event.data.message);
            break;
          case 'ping':
            handlers.onPing?.();
            break;
          case 'unknown':
            // 未知事件类型：忽略并记录（契约要求不崩溃）
            console.warn('[CodeReview Copilot] 忽略未知 SSE 事件', event.raw);
            break;
        }
      },
      () => {
        // 空闲超时（心跳缺失）视为断线
        throw new SseIdleError('SSE 长时间无数据（心跳缺失），判定断线');
      },
    );
    if (!finished) {
      // 服务端关闭流但未收到 done/error：按失败处理并轮询兜底
      throw new SseIdleError('SSE 连接被关闭但未收到结束事件');
    }
  }

  /** 轮询降级：拉取任务结果直到终态（A1-5） */
  private async pollUntilDone(id: number, handlers: SseHandlers): Promise<void> {
    for (let i = 0; i < POLL_MAX_ATTEMPTS; i++) {
      const task = await this.getReview(id);
      if (TERMINAL_STATUS.has(task.status ?? '')) {
        if ((task.status === 'FAILED' || task.status === 'ERROR' || task.status === 'CANCELLED') && !task.findings?.length) {
          handlers.onError?.(3000, `评审失败（${task.status}）`);
        } else {
          task.findings?.forEach((f) => handlers.onFinding?.(f));
          handlers.onDone?.(
            task.id,
            task.summary ?? `共发现 ${task.findings?.length ?? 0} 个问题`,
            task.usage,
          );
        }
        return;
      }
      await new Promise((r) => setTimeout(r, POLL_INTERVAL_MS));
    }
    handlers.onError?.(3001, '轮询等待评审结果超时，请稍后在评审历史中查看');
  }
}

/** 内部断线标记错误（不对外展示） */
class SseIdleError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'SseIdleError';
  }
}
