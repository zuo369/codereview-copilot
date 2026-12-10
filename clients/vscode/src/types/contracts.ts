/**
 * 跨端契约类型定义。
 * 与 shared/contracts/review.schema.json 及 sse-events.md 一一对应，
 * 契约变更时需同步修改本文件并通知模块 C。
 */

/** 严重级别：BLOCKER=阻断 / MAJOR=严重 / MINOR=次要 / INFO=提示 */
export type Severity = 'BLOCKER' | 'MAJOR' | 'MINOR' | 'INFO';

/** 问题类别 */
export type Category = 'BUG' | 'SECURITY' | 'PERFORMANCE' | 'MAINTAINABILITY' | 'STYLE';

/** 触发方式：选区 / 整文件 / 保存自检 / 项目扫描 */
export type ReviewTrigger = 'selection' | 'file' | 'save' | 'scan';

/** 仓库引用 */
export interface RepositoryRef {
  /** 仓库 ID（后端分配，未登记时为 0） */
  id: number;
  branch: string;
  /** 当前 commit 短哈希 */
  commit: string;
}

/** 选区（1 起行号） */
export interface Selection {
  startLine: number;
  endLine: number;
}

/** 文件上下文 */
export interface FileContext {
  /** 仓库相对路径，使用 / 分隔 */
  path: string;
  /** IDE 语言标识，如 typescript / java / python */
  languageId: string;
  /** 文件全文（选区评审时为所属文件内容） */
  content: string;
  selection?: Selection;
  /** 可选：保存触发时仅上传的变更片段（unified diff 格式） */
  diff?: string;
}

/** 评审选项 */
export interface ReviewOptions {
  /** 低于该级别的问题不回传，默认 INFO */
  severityThreshold?: Severity;
  /** 启用的自定义规则 ID 列表；空表示使用默认规则集 */
  ruleIds?: number[];
}

/** 创建评审请求体 */
export interface ReviewCreateRequest {
  trigger: ReviewTrigger;
  repository: RepositoryRef;
  files: FileContext[];
  options?: ReviewOptions;
}

/** 单条评审意见 */
export interface Finding {
  filePath: string;
  startLine: number;
  endLine: number;
  severity: Severity;
  category: Category;
  title: string;
  message: string;
  suggestion: string;
  agentSource: string;
}

/** 用量统计 */
export interface Usage {
  promptTokens: number;
  completionTokens: number;
  /** 估算费用（元） */
  cost: number;
  durationMs?: number;
}

/** 评审结果（done 事件 / 轮询返回） */
export interface ReviewResult {
  reviewId: number;
  findings: Finding[];
  summary: string;
  usage?: Usage;
}

/** 统一响应体 */
export interface ApiResponse<T = unknown> {
  /** 0 表示成功；错误码分段：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统 */
  code: number;
  message: string;
  data?: T;
}

/** POST /api/v1/reviews 响应 */
export interface ReviewCreateResponse {
  reviewId: number;
  streamUrl: string;
}

/** 评审任务状态（轮询降级用） */
export interface ReviewTask {
  id: number;
  status: string;
  trigger: ReviewTrigger;
  findings?: Finding[];
  summary?: string;
  usage?: Usage;
  createdAt?: string;
  finishedAt?: string;
}

/** 分页响应 */
export interface PageResult<T> {
  list: T[];
  total: number;
  page: number;
  pageSize: number;
}

/** 扫描任务 */
export interface ScanTask {
  id: number;
  repositoryId: number;
  branch?: string;
  status: string;
  progress?: number;
  summary?: string;
  createdAt?: string;
  finishedAt?: string;
}

/** 自定义评审规则 */
export interface ReviewRule {
  id: number;
  name: string;
  description?: string;
  severity: Severity;
  enabled: boolean;
  promptFragment?: string;
}

/** 用量按日聚合 */
export interface UsageDaily {
  date: string;
  modelId?: string;
  requests: number;
  tokens: number;
  cost: number;
}

// ---------- SSE 事件（shared/contracts/sse-events.md） ----------

/** 阶段枚举：QUEUED → CONTEXT_BUILD → RAG_RETRIEVE → AGENT_REASONING → REVIEW_GENERATE → DONE / ERROR */
export type StageName =
  | 'QUEUED'
  | 'CONTEXT_BUILD'
  | 'RAG_RETRIEVE'
  | 'AGENT_REASONING'
  | 'REVIEW_GENERATE'
  | 'DONE'
  | 'ERROR';

/** event: stage */
export interface StageEvent {
  stage: StageName;
  progress: number;
  detail: string;
}

/** event: finding */
export type FindingEvent = Finding;

/** event: done */
export interface DoneEvent {
  reviewId: number;
  summary: string;
  usage?: Usage;
}

/** event: error */
export interface ErrorEvent {
  code: number;
  message: string;
}

export type SseEvent =
  | { type: 'stage'; data: StageEvent }
  | { type: 'finding'; data: FindingEvent }
  | { type: 'done'; data: DoneEvent }
  | { type: 'error'; data: ErrorEvent }
  | { type: 'ping' }
  | { type: 'unknown'; raw: string };

/** 严重级别顺序（用于阈值比较），索引越大级别越高 */
export const SEVERITY_RANK: Record<Severity, number> = {
  INFO: 0,
  MINOR: 1,
  MAJOR: 2,
  BLOCKER: 3,
};

/** 判断严重级别是否不低于阈值 */
export function meetsThreshold(severity: Severity, threshold: Severity): boolean {
  return SEVERITY_RANK[severity] >= SEVERITY_RANK[threshold];
}
