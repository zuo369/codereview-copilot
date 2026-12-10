import { fileURLToPath, URL } from 'node:url';
import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';

// VITE_API_BASE_URL 默认指向本地后端（见仓库根目录 .env.example）
const apiBase = process.env.VITE_API_BASE_URL ?? 'http://127.0.0.1:8081';

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    proxy: {
      // 开发环境统一经 Vite 代理转发后端，避免 CORS 与跨域鉴权问题
      '/api': {
        target: apiBase,
        changeOrigin: true,
      },
    },
  },
});
