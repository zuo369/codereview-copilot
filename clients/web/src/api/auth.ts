import http, { unwrap } from './http';
import type { ApiResponse } from '@/types/contracts';

/** 登录（A2-2）：账号密码 → JWT */
export async function login(username: string, password: string): Promise<{ token: string }> {
  const res = await http.post<ApiResponse<{ token: string }>>('/api/v1/auth/login', {
    username,
    password,
  });
  return unwrap(res);
}

/** 创建插件设备令牌（Web 端管理页面预留） */
export async function createApiToken(name: string): Promise<{ id: number; token: string }> {
  const res = await http.post<ApiResponse<{ id: number; token: string }>>('/api/v1/auth/tokens', { name });
  return unwrap(res);
}
