import * as vscode from 'vscode';
import type { Finding, Usage } from '../types/contracts';
import { buildResultsWebviewHtml } from './webviewContent';

/**
 * 侧边栏评审结果面板（A1-6）。
 * 流式回显：stage 进度 → finding 逐条追加 → done 汇总；点击条目跳转文件行。
 */
export class ResultsPanel implements vscode.WebviewViewProvider {
  public static readonly viewType = 'codeReviewCopilot.resultsView';

  private view?: vscode.WebviewView;

  resolveWebviewView(webviewView: vscode.WebviewView): void {
    this.view = webviewView;
    webviewView.webview.options = { enableScripts: true };
    webviewView.webview.html = buildResultsWebviewHtml(
      webviewView.webview,
      nonce(),
    );
    webviewView.webview.onDidReceiveMessage(async (msg) => {
      if (msg.command === 'open') {
        await this.openFinding(msg.filePath as string, msg.startLine as number, msg.endLine as number);
      }
    });
  }

  private post(message: unknown): void {
    void this.view?.webview.postMessage(message);
  }

  /** 新一轮评审开始：重置列表 */
  reset(): void {
    this.post({ command: 'reset' });
  }

  progress(progress: number, detail: string): void {
    this.post({ command: 'progress', progress, detail });
  }

  appendFinding(finding: Finding): void {
    this.post({ command: 'finding', finding });
  }

  summary(summary: string, usage?: Usage): void {
    this.post({ command: 'summary', summary, usage });
  }

  error(message: string): void {
    this.post({ command: 'error', message });
  }

  /** 点击 finding → 打开对应文件并跳转到起始行 */
  private async openFinding(filePath: string, startLine: number, endLine: number): Promise<void> {
    const candidates = (vscode.workspace.workspaceFolders ?? [])
      .map((folder) => vscode.Uri.joinPath(folder.uri, ...filePath.split('/')));
    let target: vscode.Uri | undefined;
    for (const candidate of candidates) {
      try {
        await vscode.workspace.fs.stat(candidate);
        target = candidate;
        break;
      } catch {
        // 该工作区下不存在，继续尝试下一个
      }
    }
    if (!target) {
      vscode.window.showWarningMessage(`未在工作区中找到文件：${filePath}`);
      return;
    }
    const document = await vscode.workspace.openTextDocument(target);
    const line = Math.min(Math.max(1, startLine), document.lineCount);
    const range = new vscode.Range(line - 1, 0, Math.max(line - 1, endLine - 1), 0);
    const editor = await vscode.window.showTextDocument(document, { preview: true });
    editor.revealRange(range, vscode.TextEditorRevealType.InCenter);
    editor.selection = new vscode.Selection(line - 1, 0, line - 1, 0);
  }
}

function nonce(): string {
  let text = '';
  const possible = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789';
  for (let i = 0; i < 32; i++) {
    text += possible.charAt(Math.floor(Math.random() * possible.length));
  }
  return text;
}
