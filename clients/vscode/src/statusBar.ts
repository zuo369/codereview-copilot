import * as vscode from 'vscode';

/**
 * 状态栏指示（A1-8）：
 * 评审中显示同步旋转图标与阶段说明；完成显示问题计数；点击展开结果面板。
 */
export class StatusBar implements vscode.Disposable {
  private readonly item: vscode.StatusBarItem;

  constructor() {
    this.item = vscode.window.createStatusBarItem(vscode.StatusBarAlignment.Right, 100);
    this.item.command = { title: '查看评审结果', command: 'codeReviewCopilot.showResults' };
    this.item.show();
  }

  showReviewing(detail?: string): void {
    this.item.text = `$(sync~spin) 评审中…`;
    this.item.tooltip = detail ? `评审中：${detail}` : 'CodeReview Copilot 评审进行中';
    this.item.backgroundColor = undefined;
  }

  showDone(findingCount: number): void {
    this.item.text = findingCount > 0
      ? `$(warning) 评审：${findingCount} 个问题`
      : '$(check) 评审：通过';
    this.item.tooltip = 'CodeReview Copilot：点击查看评审结果';
    this.item.backgroundColor = undefined;
  }

  showError(): void {
    this.item.text = '$(error) 评审失败';
    this.item.tooltip = 'CodeReview Copilot：最近一次评审失败，点击面板查看详情';
    this.item.backgroundColor = new vscode.ThemeColor('statusBarItem.errorBackground');
  }

  /** 重置为待命状态 */
  showIdle(): void {
    this.item.text = '$(check) CodeReview Copilot';
    this.item.tooltip = 'CodeReview Copilot：等待评审';
    this.item.backgroundColor = undefined;
  }

  dispose(): void {
    this.item.dispose();
  }
}
