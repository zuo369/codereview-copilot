import * as vscode from 'vscode';
import { HttpReviewApiClient } from '../api/reviewApiClient';
import { MockReviewApiClient } from '../api/mockApiClient';
import { ReviewApiClient } from '../api/types';
import { Settings } from '../config/settings';
import { TokenStore } from '../config/tokenStore';

/**
 * 按配置构造 API 客户端：mock 模式返回内置 mock（联调前自测），
 * 否则返回指向后端地址的 REST 客户端。
 */
export function buildApiClient(token: string): ReviewApiClient {
  if (Settings.mockMode) {
    return new MockReviewApiClient();
  }
  return new HttpReviewApiClient(Settings.serverUrl, token);
}

/**
 * 执行评审前的令牌检查（A1-2）。
 * mock 模式跳过检查；无令牌时引导用户登录。
 */
export async function requireToken(tokenStore: TokenStore): Promise<string | undefined> {
  if (Settings.mockMode) {
    return 'mock-token';
  }
  const token = await tokenStore.getToken();
  if (token) {
    return token;
  }
  const choice = await vscode.window.showWarningMessage(
    '尚未登录 CodeReview Copilot，请先配置访问令牌。',
    '去登录',
  );
  if (choice === '去登录') {
    await vscode.commands.executeCommand('codeReviewCopilot.login');
  }
  return undefined;
}

/** 检查活动编辑器，无编辑器时提示并返回 undefined */
export function activeEditor(): vscode.TextEditor | undefined {
  const editor = vscode.window.activeTextEditor;
  if (!editor) {
    vscode.window.showWarningMessage('请先打开一个文件再执行评审。');
    return undefined;
  }
  return editor;
}
