import type { AxiosAdapter, AxiosResponse, InternalAxiosRequestConfig } from 'axios';
import type {
  ApiResponse,
  Finding,
  ReviewRule,
  ReviewTask,
  ScanTask,
  Severity,
  UsageDaily,
  UsageSummary,
} from '@/types/contracts';

/**
 * Mock 数据层（联调前自测）。
 * VITE_USE_MOCK=true 时所有 API 请求由本地 adapter 拦截返回，
 * 数据保存在内存中：登录、历史、扫描、规则 CRUD、用量统计均可正常交互。
 */

function ok<T>(data: T): ApiResponse<T> {
  return { code: 0, message: 'ok', data };
}

function fail(code: number, message: string): ApiResponse<never> {
  return { code, message };
}

function respond<T>(config: InternalAxiosRequestConfig, body: ApiResponse<T>): AxiosResponse {
  const status = body.code === 0 ? 200 : 400;
  return {
    data: body,
    status,
    statusText: status === 200 ? 'OK' : 'Bad Request',
    headers: {},
    config,
  };
}

// ------------------------------ 内存数据 ------------------------------

let seq = 1;
const nextId = (): number => seq++;

const MOCK_TOKEN = 'mock-jwt-token';

const demoFindings: Finding[] = [
  {
    filePath: 'src/service/user.ts',
    startLine: 3,
    endLine: 3,
    severity: 'MAJOR',
    category: 'BUG',
    title: 'find 可能返回 undefined 导致空指针',
    message: 'users.find 未命中时返回 undefined，第 3 行直接访问 user.name 会抛出 TypeError。',
    suggestion: '增加判空：if (!user) { throw new Error(...); } 后再返回 user.name。',
    agentSource: 'review-agent',
  },
  {
    filePath: 'src/service/user.ts',
    startLine: 12,
    endLine: 12,
    severity: 'MINOR',
    category: 'MAINTAINABILITY',
    title: '魔法数字未提取为常量',
    message: '函数中直接使用数字 42，可读性差。',
    suggestion: '提取为具名常量，例如 const MAX_RETRY_COUNT = 42。',
    agentSource: 'review-agent',
  },
  {
    filePath: 'src/controller/order.ts',
    startLine: 45,
    endLine: 51,
    severity: 'BLOCKER',
    category: 'SECURITY',
    title: 'SQL 拼接存在注入风险',
    message: '订单查询直接拼接用户输入构造 SQL。',
    suggestion: '改用参数化查询或 ORM 条件构造。',
    agentSource: 'rag-agent',
  },
  {
    filePath: 'src/controller/order.ts',
    startLine: 88,
    endLine: 88,
    severity: 'INFO',
    category: 'STYLE',
    title: '变量命名可更语义化',
    message: '变量名 tmp 未表达业务含义。',
    suggestion: '改为 pendingRecords 等语义化命名。',
    agentSource: 'review-agent',
  },
];

const reviewHistory: ReviewTask[] = [
  {
    id: nextId(), status: 'DONE', trigger: 'selection',
    repositoryId: 1, branch: 'main', commit: 'abc123f',
    filePath: 'src/service/user.ts', languageId: 'typescript',
    modelId: 'ernie-4.0',
    findings: demoFindings.slice(0, 2),
    summary: '共发现 2 个问题（0 阻断 / 1 严重 / 1 次要 / 0 提示）',
    usage: { promptTokens: 3200, completionTokens: 850, cost: 0.12, durationMs: 18500 },
    createdAt: '2026-12-09T14:30:00+08:00', finishedAt: '2026-12-09T14:30:19+08:00',
  },
  {
    id: nextId(), status: 'DONE', trigger: 'save',
    repositoryId: 1, branch: 'main', commit: 'abc123f',
    filePath: 'src/controller/order.ts', languageId: 'typescript',
    modelId: 'ernie-4.0',
    findings: demoFindings.slice(2),
    summary: '共发现 2 个问题（1 阻断 / 0 严重 / 0 次要 / 1 提示）',
    usage: { promptTokens: 1800, completionTokens: 420, cost: 0.07, durationMs: 9600 },
    createdAt: '2026-12-09T16:05:00+08:00', finishedAt: '2026-12-09T16:05:10+08:00',
  },
  {
    id: nextId(), status: 'DONE', trigger: 'file',
    repositoryId: 1, branch: 'dev', commit: '88fe901',
    filePath: 'src/utils/format.ts', languageId: 'typescript',
    modelId: 'ernie-4.0',
    findings: [],
    summary: '未发现问题。',
    usage: { promptTokens: 2600, completionTokens: 300, cost: 0.09, durationMs: 12100 },
    createdAt: '2026-12-10T09:12:00+08:00', finishedAt: '2026-12-10T09:12:12+08:00',
  },
  {
    id: nextId(), status: 'FAILED', trigger: 'selection',
    repositoryId: 1, branch: 'main', commit: 'abc123f',
    filePath: 'src/service/pay.ts', languageId: 'typescript',
    modelId: 'ernie-4.0',
    createdAt: '2026-12-10T10:40:00+08:00', finishedAt: '2026-12-10T10:41:00+08:00',
  },
];

