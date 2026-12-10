import type {
  Finding,
  ReviewCreateRequest,
  ReviewCreateResponse,
  ReviewRule,
  ReviewTask,
  ScanTask,
} from '../types/contracts';
import { ReviewApiClient, ScanCreateResponse, SseHandlers } from './types';

/** 各阶段延迟（毫秒），模拟真实流式节奏 */
const STAGE_DELAYS = [300, 500, 600, 700, 800];

const STAGES = [
  { stage: 'QUEUED', progress: 5, detail: '任务已进入队列' },
  { stage: 'CONTEXT_BUILD', progress: 15, detail: '构建仓库知识图谱' },
  { stage: 'RAG_RETRIEVE', progress: 40, detail: '检索相关代码切片' },
  { stage: 'AGENT_REASONING', progress: 65, detail: '多 Agent 推理中' },
  { stage: 'REVIEW_GENERATE', progress: 85, detail: '生成结构化评审意见' },
] as const;

let mockSeq = 100;

/**
 * Mock 评审客户端（联调前自测用，A1-5 配套）。
 * 开启 codeReviewCopilot.mockMode 后启用：不访问后端，
 * 按契约回放 stage → finding → done 事件流，用于
 * "登录 → 选区评审 → 问题面板" 全链路自测。
 */
export class MockReviewApiClient implements ReviewApiClient {
  async createReview(_req: ReviewCreateRequest): Promise<ReviewCreateResponse> {
    const id = ++mockSeq;
    return { reviewId: id, streamUrl: `/mock/reviews/${id}/stream` };
  }

  async getReview(id: number): Promise<ReviewTask> {
    return {
      id,
      status: 'DONE',
      trigger: 'selection',
      findings: buildMockFindings(),
      summary: '共发现 3 个问题（1 严重 / 1 次要 / 1 提示）【mock 数据】',
      createdAt: new Date().toISOString(),
      finishedAt: new Date().toISOString(),
    };
  }

  async streamReview(id: number, handlers: SseHandlers): Promise<void> {
    for (let i = 0; i < STAGES.length; i++) {
      await delay(STAGE_DELAYS[i]);
      handlers.onStage?.(STAGES[i].stage, STAGES[i].progress, STAGES[i].detail);
    }
    for (const finding of buildMockFindings()) {
      await delay(400);
      handlers.onFinding?.(finding);
    }
    await delay(200);
    handlers.onDone?.(id, '共发现 3 个问题（1 严重 / 1 次要 / 1 提示）【mock 数据】');
  }

  async createScan(_body: unknown): Promise<ScanCreateResponse> {
    return { scanId: ++mockSeq };
  }

  async getScan(id: number): Promise<ScanTask> {
    return {
      id,
      repositoryId: 0,
      status: 'DONE',
      progress: 100,
      summary: '扫描完成：共发现 12 个问题【mock 数据】',
      createdAt: new Date().toISOString(),
      finishedAt: new Date().toISOString(),
    };
  }

  async listRules(): Promise<ReviewRule[]> {
    return [
      { id: 1, name: '禁止使用 console.log', severity: 'MINOR', enabled: true, description: '生产代码中避免直接输出日志' },
      { id: 2, name: '函数圈复杂度 ≤ 10', severity: 'MAJOR', enabled: true, description: '控制函数复杂度' },
    ];
  }
}

function delay(ms: number): Promise<void> {
  return new Promise((r) => setTimeout(r, ms));
}

/** 基于契约示例构造 mock findings（对应 finding-example.json 结构） */
function buildMockFindings(): Finding[] {
  return [
    {
      filePath: 'src/service/user.ts',
      startLine: 3,
      endLine: 3,
      severity: 'MAJOR',
      category: 'BUG',
      title: 'find 可能返回 undefined 导致空指针',
      message: 'users.find 未命中时返回 undefined，第 3 行直接访问 user.name 会抛出 TypeError。',
      suggestion: '增加判空：if (!user) { throw new Error(`user ${id} not found`); } 后再返回 user.name，或使用可选链兜底。',
      agentSource: 'review-agent',
    },
    {
      filePath: 'src/service/user.ts',
      startLine: 12,
      endLine: 12,
      severity: 'MINOR',
      category: 'MAINTAINABILITY',
      title: '魔法数字未提取为常量',
      message: '函数中直接使用数字 42，可读性差且不利于维护。',
      suggestion: '提取为具名常量，例如 const MAX_RETRY_COUNT = 42。',
      agentSource: 'review-agent',
    },
    {
      filePath: 'src/service/user.ts',
      startLine: 20,
      endLine: 20,
      severity: 'INFO',
      category: 'STYLE',
      title: '命名可更语义化',
      message: '变量名 tmp 未表达其业务含义。',
      suggestion: '改为更语义化的命名，例如 pendingUserRecords。',
      agentSource: 'review-agent',
    },
  ];
}
