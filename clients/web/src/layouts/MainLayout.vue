<template>
  <el-container class="layout">
    <el-aside width="220px" class="aside">
      <div class="brand">
        <span class="brand-dot" />
        <span>CodeReview Copilot</span>
      </div>
      <el-menu :default-active="activeMenu" router class="menu">
        <el-menu-item index="/reviews">
          <el-icon><Document /></el-icon>
          <span>评审历史</span>
        </el-menu-item>
        <el-menu-item index="/scans">
          <el-icon><Search /></el-icon>
          <span>扫描报告</span>
        </el-menu-item>
        <el-menu-item index="/rules">
          <el-icon><Setting /></el-icon>
          <span>规则配置</span>
        </el-menu-item>
        <el-menu-item index="/usage">
          <el-icon><TrendCharts /></el-icon>
          <span>用量统计</span>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="header">
        <div class="header-title">{{ route.meta.title }}</div>
        <div class="header-right">
          <el-dropdown @command="onUserCommand">
            <span class="user">
              <el-icon><User /></el-icon>
              {{ auth.username || '未命名用户' }}
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { computed } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { ElMessageBox } from 'element-plus';
import { useAuthStore } from '@/stores/auth';

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();

const activeMenu = computed(() => {
  if (route.path.startsWith('/scans')) {
    return '/scans';
  }
  return route.path;
});

async function onUserCommand(command: string) {
  if (command === 'logout') {
    await ElMessageBox.confirm('确定退出登录吗？', '提示', { type: 'warning' });
    auth.logout();
    await router.push({ name: 'login' });
  }
}
</script>

<style scoped>
.layout {
  height: 100%;
}
.aside {
  background: #1d2733;
  display: flex;
  flex-direction: column;
}
.brand {
  color: #fff;
  font-weight: 600;
  font-size: 15px;
  padding: 18px 16px;
  display: flex;
  align-items: center;
  gap: 8px;
}
.brand-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #409eff;
  display: inline-block;
}
.menu {
  border-right: none;
  background: transparent;
  flex: 1;
}
.menu :deep(.el-menu-item) {
  color: #c0c8d4;
}
.menu :deep(.el-menu-item.is-active) {
  color: #fff;
  background: #2b3a4d;
}
.menu :deep(.el-menu-item:hover) {
  background: #24303f;
}
.header {
  background: #fff;
  border-bottom: 1px solid #e4e7ed;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.header-title {
  font-size: 16px;
  font-weight: 600;
}
.user {
  display: flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  color: #303133;
}
.main {
  padding: 16px;
  overflow: auto;
}
</style>