const scans: ScanTask[] = [
  {
    id: nextId(), repositoryId: 1, branch: 'main', mode: 'incremental',
    status: 'DONE', progress: 100,
    summary: '扫描完成：共发现 12 个问题（1 阻断 / 3 严重 / 5 次要 / 3 提示）',
    findings: demoFindings,
    fileStats: [
      { filePath: 'src/service/user.ts', count: 2 },
      { filePath: 'src/controller/order.ts', count: 2 },
    ],
    categoryStats: [
      { category: 'BUG', count: 1 },
      { category: 'SECURITY', count: 1 },
      { category: 'MAINTAINABILITY', count: 1 },
      { category: 'STYLE', count: 1 },
    ],
    severityStats: [
      { severity: 'BLOCKER', count: 1 },
      { severity: 'MAJOR', count: 1 },
      { severity: 'MINOR', count: 1 },
      { severity: 'INFO', count: 1 },
    ],
    createdAt: '2026-12-08T15:00:00+08:00', finishedAt: '2026-12-08T15:03:00+08:00',
  },
  {
    id: nextId(), repositoryId: 1, branch: 'main', mode: 'full',
    status: 'ANALYZING', progress: 62,
    createdAt: '2026-12-10T11:00:00+08:00',
  },
];

let rules: ReviewRule[] = [
  { id: nextId(), name: '禁止使用 console.log', description: '生产代码中避免直接输出日志', severity: 'MINOR', enabled: true, promptFragment: '检查是否存在 console.log 调试输出' },
  { id: nextId(), name: '函数圈复杂度 ≤ 10', description: '控制函数复杂度，提升可读性', severity: 'MAJOR', enabled: true },
  { id: nextId(), name: '敏感信息硬编码检查', description: '检测密码、密钥等硬编码', severity: 'BLOCKER', enabled: true },
  { id: nextId(), name: '空指针风险检查', description: '未判空的成员访问', severity: 'MAJOR', enabled: false },
];

function buildDailyUsage(): UsageDaily[] {
  const days: UsageDaily[] = [];
  for (let i = 6; i >= 0; i--) {
    const d = new Date('2026-12-10T00:00:00+08:00');
    d.setDate(d.getDate() - i);
    const date = d.toISOString().slice(0, 10);
    days.push({ date, requests: 20 + Math.round(Math.random() * 30), tokens: 8000 + Math.round(Math.random() * 60000), cost: Math.round((0.5 + Math.random() * 4) * 100) / 100 });
  }
  return days;
}

const usageDaily = buildDailyUsage();

// ------------------------------ adapter ------------------------------

function requireAuth(config: InternalAxiosRequestConfig): boolean {
  return config.headers?.Authorization === `Bearer ${MOCK_TOKEN}`;
}

