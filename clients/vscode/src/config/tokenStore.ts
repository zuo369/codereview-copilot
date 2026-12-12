import * as vscode from 'vscode';

/**
 * 设备令牌安全存储封装（A1-2）。
 * 密钥写入 VS Code SecretStorage，绝不写入工作区配置或日志。
 */
const TOKEN_KEY = 'codeReviewCopilot.apiToken';

export class TokenStore {
  constructor(private readonly secrets: vscode.SecretStorage) {}

  async getToken(): Promise<string | undefined> {
    return this.secrets.get(TOKEN_KEY);
  }

  async setToken(token: string): Promise<void> {
    await this.secrets.store(TOKEN_KEY, token);
  }

  async clearToken(): Promise<void> {
    await this.secrets.delete(TOKEN_KEY);
  }

  async hasToken(): Promise<boolean> {
    return (await this.getToken()) !== undefined;
  }
}
