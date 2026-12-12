<template>
  <div>
    <div class="page-card header-card">
      <el-page-header :content="`扫描任务 #${scanId}`" @back="goBack" />
      <el-alert
        v-if="scan?.status === 'FAILED'"
        type="error"
        title="扫描任务失败"
        :closable="false"
        class="fail-alert"
      />
    </div>

    <!-- 实时进度（A2-4）：SSE 阶段事件流 + 进度条 -->
    <div class="page-card progress-card">
      <div class="stage-row">
        <el-tag :type="statusTagType(scan?.status ?? '')" size="large">
          {{ SCAN_STATUS_LABEL[scan?.status ?? ''] ?? scan?.status ?? '加载中…' }}
        </el-tag>
        <span class="stage-detail">{{ stageDetail }}</span>
        <el-tag v-if="sseConnected" size="small" type="success" effect="plain">实时连接</el-tag>
      </div>
      <el-progress
        :percentage="progress"
        :status="scan?.status === 'FAILED' ? 'exception' : scan?.status === 'DONE' ? 'success' : undefined"
        :stroke-width="14"
      />
      <div v-if="scan?.summary" class="summary">{{ scan.summary }}</div>
    </div>

    <!-- 报告聚合视图（A2-4）：按严重级别 / 类别 / 文件 -->
    <div v-if="scan && scan.status === 'DONE'" class="stats-grid">
      <el-card class="page-card stat-card">
        <template #header>按严重级别</template>
        <div v-for="s in severityStats" :key="s.severity" class="stat-row">
          <el-tag :type="SEVERITY_TAG_TYPE[s.severity]" size="small">{{ SEVERITY_LABEL[s.severity] }}</el-tag>
          <el-progress
            :percentage="ratio(s.count, totalFindings)"
            :stroke-width="10"
            class="stat-bar"
            :show-text="false"
          />
          <span class="stat-count">{{ s.count }}</span>
        </div>
        <el-empty v-if="!severityStats.length" description="暂无数据" :image-size="60" />
      </el-card>

      <el-card class="page-card stat-card">
        <template #header>按问题类别</template>
        <div v-for="c in categoryStats" :key="c.category" class="stat-row">
          <el-tag size="small" type="info">{{ CATEGORY_LABEL[c.category] ?? c.category }}</el-tag>
          <el-progress
            :percentage="ratio(c.count, totalFindings)"
            :stroke-width="10"
            class="stat-bar"
            :show-text="false"
          />
          <span class="stat-count">{{ c.count }}</span>
        </div>
        <el-empty v-if="!categoryStats.length" description="暂无数据" :image-size="60" />
      </el-card>

      <el-card class="page-card stat-card wide">
        <template #header>按文件</template>
        <el-table :data="fileStats" size="small" stripe>
          <el-table-column prop="filePath" label="文件" min-width="220" show-overflow-tooltip />
          <el-table-column prop="count" label="问题数" width="90" align="center" />
        </el-table>
        <el-empty v-if="!fileStats.length" description="暂无数据" :image-size="60" />
      </el-card>
    </div>

    <!-- findings 明细 -->
    <div v-if="scan && scan.status === 'DONE' && findings.length" class="page-card findings-card">
      <div class="findings-title">问题明细（{{ findings.length }}）</div>
      <div v-for="(f, i) in findings" :key="i" class="finding">
        <div class="finding-head">
          <el-tag size="small" :type="SEVERITY_TAG_TYPE[f.severity]">{{ SEVERITY_LABEL[f.severity] }}</el-tag>
          <el-tag size="small" type="info">{{ CATEGORY_LABEL[f.category] ?? f.category }}</el-tag>
          <span class="finding-title">{{ f.title }}</span>
        </div>
        <div class="finding-loc">{{ f.filePath }}:{{ f.startLine }}{{ f.endLine > f.startLine ? `-${f.endLine}` : '' }}</div>
        <div class="finding-msg">{{ f.message }}</div>
        <div v-if="f.suggestion" class="finding-suggestion"><b>建议：</b>{{ f.suggestion }}</div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { fetchScanDetail } from '@/api/scan';
import { useSse } from '@/composables/useSse';
import {
  CATEGORY_LABEL,
  SCAN_STATUS_LABEL,
  SEVERITY_LABEL,
  SEVERITY_TAG_TYPE,
  type Finding,
  type ScanTask,
} from '@/types/contracts';

