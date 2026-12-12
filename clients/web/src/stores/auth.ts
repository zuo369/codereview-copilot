import { defineStore } from 'pinia';
import { clearToken, getToken, setToken } from '@/api/http';
import { login as apiLogin } from '@/api/auth';

/** 认证状态（A2-2）：JWT 持久化（localStorage）+ 登录/登出 */
export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: getToken() ?? '',
    username: localStorage.getItem('crc_username') ?? '',
  }),
  getters: {
    isLoggedIn: (state) => state.token !== '',
  },
  actions: {
    async login(username: string, password: string) {
      const { token } = await apiLogin(username, password);
      this.token = token;
      this.username = username;
      setToken(token);
      localStorage.setItem('crc_username', username);
    },
    logout() {
      this.token = '';
      this.username = '';
      clearToken();
      localStorage.removeItem('crc_username');
    },
  },
});
