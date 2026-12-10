import * as vscode from 'vscode';
import { TokenStore } from '../config/tokenStore';
import { Settings } from '../config/settings';
import { createApiToken, loginWithPassword } from '../api/authApi';

/**
 * 登录与令牌管理（A1-2）。
 * 三种方式：输入已有设备令牌 / 账号密码登录（自动创建插件设备令牌）/ mock 模式模拟登录。
 * 令牌仅写入 VS Code SecretStorage。
 */
export function registerLogin(tokenStore: TokenStore): vscode.Disposable {
  return vscode.commands.registerCommand('codeReviewCopilot.login', async () => {
    // mock 模式：模拟登录，便于联调前跑通全链路
    if (Settings.mockMode) {
      const token = await vscode.window.showInputBox({
        title: '登录（mock 模式）',
        prompt: '输入任意令牌值（mock 模式下仅本地保存）',
        password: true,
        placeHolder: 'mock-token-xxx',
      });
      if (token !== undefined) {
        await tokenStore.setToken(token || 'mock-token');
        vscode.window.showInformationMessage('登录成功（mock 模式）。');
      }
      return;
    }

    const way = await vscode.window.showQuickPick(
      [
        { label: '输入设备令牌', description: '已通过 Web 控制台创建过令牌', value: 'token' },
        { label: '账号密码登录', description: '登录后自动创建插件设备令牌', value: 'password' },
      ],
      { placeHolder: '选择登录方式', ignoreFocusOut: true },
    );
    if (!way) {
      return;
    }

    try {
      let token: string;
      if (way.value === 'token') {
        const input = await vscode.window.showInputBox({
          title: '输入设备令牌',
          prompt: '令牌仅保存在本机 SecretStorage，不会写入任何文件',
          password: true,
          ignoreFocusOut: true,
        });
        if (!input) {
          return;
        }
        token = input;
      } else {
        const username = await vscode.window.showInputBox({
          title: '账号登录',
          prompt: '请输入用户名',
          ignoreFocusOut: true,
        });
        if (!username) {
          return;
        }
        const password = await vscode.window.showInputBox({
          title: '账号登录',
          prompt: '请输入密码',
          password: true,
          ignoreFocusOut: true,
        });
        if (password === undefined) {
          return;
        }
        const jwt = await loginWithPassword(Settings.serverUrl, username, password);
        token = await createApiToken(Settings.serverUrl, jwt);
      }
      await tokenStore.setToken(token);
      vscode.window.showInformationMessage('登录成功，令牌已安全保存。');
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      vscode.window.showErrorMessage(`登录失败：${message}`);
    }
  });
}

/** 登出（A1-2）：清除 SecretStorage 中的令牌 */
export function registerLogout(tokenStore: TokenStore): vscode.Disposable {
  return vscode.commands.registerCommand('codeReviewCopilot.logout', async () => {
    await tokenStore.clearToken();
    vscode.window.showInformationMessage('已登出并清除本地令牌。');
  });
}
