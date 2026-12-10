import { ref } from 'vue';
import { getToken, isMockMode } from '@/api/http';
import type { ErrorEvent, Finding, StageEvent, Usage } from '@/types/contracts';

export interface SseHandlers {
  onStage?: (stage: StageEvent) => void;
  onFinding?: (finding: Finding) => void;
  onDone?: (summary: string, usage?: Usage) => void;
  onError?: (error: ErrorEvent) => void;
  onPing?: () => void;
}

/**
 * SSE 进度订阅 hook（A2-4 扫描进度 / A2-3 详情实时回显）。
 * 封装 EventSource：断线自动重连 1 次，仍失败降级为轮询（由调用方传入 pollFn）。
 */
export function useSse() {
  const connected = ref(false);

  function subscribe(
    streamUrl: string,
    handlers: SseHandlers,
    pollFn?: () => void | Promise<void>,
  ): () => void {
    const token = getToken();
    // EventSource 无法自定义 header，令牌经查询参数传递；
    // 开发环境同源（Vite 代理）无需额外处理，生产环境由后端校验该参数。
    const url = streamUrl.includes('?')
      ? `${streamUrl}&token=${encodeURIComponent(token ?? '')}`
      : `${streamUrl}?token=${encodeURIComponent(token ?? '')}`;

    // mock 模式：本地模拟进度事件流
    if (isMockMode()) {
      return mockStream(handlers);
    }

    let es: EventSource | null = null;
    let retried = false;
    let disposed = false;
    let retryTimer: ReturnType<typeof setTimeout> | undefined;

    const cleanup = () => {
      disposed = true;
      if (retryTimer) {
        clearTimeout(retryTimer);
      }
      es?.close();
      es = null;
    };

    const fallbackPoll = () => {
      if (!disposed && pollFn) {
        void pollFn();
      }
    };

    const connect = () => {
      if (disposed) {
        return;
      }
      es = new EventSource(url);
      connected.value = true;
      es.onopen = () => {
        connected.value = true;
      };
      const on = (name: string, fn: (e: MessageEvent) => void) => {
        es?.addEventListener(name, fn as EventListener);
      };
      on('stage', (e: MessageEvent) => {
        try {
          handlers.onStage?.(JSON.parse(e.data) as StageEvent);
        } catch {
          // 忽略解析失败
        }
      });
      on('finding', (e: MessageEvent) => {
        try {
          handlers.onFinding?.(JSON.parse(e.data) as Finding);
        } catch {
          // 忽略解析失败
        }
      });
      on('done', (e: MessageEvent) => {
        try {
          const data = JSON.parse(e.data) as { summary: string; usage?: Usage };
          handlers.onDone?.(data.summary, data.usage);
        } catch {
          handlers.onDone?.('任务完成');
        }
        cleanup();
      });
      es.onerror = () => {
        connected.value = false;
        if (disposed) {
          return;
        }
        if (!retried) {
          // 断线自动重连一次（EventSource 自身也会重连，此处控制总次数）
          retried = true;
          es?.close();
          retryTimer = setTimeout(connect, 1500);
        } else {
          // 仍失败 → 降级为轮询
          cleanup();
          fallbackPoll();
        }
      };
      on('ping', () => {
        handlers.onPing?.();
      });
    };

    connect();
    return cleanup;
  }

  return { connected, subscribe };
}

/** mock 模式：定时器模拟 stage 事件流（联调前自测） */
function mockStream(handlers: SseHandlers): () => void {
  const stages: StageEvent[] = [
    { stage: 'QUEUED', progress: 5, detail: '任务已进入队列' },
    { stage: 'CONTEXT_BUILD', progress: 15, detail: '构建仓库知识图谱' },
    { stage: 'ANALYZING', progress: 45, detail: '多 Agent 分批分析中' },
    { stage: 'REPORTING', progress: 85, detail: '生成扫描报告' },
  ];
  let index = 0;
  let disposed = false;
  const timer = setInterval(() => {
    if (disposed) {
      return;
    }
    if (index < stages.length) {
      handlers.onStage?.(stages[index]);
      index++;
    } else {
      handlers.onDone?.('扫描完成：共发现 12 个问题（1 阻断 / 3 严重 / 5 次要 / 3 提示）【mock 数据】');
      clearInterval(timer);
    }
  }, 900);
  return () => {
    disposed = true;
    clearInterval(timer);
  };
}
