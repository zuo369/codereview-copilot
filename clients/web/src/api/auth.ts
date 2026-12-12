import http, { unwrap } from './http';
import type { ApiResponse } from '@/types/contracts';

/** 登录（A2-2）：账号密码 → JWT
 *  后端响应体为 OAuth 风格：{ accessToken, tokenType, expiresInSeconds, user }（B 端契约），
 *  此处适配为 store 使用的 { token }，与 JetBrains 插件解析保持一致 */
export async function login(username: string, password: string): Promise<{ token: string }> {
  const res = await http.post<ApiResponse<{ accessToken: string }>>('/api/v1/auth/login', {
    username,
    password,
  });
  const { accessToken } = unwrap(res);
  return { token: accessToken };
}

/** 创建插件设备令牌（Web 端管理页面预留） */
export async function createApiToken(name: string): Promise<{ id: number; token: string }> {
  const res = await http.post<ApiResponse<{ id: number; token: string }>>('/api/v1/auth/tokens', { name });
  return unwrap(res);
}
