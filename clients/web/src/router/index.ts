import { createRouter, createWebHistory } from 'vue-router';
import { useAuthStore } from '@/stores/auth';

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { title: '登录' },
    },
    {
      path: '/',
      component: () => import('@/layouts/MainLayout.vue'),
      redirect: '/reviews',
      children: [
        {
          path: 'reviews',
          name: 'reviews',
          component: () => import('@/views/ReviewHistoryView.vue'),
          meta: { title: '评审历史' },
        },
        {
          path: 'scans',
          name: 'scans',
          component: () => import('@/views/ScanReportView.vue'),
          meta: { title: '扫描报告' },
        },
        {
          path: 'scans/:id',
          name: 'scan-detail',
          component: () => import('@/views/ScanDetailView.vue'),
          meta: { title: '扫描报告详情' },
        },
        {
          path: 'rules',
          name: 'rules',
          component: () => import('@/views/RuleConfigView.vue'),
          meta: { title: '规则配置' },
        },
        {
          path: 'usage',
          name: 'usage',
          component: () => import('@/views/UsageStatsView.vue'),
          meta: { title: '用量统计' },
        },
      ],
    },
    { path: '/:pathMatch(.*)*', redirect: '/reviews' },
  ],
});

// 路由守卫：未登录跳转登录页（A2-2 过期跳转在拦截器中兜底）
router.beforeEach((to) => {
  const auth = useAuthStore();
  if (to.name !== 'login' && !auth.isLoggedIn) {
    return { name: 'login', query: { redirect: to.fullPath } };
  }
  if (to.name === 'login' && auth.isLoggedIn) {
    return { name: 'reviews' };
  }
  return true;
});

router.afterEach((to) => {
  document.title = to.meta.title ? `${String(to.meta.title)} - CodeReview Copilot` : 'CodeReview Copilot';
});

export default router;
