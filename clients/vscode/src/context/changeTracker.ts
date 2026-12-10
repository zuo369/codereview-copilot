import * as vscode from 'vscode';

/**
 * 文档变更行追踪器（A1-7 保存自检用）。
 * 累积记录各文档自上次保存以来的变更行范围，保存评审完成后清空。
 */
export class ChangeTracker implements vscode.Disposable {
  /** uri.fsPath -> 变更行集合 */
  private readonly changedLines = new Map<string, Set<number>>();
  private readonly disposable: vscode.Disposable;

  constructor() {
    this.disposable = vscode.workspace.onDidChangeTextDocument((e) => {
      if (e.document.uri.scheme !== 'file') {
        return;
      }
      const key = e.document.uri.fsPath;
      let lines = this.changedLines.get(key);
      if (!lines) {
        lines = new Set<number>();
        this.changedLines.set(key, lines);
      }
      for (const change of e.contentChanges) {
        for (let line = change.range.start.line; line <= change.range.end.line; line++) {
          lines.add(line);
        }
        // 新增行：范围按替换后的文本行数计算
        const inserted = change.text.split('\n').length - 1;
        for (let i = 0; i < inserted; i++) {
          lines.add(change.range.start.line + i);
        }
      }
    });
  }

  /** 取某文档的变更行范围（合并后返回 [startLine, endLine]，1 起；无变更为 null） */
  getChangedRange(document: vscode.TextDocument): { startLine: number; endLine: number } | null {
    const lines = this.changedLines.get(document.uri.fsPath);
    if (!lines || lines.size === 0) {
      return null;
    }
    const sorted = [...lines].sort((a, b) => a - b);
    return { startLine: sorted[0] + 1, endLine: sorted[sorted.length - 1] + 1 };
  }

  hasChanges(document: vscode.TextDocument): boolean {
    const lines = this.changedLines.get(document.uri.fsPath);
    return (lines?.size ?? 0) > 0;
  }

  /** 评审完成后清空该文档的变更记录 */
  clear(document: vscode.TextDocument): void {
    this.changedLines.delete(document.uri.fsPath);
  }

  /** 文档关闭时清理 */
  remove(document: vscode.TextDocument): void {
    this.changedLines.delete(document.uri.fsPath);
  }

  dispose(): void {
    this.disposable.dispose();
    this.changedLines.clear();
  }
}
