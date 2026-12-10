import type { SseEvent } from '../types/contracts';

/**
 * SSE 流式读取（A1-5）。
 * 使用 VS Code 内置 fetch（undici）流式解析 event:/data: 块，
 * 兼容 \r\n 与 \n 换行；未知事件类型返回 { type: 'unknown' } 由上层忽略。
 */
export async function consumeSseStream(
  response: Response,
  onEvent: (event: SseEvent) => void,
  onTimeout: () => void,
  idleTimeoutMs = 35000,
): Promise<void> {
  const body = response.body;
  if (!body) {
    throw new Error('响应体为空，无法订阅事件流');
  }

  const reader = body.getReader();
  const decoder = new TextDecoder('utf-8');
  let buffer = '';
  let idleTimer: ReturnType<typeof setTimeout> | undefined;

  const resetIdleTimer = () => {
    if (idleTimer) {
      clearTimeout(idleTimer);
    }
    idleTimer = setTimeout(onTimeout, idleTimeoutMs);
  };

  try {
    resetIdleTimer();
    for (;;) {
      const { done, value } = await reader.read();
      if (done) {
        break;
      }
      buffer += decoder.decode(value, { stream: true });
      // SSE 事件以空行分隔
      let sep = buffer.indexOf('\n\n');
      while (sep >= 0) {
        const raw = buffer.slice(0, sep);
        buffer = buffer.slice(sep + 2);
        const event = parseSseBlock(raw);
        resetIdleTimer();
        if (event) {
          onEvent(event);
        }
        sep = buffer.indexOf('\n\n');
      }
    }
    // 流结束后的残留块
    const rest = buffer.trim();
    if (rest) {
      const event = parseSseBlock(rest);
      if (event) {
        onEvent(event);
      }
    }
  } finally {
    if (idleTimer) {
      clearTimeout(idleTimer);
    }
    reader.releaseLock();
  }
}

/** 解析单个 SSE 块（多行 data 合并，注释行忽略） */
function parseSseBlock(raw: string): SseEvent | null {
  let eventType = '';
  const dataLines: string[] = [];
  for (const line of raw.split(/\r?\n/)) {
    if (line.startsWith(':')) {
      continue; // SSE 注释
    }
    if (line.startsWith('event:')) {
      eventType = line.slice(6).trim();
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart());
    }
  }
  if (eventType === '' && dataLines.length === 0) {
    return null;
  }
  const payload = dataLines.join('\n');
  switch (eventType) {
    case 'stage':
      return { type: 'stage', data: JSON.parse(payload) };
    case 'finding':
      return { type: 'finding', data: JSON.parse(payload) };
    case 'done':
      return { type: 'done', data: JSON.parse(payload) };
    case 'error':
      return { type: 'error', data: JSON.parse(payload) };
    case 'ping':
      return { type: 'ping' };
    default:
      return { type: 'unknown', raw: payload };
  }
}
