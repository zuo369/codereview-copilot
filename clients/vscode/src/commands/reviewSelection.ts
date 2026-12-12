import * as vscode from 'vscode';
import { ReviewRunner } from '../reviewRunner';
import { TokenStore } from '../config/tokenStore';
import { buildReviewRequest, collectSelectionContext } from '../context/contextCollector';
import { activeEditor, buildApiClient, requireToken } from './common';

/**
 * 评审选区（A1-4）：右键菜单 / 命令面板 / Ctrl+Alt+R。
 * 采集选区上下文 → 创建评审 → SSE 流式回显（withProgress 进度）。
 */
export function registerReviewSelection(
  tokenStore: TokenStore,
  runner: ReviewRunner,
): vscode.Disposable {
  return vscode.commands.registerCommand('codeReviewCopilot.reviewSelection', async () => {
    const editor = activeEditor();
    if (!editor) {
      return;
    }
    if (editor.selection.isEmpty) {
      vscode.window.showInformationMessage('请先选中要评审的代码片段。');
      return;
    }
    const token = await requireToken(tokenStore);
    if (!token) {
      return;
    }
    const client = buildApiClient(token);

    await vscode.window.withProgress(
      { location: vscode.ProgressLocation.Notification, title: 'CodeReview Copilot 正在评审选区…', cancellable: false },
      async () => {
        await runner.run(client, 'selection', async () => {
          const file = await collectSelectionContext(editor.document, editor.selection);
          return buildReviewRequest('selection', editor.document, file);
        });
      },
    );
  });
}