const mockAdapter: AxiosAdapter = async (config) => {
  const { method = 'get', url = '' } = config;
  const path = url.split('?')[0];
  const query = new URLSearchParams(url.includes('?') ? url.split('?')[1] : '');
  // 模拟网络延迟
  await new Promise((r) => setTimeout(r, 120));

  // ---- 认证 ----
  if (method.toLowerCase() === 'post' && path === '/api/v1/auth/login') {
    const body = JSON.parse(config.data as string) as { username: string; password: string };
    if (!body.username || !body.password) {
      return respond(config, fail(2001, '用户名或密码不能为空'));
    }
    // 与后端真实响应体对齐（accessToken/tokenType/expiresInSeconds/user，B 端契约）
    return respond(config, ok({
      accessToken: MOCK_TOKEN,
      tokenType: 'Bearer',
      expiresInSeconds: 43200,
      user: { id: 1, username: body.username, email: 'mock@example.com' },
    }));
  }

  // ---- 规则 CRUD（A2-5）----
  if (path.startsWith('/api/v1/rules')) {
    if (!requireAuth(config)) {
      return respond(config, fail(1001, '未登录或令牌失效'));
    }
    if (method.toLowerCase() === 'get') {
      return respond(config, ok({ list: rules, total: rules.length, page: 1, pageSize: 100 }));
    }
    if (method.toLowerCase() === 'post') {
      const body = JSON.parse(config.data as string) as Partial<ReviewRule>;
      const rule: ReviewRule = {
        id: nextId(),
        name: body.name ?? '未命名规则',
        description: body.description,
        severity: (body.severity ?? 'INFO') as Severity,
        enabled: body.enabled ?? true,
        promptFragment: body.promptFragment,
      };
      rules = [rule, ...rules];
      return respond(config, ok(rule));
    }
    const idMatch = path.match(/\/api\/v1\/rules\/(\d+)/);
    const id = Number(idMatch?.[1]);
    if (method.toLowerCase() === 'put') {
      const body = JSON.parse(config.data as string) as Partial<ReviewRule>;
      rules = rules.map((r) => (r.id === id ? { ...r, ...body, id } : r));
      return respond(config, ok(rules.find((r) => r.id === id)));
    }
    if (method.toLowerCase() === 'delete') {
      rules = rules.filter((r) => r.id !== id);
      return respond(config, ok(null));
    }
  }

  // ---- 评审历史（A2-3）----
  if (path === '/api/v1/reviews') {
    if (!requireAuth(config)) {
      return respond(config, fail(1001, '未登录或令牌失效'));
    }
    let list = reviewHistory;
    const status = query.get('status');
    const trigger = query.get('trigger');
    if (status) {
      list = list.filter((t) => t.status === status);
    }
    if (trigger) {
      list = list.filter((t) => t.trigger === trigger);
    }
    const page = Number(query.get('page') ?? 1);
    const pageSize = Number(query.get('pageSize') ?? 20);
    const start = (page - 1) * pageSize;
    return respond(config, ok({
      list: list.slice(start, start + pageSize),
      total: list.length,
      page,
      pageSize,
    }));
  }
  const reviewIdMatch = path.match(/\/api\/v1\/reviews\/(\d+)$/);
  if (reviewIdMatch) {
    if (!requireAuth(config)) {
      return respond(config, fail(1001, '未登录或令牌失效'));
    }
    const task = reviewHistory.find((t) => t.id === Number(reviewIdMatch[1]));
    return task ? respond(config, ok(task)) : respond(config, fail(3002, '评审任务不存在'));
  }

  // ---- 扫描（A2-4）----
  if (path === '/api/v1/scans' && method.toLowerCase() === 'post') {
    if (!requireAuth(config)) {
      return respond(config, fail(1001, '未登录或令牌失效'));
    }
    const body = JSON.parse(config.data as string) as { repository?: { id?: number }; mode?: string };
    const scan: ScanTask = {
      id: nextId(),
      repositoryId: body.repository?.id ?? 1,
      branch: 'main',
      mode: body.mode === 'full' ? 'full' : 'incremental',
      status: 'QUEUED',
      progress: 0,
      createdAt: new Date().toISOString(),
    };
    scans.unshift(scan);
    return respond(config, ok({ scanId: scan.id }));
  }
  if (path === '/api/v1/scans' && method.toLowerCase() === 'get') {
    if (!requireAuth(config)) {
      return respond(config, fail(1001, '未登录或令牌失效'));
    }
    return respond(config, ok({ list: scans, total: scans.length, page: 1, pageSize: 100 }));
  }
  const scanIdMatch = path.match(/\/api\/v1\/scans\/(\d+)$/);
  if (scanIdMatch) {
    if (!requireAuth(config)) {
      return respond(config, fail(1001, '未登录或令牌失效'));
    }
    const scan = scans.find((s) => s.id === Number(scanIdMatch[1]));
    // 让排队/分析中的扫描任务看起来在推进
    if (scan && (scan.status === 'QUEUED' || scan.status === 'CONTEXT_BUILD' || scan.status === 'ANALYZING')) {
      scan.progress = Math.min(95, (scan.progress ?? 0) + 7);
      if (scan.progress > 20) scan.status = 'ANALYZING';
      if (scan.progress > 80) scan.status = 'REPORTING';
    }
    return scan ? respond(config, ok(scan)) : respond(config, fail(3002, '扫描任务不存在'));
  }

  // ---- 用量统计（A2-6）----
  if (path === '/api/v1/usage/summary') {
    if (!requireAuth(config)) {
      return respond(config, fail(1001, '未登录或令牌失效'));
    }
    const summary: UsageSummary = {
      totalRequests: usageDaily.reduce((s, d) => s + d.requests, 0),
      totalTokens: usageDaily.reduce((s, d) => s + d.tokens, 0),
      totalCost: Math.round(usageDaily.reduce((s, d) => s + d.cost, 0) * 100) / 100,
      daily: usageDaily,
      byModel: [
        { date: 'total', modelId: 'ernie-4.0', requests: 158, tokens: 246000, cost: 12.4 },
        { date: 'total', modelId: 'ernie-speed', requests: 96, tokens: 98000, cost: 2.1 },
      ],
    };
    return respond(config, ok(summary));
  }

  return respond(config, fail(5001, `mock 未实现接口：${method.toUpperCase()} ${path}`));
};

export default mockAdapter;
