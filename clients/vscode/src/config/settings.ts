import * as vscode from 'vscode';
import type { Severity } from '../types/contracts';

/** 插件配置项读取封装（对应 package.json contributes.configuration） */
export class Settings {
  private static section(): vscode.WorkspaceConfiguration {
    return vscode.workspace.getConfiguration('codeReviewCopilot');
  }

  /** 后端服务地址（不含路径后缀） */
  static get serverUrl(): string {
    const url = String(this.section().get<string>('serverUrl') ?? 'http://127.0.0.1:8081');
    return url.replace(/\/+$/, '');
  }

  /** 当前工作区在后端登记的仓库 ID（0 表示未登记） */
  static get repositoryId(): number {
    return Number(this.section().get<number>('repositoryId') ?? 0);
  }

  static get severityThreshold(): Severity {
    return this.section().get<Severity>('severityThreshold') ?? 'INFO';
  }

  static get saveReviewEnabled(): boolean {
    return this.section().get<boolean>('saveReviewEnabled') ?? true;
  }

  static get saveReviewDebounceMs(): number {
    const v = this.section().get<number>('saveReviewDebounceMs') ?? 3000;
    return Math.max(500, v);
  }

  /** full=上传文件全文；diff-only=仅上传变更片段（隐私优先） */
  static get uploadMode(): 'full' | 'diff-only' {
    return this.section().get<'full' | 'diff-only'>('uploadMode') ?? 'full';
  }

  /** 联调前本地自测：不访问后端，使用内置 mock 流式数据 */
  static get mockMode(): boolean {
    return this.section().get<boolean>('mockMode') ?? false;
  }

  /** 快捷跳转 Web 控制台对应页面 */
  static get webBaseUrl(): string {
    return this.serverUrl;
  }

  static onChange(listener: (e: vscode.ConfigurationChangeEvent) => void): vscode.Disposable {
    return vscode.workspace.onDidChangeConfiguration(listener);
  }
}
