<template>
  <div class="page-card">
    <!-- 工具栏：发起扫描（A2-4） -->
    <div class="toolbar">
      <el-input
        v-model="repoUrl"
        placeholder="仓库地址，如 https://github.com/owner/repo.git"
        style="width: 340px"
        clearable
      />
      <el-radio-group v-model="scanMode" size="default">
        <el-radio-button value="incremental">增量扫描</el-radio-button>
        <el-radio-button value="full">全量扫描</el-radio-button>
      </el-radio-group>
      <el-button type="primary" :icon="VideoPlay" :loading="creating" @click="createScan">
        发起项目扫描
      </el-button>
      <el-button :icon="Refresh" @click="load">刷新</el-button>
    </div>

    <el-table v-loading="loading" :data="list" stripe>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column label="模式" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="row.mode === 'full' ? 'warning' : 'info'">
            {{ row.mode === 'full' ? '全量' : '增量' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="branch" label="分支" width="110" show-overflow-tooltip />
      <el-table-column label="状态" width="140">
        <template #default="{ row }">
          <el-tag size="small" :type="statusTagType(row.status)">{{ SCAN_STATUS_LABEL[row.status] ?? row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="进度" min-width="180">
        <template #default="{ row }">
          <el-progress
            v-if="row.status !== 'DONE' && row.status !== 'FAILED'"
            :percentage="row.progress ?? 0"
            :stroke-width="10"
          />
          <span v-else>{{ row.status === 'DONE' ? '完成' : '-' }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="summary" label="摘要" min-width="220" show-overflow-tooltip />
      <el-table-column label="发起时间" width="170">
        <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="110" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">查看报告</el-button>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import { Refresh, VideoPlay } from '@element-plus/icons-vue';
import { fetchScanList } from '@/api/scan';
import http, { unwrap } from '@/api/http';
import { SCAN_STATUS_LABEL, type ApiResponse, type ScanTask } from '@/types/contracts';

const router = useRouter();
const loading = ref(false);
const creating = ref(false);
const scanMode = ref<'incremental' | 'full'>('incremental');
const repoUrl = ref('');
const list = ref<ScanTask[]>([]);

let timer: ReturnType<typeof setInterval> | undefined;

function statusTagType(status: string): 'success' | 'warning' | 'primary' | 'danger' | 'info' {
  const map: Record<string, 'success' | 'warning' | 'primary' | 'danger' | 'info'> = {
    DONE: 'success',
    FAILED: 'danger',
    QUEUED: 'info',
    CONTEXT_BUILD: 'primary',
    ANALYZING: 'warning',
    REPORTING: 'warning',
  };
  return map[status] ?? 'info';
}

function formatTime(iso?: string): string {
  if (!iso) {
    return '-';
  }
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('zh-CN', { hour12: false });
}

async function load() {
  loading.value = true;
  try {
    const page = await fetchScanList();
    list.value = page.list ?? [];
  } catch {
    // 错误提示已由拦截器统一弹出
  } finally {
    loading.value = false;
  }
}

/** 发起扫描（A2-4）：POST /api/v1/scans → 跳转详情页查看实时进度 */
async function createScan() {
  // 后端契约（C 端 ScanCreateRequest）：repositoryUrl 必填，branch 缺省 main，mode 忽略大小写
  if (!repoUrl.value.trim()) {
    ElMessage.warning('请先填写仓库地址');
    return;
  }
  creating.value = true;
  try {
    const res = await http.post<ApiResponse<{ scanId: number | string }>>('/api/v1/scans', {
      repositoryUrl: repoUrl.value.trim(),
      branch: 'main',
      mode: scanMode.value,
    });
    const { scanId } = unwrap(res);
    ElMessage.success(`扫描任务已创建（ID ${scanId}）`);
    await router.push({ name: 'scan-detail', params: { id: scanId } });
  } catch {
    // 错误提示已由拦截器统一弹出
  } finally {
    creating.value = false;
  }
}

function openDetail(row: ScanTask) {
  void router.push({ name: 'scan-detail', params: { id: row.id } });
}

onMounted(() => {
  void load();
  // 存在进行中的任务时定时刷新列表
  timer = setInterval(() => {
    if (list.value.some((s) => s.status !== 'DONE' && s.status !== 'FAILED')) {
      void load();
    }
  }, 5000);
});

onBeforeUnmount(() => {
  if (timer) {
    clearInterval(timer);
  }
});
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}
</style>
