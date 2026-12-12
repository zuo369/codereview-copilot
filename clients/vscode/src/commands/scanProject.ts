import * as vscode from 'vscode';
import { TokenStore } from '../config/tokenStore';
import { Settings } from '../config/settings';
import { buildScanRequest } from '../context/contextCollector';
import { buildApiClient, requireToken } from './common';

/**
 * 项目扫描（A1-4 / A1-8）：命令面板 / 资源管理器右键。
 * 选择增量或全量 → POST /api/v1/scans → 扫描创建后跳转 Web 报告页。
 */
export function registerScanProject(tokenStore: TokenStore): vscode.Disposable {
  return vscode.commands.registerCommand('codeReviewCopilot.scanProject', async () => {
    const folder = vscode.workspace.workspaceFolders?.[0];
    if (!folder) {
      vscode.window.showWarningMessage('请先打开一个工作区文件夹再发起项目扫描。');
      return;
    }
    const token = await requireToken(tokenStore);
    if (!token) {
      return;
    }

    const mode = await vscode.window.showQuickPick(
      [
        { label: '增量扫描', description: '仅评审与上次扫描相比的变更文件', value: 'incremental' },
        { label: '全量扫描', description: '评审仓库全部文件（耗时更长）', value: 'full' },
      ],
      { placeHolder: '选择扫描模式' },
    );
    if (!mode) {
      return;
    }

    const client = buildApiClient(token);
    await vscode.window.withProgress(
      { location: vscode.ProgressLocation.Notification, title: '正在创建项目扫描任务…', cancellable: false },
      async () => {
        try {
          const body = await buildScanRequest(folder.uri, mode.value === 'full');
          const created = await client.createScan(body);
          // A1-8：扫描完成后跳转 Web 报告页
          const reportUrl = `${Settings.webBaseUrl}/scans/${created.scanId}`;
          const choice = await vscode.window.showInformationMessage(
            `扫描任务已创建（ID ${created.scanId}），进度与报告可在 Web 控制台查看。`,
            '打开报告页',
          );
          if (choice === '打开报告页') {
            void vscode.env.openExternal(vscode.Uri.parse(reportUrl));
          }
        } catch (err) {
          const message = err instanceof Error ? err.message : String(err);
          vscode.window.showErrorMessage(`创建扫描任务失败：${message}`);
        }
      },
    );
  });
}
