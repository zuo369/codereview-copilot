import type { ApiResponse } from '../types/contracts';

/**
 * 认证相关 API（A1-2 登录与令牌管理）。
 * 账号密码登录换取 JWT，再以 JWT 创建设备令牌（仅返回一次明文）。
 */
export async function loginWithPassword(
  serverUrl: string,
  username: string,
  password: string,
): Promise<string> {
  const res = await fetch(`${serverUrl}/api/v1/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password }),
  });
  const body = (await res.json()) as ApiResponse<{ token: string }>;
  if (body.code !== 0 || !body.data?.token) {
    throw new Error(body.message || `登录失败（HTTP ${res.status}）`);
  }
  return body.data.token;
}

/** 以 JWT 创建插件设备令牌（返回明文 token，仅此一次可见） */
export async function createApiToken(serverUrl: string, jwt: string): Promise<string> {
  const res = await fetch(`${serverUrl}/api/v1/auth/tokens`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${jwt}`,
    },
    body: JSON.stringify({ name: 'VS Code 插件' }),
  });
  const body = (await res.json()) as ApiResponse<{ token: string }>;
  if (body.code !== 0 || !body.data?.token) {
    throw new Error(body.message || `创建设备令牌失败（HTTP ${res.status}）`);
  }
  return body.data.token;
}
