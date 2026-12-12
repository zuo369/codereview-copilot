import axios, { type AxiosAdapter, type AxiosResponse } from 'axios';
import { ElMessage } from 'element-plus';
import type { ApiResponse, PageResult } from '@/types/contracts';

export const isMockMode = (): boolean => import.meta.env.VITE_USE_MOCK === 'true';

const TOKEN_KEY = 'crc_jwt';

export function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY);
}

export function setToken(token: string): void {
  localStorage.setItem(TOKEN_KEY, token);
}

export function clearToken(): void {
  localStorage.removeItem(TOKEN_KEY);
}

const http = axios.create({
  timeout: 30000,
});

// 请求拦截器：统一注入 JWT（A2-1）
http.interceptors.request.use((config) => {
  const token = getToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

// 响应拦截器：统一响应体解析 + 错误提示 + 401 过期跳转（A2-1）
http.interceptors.response.use(
  (response) => {
    const body = response.data as ApiResponse;
    if (body && typeof body.code === 'number' && body.code !== 0) {
      ElMessage.error(body.message || '请求失败');
      return Promise.reject(new Error(body.message || '请求失败'));
    }
    return response;
  },
  (error) => {
    if (error.response?.status === 401) {
      clearToken();
      ElMessage.error('登录已过期，请重新登录');
      // 跳转登录页（避免在登录页重复跳转）
      if (!window.location.pathname.startsWith('/login')) {
        window.location.href = '/login';
      }
    } else {
      const body = error.response?.data as ApiResponse | undefined;
      ElMessage.error(body?.message ?? error.message ?? '网络请求失败');
    }
    return Promise.reject(error);
  },
);

/** 解包统一响应体，返回 data */
export function unwrap<T>(response: AxiosResponse<ApiResponse<T>>): T {
  return response.data.data as T;
}

/** 分页响应归一：后端 PageResult 用 items（B 端契约），前端视图统一消费 list；
 *  兼容原始数组与已归一对象（mock） */
export function toPageResult<T>(data: unknown): PageResult<T> {
  if (Array.isArray(data)) {
    return { list: data as T[], total: data.length, page: 1, pageSize: data.length };
  }
  const page = (data ?? {}) as Partial<PageResult<T>> & { items?: T[] };
  const list = page.list ?? page.items ?? [];
  return {
    list,
    total: page.total ?? list.length,
    page: page.page ?? 1,
    pageSize: page.pageSize ?? list.length,
  };
}

// ---------------------------------------------------------------------------
// Mock 模式（VITE_USE_MOCK=true，联调前自测）：本地 adapter 拦截全部请求
// ---------------------------------------------------------------------------
if (isMockMode()) {
  const mockAdapter = (await import('./mockData')).default;
  http.defaults.adapter = mockAdapter as unknown as AxiosAdapter;
}

export default http;