const route = useRoute();
const router = useRouter();
// 后端扫描任务 ID 为 32 位十六进制字符串（不同步转数字，否则 Number() 会产生 NaN）
const scanId = String(route.params.id ?? '');

const scan = ref<ScanTask | null>(null);
const findings = ref<Finding[]>([]);
const stageDetail = ref('');
const { connected: sseConnected, subscribe } = useSse();
let unsubscribe: (() => void) | undefined;
let pollTimer: ReturnType<typeof setInterval> | undefined;

const progress = computed(() => scan.value?.progress ?? 0);
const totalFindings = computed(() => findings.value.length || (scan.value?.findings?.length ?? 0));
const severityStats = computed(() => scan.value?.severityStats ?? groupBy(findings.value, 'severity'));
const categoryStats = computed(() => scan.value?.categoryStats ?? groupBy(findings.value, 'category'));
const fileStats = computed(() => scan.value?.fileStats ?? groupBy(findings.value, 'filePath'));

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

function ratio(count: number, total: number): number {
  return total > 0 ? Math.round((count / total) * 100) : 0;
}

/** 按字段分组计数，生成报告聚合视图数据 */
function groupBy<K extends keyof Finding>(list: Finding[], key: K): Array<Record<K, Finding[K]> & { count: number }> {
  const map = new Map<Finding[K], number>();
  for (const item of list) {
    map.set(item[key], (map.get(item[key]) ?? 0) + 1);
  }
  return [...map.entries()].map(([k, count]) => ({ [key]: k, count }) as Record<K, Finding[K]> & { count: number });
}

async function refresh() {
  try {
    scan.value = await fetchScanDetail(scanId);
    if (scan.value.findings?.length) {
      findings.value = scan.value.findings;
    }
    if (scan.value.status === 'DONE' || scan.value.status === 'FAILED') {
      stopPolling();
    }
  } catch {
    // 错误提示已由拦截器统一弹出
  }
}

function startPolling() {
  if (pollTimer) {
    return;
  }
  pollTimer = setInterval(() => {
    void refresh();
  }, 4000);
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer);
    pollTimer = undefined;
  }
}

function goBack() {
  void router.push({ name: 'scans' });
}

onMounted(async () => {
  await refresh();
  if (scan.value && scan.value.status !== 'DONE' && scan.value.status !== 'FAILED') {
    // SSE 订阅实时进度；断线自动重连一次，失败降级为轮询
    unsubscribe = subscribe(
      `/api/v1/scans/${scanId}/stream`,
      {
        onStage: (stage) => {
          stageDetail.value = stage.detail;
          scan.value = { ...(scan.value as ScanTask), progress: stage.progress, status: stage.stage };
        },
        onDone: (summary) => {
          stageDetail.value = '';
          scan.value = { ...(scan.value as ScanTask), status: 'DONE', progress: 100, summary };
          void refresh();
          stopPolling();
        },
        onError: () => {
          startPolling();
        },
      },
      () => {
        // 降级轮询
        startPolling();
      },
    );
    startPolling();
  }
});

onBeforeUnmount(() => {
  unsubscribe?.();
  stopPolling();
});
</script>

<style scoped>
.header-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.fail-alert {
  margin-left: 16px;
  flex: 1;
}
.progress-card {
  margin-bottom: 12px;
}
.stage-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}
.stage-detail {
  color: #606266;
  font-size: 13px;
  flex: 1;
}
.summary {
  margin-top: 10px;
  background: #f4f4f5;
  border-radius: 4px;
  padding: 8px 12px;
  font-size: 13px;
}
.stats-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 12px;
  margin-bottom: 12px;
}
.stat-card.wide {
  grid-column: 1 / -1;
}
.stat-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}
.stat-bar {
  flex: 1;
}
.stat-count {
  width: 32px;
  text-align: right;
  font-weight: 600;
}
.findings-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.findings-title {
  font-weight: 600;
  font-size: 15px;
}
.finding {
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  padding: 10px;
}
.finding-head {
  display: flex;
  align-items: center;
  gap: 6px;
}
.finding-title {
  font-weight: 600;
  font-size: 14px;
}
.finding-loc {
  color: #909399;
  font-size: 12px;
  margin: 4px 0;
}
.finding-msg {
  font-size: 13px;
}
.finding-suggestion {
  font-size: 13px;
  color: #476582;
  background: #f0f6ff;
  border-radius: 4px;
  padding: 6px 8px;
  margin-top: 6px;
}
</style>
