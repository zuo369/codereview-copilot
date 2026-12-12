/**
 * 跨端契约类型定义（Web 端）。
 * 与 shared/contracts/review.schema.json 及 sse-events.md 一一对应，
 * 契约变更时需同步修改本文件并通知模块 C。
 */

/** 严重级别：BLOCKER=阻断 / MAJOR=严重 / MINOR=次要 / INFO=提示 */
export type Severity = 'BLOCKER' | 'MAJOR' | 'MINOR' | 'INFO';

/** 问题类别 */
export type Category = 'BUG' | 'SECURITY' | 'PERFORMANCE' | 'MAINTAINABILITY' | 'STYLE';

/** 触发方式：选区 / 整文件 / 保存自检 / 项目扫描 */
export type ReviewTrigger = 'selection' | 'file' | 'save' | 'scan';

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
  cost: number;
  durationMs?: number;
}

/** 统一响应体 */
export interface ApiResponse<T = unknown> {
  code: number;
  message: string;
  data?: T;
}

/** 分页响应 */
export interface PageResult<T> {
  list: T[];
  total: number;
  page: number;
  pageSize: number;
}

/** 评审任务（历史列表项 / 详情） */
export interface ReviewTask {
  id: number;
  status: string;
  trigger: ReviewTrigger;
  repositoryId?: number;
  branch?: string;
  commit?: string;
  filePath?: string;
  languageId?: string;
  modelId?: string;
  findings?: Finding[];
  summary?: string;
  usage?: Usage;
  /** 列表接口（B 端 ReviewListItem）的扁平字段：费用与发现数 */
  cost?: number;
  findingsCount?: number;
  createdAt?: string;
  finishedAt?: string;
}

/** 扫描任务 */
export interface ScanTask {
  /** 列表/详情路由参数：后端为 32 位十六进制字符串（兼容旧数值 mock） */
  id: number | string;
  repositoryId?: number;
  branch?: string;
  mode?: 'incremental' | 'full';
  status: string;
  /** 0-100 进度 */
  progress?: number;
  summary?: string;
  findings?: Finding[];
  /** 按文件聚合 */
  fileStats?: Array<{ filePath: string; count: number }>;
  /** 按类别聚合 */
  categoryStats?: Array<{ category: Category; count: number }>;
  /** 按严重级别聚合 */
  severityStats?: Array<{ severity: Severity; count: number }>;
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

/** 用量汇总（GET /api/v1/usage/summary） */
export interface UsageSummary {
  totalRequests: number;
  totalTokens: number;
  totalCost: number;
  daily: UsageDaily[];
  byModel: UsageDaily[];
}

// ---------- SSE 事件 ----------

export type StageName =
  | 'QUEUED'
  | 'CONTEXT_BUILD'
  | 'RAG_RETRIEVE'
  | 'AGENT_REASONING'
  | 'REVIEW_GENERATE'
  | 'ANALYZING'
  | 'REPORTING'
  | 'DONE'
  | 'ERROR';

export interface StageEvent {
  stage: StageName;
  progress: number;
  detail: string;
}

export interface DoneEvent {
  reviewId: number;
  summary: string;
  usage?: Usage;
}

export interface ErrorEvent {
  code: number;
  message: string;
}

export const SEVERITY_RANK: Record<Severity, number> = {
  INFO: 0,
  MINOR: 1,
  MAJOR: 2,
  BLOCKER: 3,
};

export const SEVERITY_LABEL: Record<Severity, string> = {
  BLOCKER: '阻断',
  MAJOR: '严重',
  MINOR: '次要',
  INFO: '提示',
};

export const SEVERITY_TAG_TYPE: Record<Severity, 'danger' | 'warning' | 'primary' | 'info'> = {
  BLOCKER: 'danger',
  MAJOR: 'warning',
  MINOR: 'primary',
  INFO: 'info',
};

export const CATEGORY_LABEL: Record<Category, string> = {
  BUG: '缺陷',
  SECURITY: '安全',
  PERFORMANCE: '性能',
  MAINTAINABILITY: '可维护性',
  STYLE: '风格',
};

export const TRIGGER_LABEL: Record<ReviewTrigger, string> = {
  selection: '选区评审',
  file: '文件评审',
  save: '保存自检',
  scan: '项目扫描',
};

export const SCAN_STATUS_LABEL: Record<string, string> = {
  QUEUED: '排队中',
  CONTEXT_BUILD: '构建上下文',
  ANALYZING: '分析中',
  REPORTING: '生成报告',
  DONE: '已完成',
  FAILED: '失败',
};
