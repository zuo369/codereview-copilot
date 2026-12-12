import * as vscode from 'vscode';
import type { FileContext, RepositoryRef, ReviewCreateRequest, ReviewTrigger } from '../types/contracts';
import { Settings } from '../config/settings';
import { getFileDiff, getGitInfo } from './gitInfo';

/** 变更片段窗口：变更行向上下各扩展的行数 */
const CONTEXT_PADDING_LINES = 5;

function repositoryRelativePath(document: vscode.TextDocument): string {
  const root = vscode.workspace.getWorkspaceFolder(document.uri);
  if (!root) {
    return document.fileName.replace(/\\/g, '/');
  }
  const rel = vscode.workspace.asRelativePath(document.uri, false);
  return rel.replace(/\\/g, '/');
}

function workspaceRoot(document: vscode.TextDocument): string | undefined {
  return vscode.workspace.getWorkspaceFolder(document.uri)?.uri.fsPath;
}

/** 构建仓库引用（含 git 分支与 commit，A1-3） */
async function buildRepositoryRef(document: vscode.TextDocument): Promise<RepositoryRef> {
  const root = workspaceRoot(document);
  const git = root ? await getGitInfo(root) : { branch: 'unknown', commit: 'unknown' };
  return { id: Settings.repositoryId, branch: git.branch, commit: git.commit };
}

/** 选区上下文（评审选区 / 评审当前文件，A1-3） */
export async function collectSelectionContext(
  document: vscode.TextDocument,
  selection?: vscode.Selection,
): Promise<FileContext> {
  const range = selection && !selection.isEmpty
    ? selection
    : new vscode.Selection(0, 0, Math.max(0, document.lineCount - 1), document.lineAt(Math.max(0, document.lineCount - 1)).text.length);
  const startLine = range.start.line + 1;
  const endLine = range.end.line + 1;
  return {
    path: repositoryRelativePath(document),
    languageId: document.languageId,
    content: document.getText(),
    selection: { startLine, endLine },
  };
}

/**
 * 保存自检上下文（A1-3 / A1-7）。
 * 优先采集 git diff；无 git 时退化为"变更行 + 上下文窗口"的片段。
 * uploadMode=diff-only 时仅上传变更附近片段，保护隐私、减少上传量。
 */
export async function collectSaveContext(
  document: vscode.TextDocument,
  changedRange: { startLine: number; endLine: number },
): Promise<FileContext> {
  const repoPath = repositoryRelativePath(document);
  const root = workspaceRoot(document);
  const gitDiff = root ? await getFileDiff(root, repoPath) : undefined;

  const diffOnly = Settings.uploadMode === 'diff-only';
  const paddedStart = Math.max(1, changedRange.startLine - CONTEXT_PADDING_LINES);
  const paddedEnd = Math.min(document.lineCount, changedRange.endLine + CONTEXT_PADDING_LINES);
  const snippet = document.getText(
    new vscode.Range(
      new vscode.Position(paddedStart - 1, 0),
      new vscode.Position(Math.max(paddedStart - 1, paddedEnd - 1), Number.MAX_SAFE_INTEGER),
    ),
  );

  const diffText = gitDiff ?? formatSyntheticDiff(document, changedRange, snippet);

  return {
    path: repoPath,
    languageId: document.languageId,
    content: diffOnly ? snippet : document.getText(),
    selection: { startLine: changedRange.startLine, endLine: changedRange.endLine },
    diff: diffText,
  };
}

/** 无 git 时由变更行范围拼一个最小 unified diff 片段 */
function formatSyntheticDiff(
  document: vscode.TextDocument,
  range: { startLine: number; endLine: number },
  snippet: string,
): string {
  const header = `--- a/${document.fileName.replace(/\\/g, '/')}\n+++ b/${document.fileName.replace(/\\/g, '/')}\n`;
  const changedLines: string[] = [];
  for (let line = range.startLine; line <= range.endLine && line <= document.lineCount; line++) {
    changedLines.push(`+${document.lineAt(line - 1).text}`);
  }
  return `${header}@@ -${range.startLine},${range.endLine - range.startLine + 1} +${range.startLine},${range.endLine - range.startLine + 1} @@\n${changedLines.join('\n')}\n（变更片段由插件本地合成，含上下 ${CONTEXT_PADDING_LINES} 行）\n${snippet}`;
}

/** 组装完整评审请求体 */
export async function buildReviewRequest(
  trigger: ReviewTrigger,
  document: vscode.TextDocument,
  file: FileContext,
): Promise<ReviewCreateRequest> {
  return {
    trigger,
    repository: await buildRepositoryRef(document),
    files: [file],
    options: {
      severityThreshold: Settings.severityThreshold,
    },
  };
}

/** 组装项目扫描请求体（A1-4 项目扫描入口） */
export async function buildScanRequest(
  root: vscode.Uri,
  fullScan: boolean,
): Promise<{ repository: RepositoryRef; mode: 'incremental' | 'full' }> {
  const git = await getGitInfo(root.fsPath);
  return {
    repository: { id: Settings.repositoryId, branch: git.branch, commit: git.commit },
    mode: fullScan ? 'full' : 'incremental',
  };
}
