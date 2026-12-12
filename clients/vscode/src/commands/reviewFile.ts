import * as vscode from 'vscode';
import { ReviewRunner } from '../reviewRunner';
import { TokenStore } from '../config/tokenStore';
import { buildReviewRequest, collectSelectionContext } from '../context/contextCollector';
import { activeEditor, buildApiClient, requireToken } from './common';

/**
 * 评审当前文件（A1-4）：命令面板 / 编辑器标题栏 / Ctrl+Alt+F。
 * 整文件评审，结果映射为 Diagnostics。
 */
export function registerReviewFile(
  tokenStore: TokenStore,
  runner: ReviewRunner,
): vscode.Disposable {
  return vscode.commands.registerCommand('codeReviewCopilot.reviewFile', async () => {
    const editor = activeEditor();
    if (!editor) {
      return;
    }
    const token = await requireToken(tokenStore);
    if (!token) {
      return;
    }
    const client = buildApiClient(token);

    await vscode.window.withProgress(
      { location: vscode.ProgressLocation.Notification, title: 'CodeReview Copilot 正在评审当前文件…', cancellable: false },
      async () => {
        await runner.run(client, 'file', async () => {
          const file = await collectSelectionContext(editor.document);
          return buildReviewRequest('file', editor.document, file);
        });
      },
    );
  });
}
