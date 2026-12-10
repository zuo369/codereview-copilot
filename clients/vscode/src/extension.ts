import * as vscode from 'vscode';
import { TokenStore } from './config/tokenStore';
import { ReviewDiagnostics } from './providers/diagnosticProvider';
import { ResultsPanel } from './views/resultsPanel';
import { StatusBar } from './statusBar';
import { ReviewRunner } from './reviewRunner';
import { ChangeTracker } from './context/changeTracker';
import { SaveWatcher } from './saveWatcher';
import { registerReviewSelection } from './commands/reviewSelection';
import { registerReviewFile } from './commands/reviewFile';
import { registerScanProject } from './commands/scanProject';
import { registerLogin, registerLogout } from './commands/login';

/**
 * 插件激活入口（A1-1）。
 * 组装：令牌存储、上下文采集、API 客户端、结果渲染（Diagnostics + Webview）、
 * 保存自检、状态栏，并注册全部命令。
 */
export function activate(context: vscode.ExtensionContext): void {
  const tokenStore = new TokenStore(context.secrets);
  const diagnostics = new ReviewDiagnostics();
  const panel = new ResultsPanel();
  const statusBar = new StatusBar();
  const runner = new ReviewRunner(diagnostics, panel, statusBar);
  const changeTracker = new ChangeTracker();
  const saveWatcher = new SaveWatcher(changeTracker, tokenStore, runner);

  statusBar.showIdle();

  context.subscriptions.push(
    // 侧边栏评审结果面板
    vscode.window.registerWebviewViewProvider(ResultsPanel.viewType, panel, {
      webviewOptions: { retainContextWhenHidden: true },
    }),
    // 评审命令（A1-4）
    registerReviewSelection(tokenStore, runner),
    registerReviewFile(tokenStore, runner),
    registerScanProject(tokenStore),
    // 登录与令牌管理（A1-2）
    registerLogin(tokenStore),
    registerLogout(tokenStore),
    // 面板显示与诊断清理
    vscode.commands.registerCommand('codeReviewCopilot.showResults', async () => {
      await vscode.commands.executeCommand('workbench.view.extension.codeReviewCopilot');
    }),
    vscode.commands.registerCommand('codeReviewCopilot.clearDiagnostics', () => {
      diagnostics.clear();
      statusBar.showIdle();
    }),
    // 文档关闭时清理变更追踪（A1-7）
    vscode.workspace.onDidCloseTextDocument((document) => {
      changeTracker.remove(document);
    }),
    diagnostics,
    statusBar,
    changeTracker,
    saveWatcher,
  );

  console.log('[CodeReview Copilot] 插件已激活。');
}

export function deactivate(): void {
  console.log('[CodeReview Copilot] 插件已停用。');
}
