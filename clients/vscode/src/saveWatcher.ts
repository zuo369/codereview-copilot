import * as vscode from 'vscode';
import { ChangeTracker } from './context/changeTracker';
import { buildReviewRequest, collectSaveContext } from './context/contextCollector';
import { Settings } from './config/settings';
import { TokenStore } from './config/tokenStore';
import { ReviewRunner } from './reviewRunner';
import { buildApiClient } from './commands/common';

/**
 * 保存自检（A1-7）：onDidSaveTextDocument 监听 + 防抖（默认 3s）。
 * 仅对变更行附近片段发起 trigger=save 的静默评审：
 * 不弹错误框、不打断输入，问题进入"问题"面板与 Diagnostics。
 */
export class SaveWatcher implements vscode.Disposable {
  /** uri.fsPath -> 防抖计时器 */
  private readonly timers = new Map<string, ReturnType<typeof setTimeout>>();
  /** 评审中的文件集合，避免同一文件并发重复评审 */
  private readonly inFlight = new Set<string>();
  private readonly disposable: vscode.Disposable;

  constructor(
    private readonly changeTracker: ChangeTracker,
    private readonly tokenStore: TokenStore,
    private readonly runner: ReviewRunner,
  ) {
    this.disposable = vscode.workspace.onDidSaveTextDocument((document) => {
      void this.onSave(document);
    });
  }

  private async onSave(document: vscode.TextDocument): Promise<void> {
    if (!Settings.saveReviewEnabled || Settings.mockMode === false && !(await this.tokenStore.hasToken())) {
      return;
    }
    if (document.uri.scheme !== 'file') {
      return;
    }
    const changedRange = this.changeTracker.getChangedRange(document);
    if (!changedRange) {
      return; // 无变更（如另存为），跳过
    }

    const key = document.uri.fsPath;
    const old = this.timers.get(key);
    if (old) {
      clearTimeout(old);
    }
    // 防抖：期间再次保存则重置计时
    this.timers.set(key, setTimeout(() => {
      void this.runQuietReview(document, changedRange);
    }, Settings.saveReviewDebounceMs));
  }

  private async runQuietReview(
    document: vscode.TextDocument,
    changedRange: { startLine: number; endLine: number },
  ): Promise<void> {
    const key = document.uri.fsPath;
    this.timers.delete(key);
    if (this.inFlight.has(key)) {
      return;
    }
    this.inFlight.add(key);
    try {
      const token = Settings.mockMode ? 'mock-token' : await this.tokenStore.getToken();
      if (!token) {
        return;
      }
      const client = buildApiClient(token);
      // 静默评审：不弹窗、不打断输入
      await this.runner.run(client, 'save', async () => {
        const file = await collectSaveContext(document, changedRange);
        return buildReviewRequest('save', document, file);
      }, { silent: true });
      // 评审结束后清除该文件的变更记录，避免重复评审相同变更
      this.changeTracker.clear(document);
    } finally {
      this.inFlight.delete(key);
    }
  }

  dispose(): void {
    this.disposable.dispose();
    for (const timer of this.timers.values()) {
      clearTimeout(timer);
    }
    this.timers.clear();
    this.inFlight.clear();
  }
}
