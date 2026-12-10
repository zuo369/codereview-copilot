import { execFile } from 'child_process';
import { promisify } from 'util';

const execFileAsync = promisify(execFile);
const GIT_TIMEOUT_MS = 5000;

/** 统一执行 git 命令，失败静默返回 undefined（不阻塞评审主流程） */
async function runGit(
  cwd: string,
  args: string[],
): Promise<string | undefined> {
  try {
    const { stdout } = await execFileAsync('git', args, {
      cwd,
      timeout: GIT_TIMEOUT_MS,
      windowsHide: true,
    });
    return stdout.trim();
  } catch {
    return undefined;
  }
}

export interface GitInfo {
  branch: string;
  commit: string;
}

/**
 * 采集当前工作区的 git 分支与短 commit（A1-3）。
 * 非 git 仓库时返回占位值。
 */
export async function getGitInfo(workspaceRoot: string): Promise<GitInfo> {
  const branch = (await runGit(workspaceRoot, ['rev-parse', '--abbrev-ref', 'HEAD'])) || 'unknown';
  const commit = (await runGit(workspaceRoot, ['rev-parse', '--short', 'HEAD'])) || 'unknown';
  return { branch, commit };
}

/**
 * 获取文件相对 HEAD 的工作区变更（unified diff 格式，A1-3）。
 * 用于保存自检的 diff 采集；文件未被追踪或 git 不可用时返回 undefined。
 */
export async function getFileDiff(
  workspaceRoot: string,
  repoRelativePath: string,
): Promise<string | undefined> {
  const diff = await runGit(workspaceRoot, [
    'diff',
    '--unified=3',
    '--',
    repoRelativePath,
  ]);
  return diff && diff.length > 0 ? diff : undefined;
}
