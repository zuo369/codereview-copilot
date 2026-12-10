import * as fs from 'fs';
import * as path from 'path';
import * as vscode from 'vscode';
import type { Finding, Severity } from '../types/contracts';

/** 严重级别 → VS Code DiagnosticSeverity（A1-6：BLOCKER→Error、MAJOR→Warning、MINOR→Information、INFO→Hint） */
function toDiagnosticSeverity(severity: Severity): vscode.DiagnosticSeverity {
  switch (severity) {
    case 'BLOCKER':
      return vscode.DiagnosticSeverity.Error;
    case 'MAJOR':
      return vscode.DiagnosticSeverity.Warning;
    case 'MINOR':
      return vscode.DiagnosticSeverity.Information;
    default:
      return vscode.DiagnosticSeverity.Hint;
  }
}

/**
 * 评审结果 → 编辑器 Diagnostics（A1-6）。
 * 仓库相对路径映射回工作区绝对路径后落到对应文件的问题标记。
 */
export class ReviewDiagnostics implements vscode.Disposable {
  private readonly collection: vscode.DiagnosticCollection;

  constructor() {
    this.collection = vscode.languages.createDiagnosticCollection('codeReviewCopilot');
  }

  /** 应用一批评审意见（覆盖旧结果） */
  apply(findings: Finding[]): void {
    this.clear();
    const byFile = new Map<string, Finding[]>();
    for (const finding of findings) {
      const abs = this.resolveAbsPath(finding.filePath);
      if (!abs) {
        continue;
      }
      const list = byFile.get(abs) ?? [];
      list.push(finding);
      byFile.set(abs, list);
    }
    for (const [absPath, list] of byFile) {
      const diagnostics = list
        .filter((f) => f.startLine >= 1 && f.endLine >= f.startLine)
        .map((f) => {
          const range = new vscode.Range(
            new vscode.Position(f.startLine - 1, 0),
            new vscode.Position(Math.max(f.startLine - 1, f.endLine - 1), Number.MAX_SAFE_INTEGER),
          );
          const diag = new vscode.Diagnostic(
            range,
            `[${f.category}] ${f.title}`,
            toDiagnosticSeverity(f.severity),
          );
          diag.source = 'CodeReview Copilot';
          diag.code = f.severity;
          return diag;
        });
      this.collection.set(vscode.Uri.file(absPath), diagnostics);
    }
  }

  clear(): void {
    this.collection.clear();
  }

  /** 仓库相对路径 → 工作区绝对路径；文件不存在时返回 undefined */
  private resolveAbsPath(repoRelativePath: string): string | undefined {
    const normalized = repoRelativePath.replace(/\\/g, '/');
    for (const folder of vscode.workspace.workspaceFolders ?? []) {
      const candidate = path.join(folder.uri.fsPath, ...normalized.split('/'));
      if (fs.existsSync(candidate)) {
        return candidate;
      }
    }
    return undefined;
  }

  dispose(): void {
    this.collection.dispose();
  }
}
