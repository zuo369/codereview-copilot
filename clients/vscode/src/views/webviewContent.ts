/** 生成侧边栏 Webview 的 HTML（A1-6）。内联脚本通过 postMessage 与宿主通信。 */
export function buildResultsWebviewHtml(
  webviewBase: { cspSource: string },
  nonce: string,
): string {
  return `<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8" />
  <meta http-equiv="Content-Security-Policy"
        content="default-src 'none'; style-src ${webviewBase.cspSource} 'unsafe-inline'; script-src 'nonce-${nonce}';" />
  <style>
    :root {
      --bg: var(--vscode-sideBar-background);
      --fg: var(--vscode-sideBar-foreground);
      --border: var(--vscode-panel-border);
      --link: var(--vscode-textLink-foreground);
    }
    * { box-sizing: border-box; margin: 0; padding: 0; }
    body { font-family: var(--vscode-font-family); font-size: var(--vscode-font-size); color: var(--fg); padding: 8px; }
    .hidden { display: none !important; }
    #empty, #error { padding: 16px 8px; color: var(--vscode-descriptionForeground); text-align: center; }
    #error { color: var(--vscode-errorForeground); }
    #progress { padding: 8px; }
    #stage-detail { margin-bottom: 6px; color: var(--vscode-descriptionForeground); }
    .bar { height: 4px; background: var(--vscode-progressBar-background); border-radius: 2px; overflow: hidden; }
    .bar > div { height: 100%; background: var(--vscode-progressBar-foreground, var(--vscode-button-background)); width: 0%; transition: width .3s; }
    .group { margin-top: 10px; }
    .group-header { display: flex; align-items: center; gap: 6px; font-weight: 600; padding: 4px 2px; cursor: default; }
    .badge { padding: 1px 8px; border-radius: 10px; font-size: 11px; color: #fff; }
    .badge-BLOCKER { background: #e51400; }
    .badge-MAJOR { background: #e3a000; }
    .badge-MINOR { background: #0090f1; }
    .badge-INFO { background: #6a737d; }
    .finding { border: 1px solid var(--border); border-radius: 4px; padding: 6px 8px; margin: 4px 0; cursor: pointer; }
    .finding:hover { background: var(--vscode-list-hoverBackground); }
    .finding-title { font-weight: 600; }
    .finding-meta { color: var(--vscode-descriptionForeground); font-size: 11px; margin: 2px 0; }
    .finding-msg { font-size: 12px; margin: 2px 0; }
    .finding-suggestion { font-size: 12px; margin: 4px 0 0; padding: 4px 6px; background: var(--vscode-textCodeBlock-background); border-radius: 3px; }
    .summary { margin-top: 10px; padding: 8px; background: var(--vscode-textCodeBlock-background); border-radius: 4px; font-size: 12px; }
    .usage { color: var(--vscode-descriptionForeground); font-size: 11px; margin-top: 4px; }
  </style>
</head>
<body>
  <div id="progress" class="hidden">
    <div id="stage-detail">正在准备…</div>
    <div class="bar"><div id="bar-fill"></div></div>
  </div>
  <div id="empty">尚未开始评审。<br/>选中代码后执行「评审选区」（Ctrl+Alt+R）。</div>
  <div id="error" class="hidden"></div>
  <div id="groups"></div>
  <div id="summary" class="summary hidden"></div>

  <script nonce="${nonce}">
    const vscode = acquireVsCodeApi();
    const groupsEl = document.getElementById('groups');
    const groups = new Map();
    const SEVERITY_ORDER = ['BLOCKER', 'MAJOR', 'MINOR', 'INFO'];
    const SEVERITY_LABEL = { BLOCKER: '阻断', MAJOR: '严重', MINOR: '次要', INFO: '提示' };

    function el(tag, cls, text) {
      const node = document.createElement(tag);
      if (cls) node.className = cls;
      if (text !== undefined) node.textContent = text;
      return node;
    }

    function show(id) {
      for (const key of ['progress', 'empty', 'error', 'groups', 'summary']) {
        document.getElementById(key).classList.toggle('hidden', key !== id);
      }
    }

    function ensureGroup(severity) {
      if (groups.has(severity)) return groups.get(severity);
      const group = el('div', 'group');
      const header = el('div', 'group-header');
      header.appendChild(el('span', 'badge badge-' + severity, SEVERITY_LABEL[severity] + '（' + severity + '）'));
      header.appendChild(el('span', '', '0 个问题'));
      group.appendChild(header);
      groupsEl.appendChild(group);
      groups.set(severity, { group, header });
      return groups.get(severity);
    }

    function appendFinding(f) {
      const g = ensureGroup(f.severity);
      const countEl = g.header.lastElementChild;
      const n = parseInt(countEl.textContent, 10) + 1;
      countEl.textContent = n + ' 个问题';
      const item = el('div', 'finding');
      item.appendChild(el('div', 'finding-title', f.title));
      item.appendChild(el('div', 'finding-meta', f.filePath + ':' + f.startLine + (f.endLine > f.startLine ? '-' + f.endLine : '') + ' · ' + f.category + ' · ' + f.agentSource));
      item.appendChild(el('div', 'finding-msg', f.message));
      if (f.suggestion) item.appendChild(el('div', 'finding-suggestion', '建议：' + f.suggestion));
      item.addEventListener('click', () => {
        vscode.postMessage({ command: 'open', filePath: f.filePath, startLine: f.startLine, endLine: f.endLine });
      });
      g.group.appendChild(item);
    }

    window.addEventListener('message', (event) => {
      const msg = event.data;
      switch (msg.command) {
        case 'progress':
          show('progress');
          document.getElementById('stage-detail').textContent = (msg.progress !== undefined ? msg.progress + '% · ' : '') + msg.detail;
          document.getElementById('bar-fill').style.width = (msg.progress || 0) + '%';
          break;
        case 'finding':
          show('groups');
          appendFinding(msg.finding);
          break;
        case 'summary':
          const s = document.getElementById('summary');
          s.classList.remove('hidden');
          s.textContent = msg.summary;
          if (msg.usage) {
            s.appendChild(el('div', 'usage', 'tokens: ' + msg.usage.promptTokens + ' + ' + msg.usage.completionTokens + ' · 费用约 ¥' + (msg.usage.cost || 0)));
          }
          break;
        case 'error':
          show('error');
          document.getElementById('error').textContent = msg.message;
          break;
        case 'reset':
          groups.clear();
          groupsEl.innerHTML = '';
          document.getElementById('summary').classList.add('hidden');
          document.getElementById('summary').textContent = '';
          show('empty');
          break;
      }
    });
  </script>
</body>
</html>`;
}
