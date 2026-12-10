import * as vscode from 'vscode';
import type { Finding, ReviewCreateRequest, ReviewTrigger, Usage } from './types/contracts';
import { ReviewApiClient } from './api/types';
import { ApiError } from './api/types';
import { ReviewDiagnostics } from './providers/diagnosticProvider';
import { ResultsPanel } from './views/resultsPanel';
import { StatusBar } from './statusBar';

export interface ReviewRunnerOptions {
  /** 静默模式（保存自检）：不弹错误框、不打断输入，结果仅进入面板与 Diagnostics */
  silent?: boolean;
}

/**
 * 评审执行器：创建评审 → SSE 流式订阅 → 面板 / Diagnostics / 状态栏联动（A1-4/A1-5/A1-6 共用）。
 * 命令触发与保存自检共用此入口。
 */
export class ReviewRunner {
  constructor(
    private readonly diagnostics: ReviewDiagnostics,
    private readonly panel: ResultsPanel,
    private readonly statusBar: StatusBar,
  ) {}

  /** 执行一次评审（buildFileContext 负责采集上下文，便于选区/整文件/保存复用） */
  async run(
    client: ReviewApiClient,
    trigger: ReviewTrigger,
    buildRequest: () => Promise<ReviewCreateRequest>,
    options: ReviewRunnerOptions = {},
  ): Promise<{ findings: Finding[]; summary: string; usage?: Usage } | undefined> {
    const findings: Finding[] = [];
    let summary = '';
    let usage: Usage | undefined;

    this.panel.reset();
    this.statusBar.showReviewing();

    try {
      const request = await buildRequest();
      const created = await client.createReview(request);
      await client.streamReview(created.reviewId, {
        onStage: (_stage, progress, detail) => {
          this.panel.progress(progress, detail);
          this.statusBar.showReviewing(detail);
        },
        onFinding: (finding) => {
          findings.push(finding);
          this.panel.appendFinding(finding);
          // 流式落 Diagnostics：随到随显
          this.diagnostics.apply(findings);
        },
        onDone: (_reviewId, doneSummary, doneUsage) => {
          summary = doneSummary;
          usage = doneUsage;
        },
        onError: (code, message) => {
          throw new ApiError(code, message);
        },
      });

      this.diagnostics.apply(findings);
      this.panel.summary(summary || `共发现 ${findings.length} 个问题`, usage);
      this.statusBar.showDone(findings.length);
      if (findings.length === 0 && !options.silent) {
        vscode.window.showInformationMessage('评审完成：未发现问题。');
      }
      return { findings, summary, usage };
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      this.panel.error(message);
      this.statusBar.showError();
      if (options.silent) {
        console.warn('[CodeReview Copilot] 保存自检失败：', message);
      } else if (err instanceof ApiError && err.code >= 4000 && err.code < 5000) {
        vscode.window.showErrorMessage(`智能评审暂不可用：${message}`);
      } else if (err instanceof ApiError && err.code >= 1000 && err.code < 2000) {
        vscode.window.showErrorMessage(`登录已失效，请重新登录：${message}`);
      } else {
        vscode.window.showErrorMessage(`评审失败：${message}`);
      }
      return undefined;
    }
  }
}

