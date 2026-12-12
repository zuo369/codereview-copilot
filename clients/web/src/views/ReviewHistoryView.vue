<template>
  <div class="page-card">
    <!-- 筛选区：仓库 / 状态 / 触发方式（A2-3） -->
    <el-form inline class="filters">
      <el-form-item label="触发方式">
        <el-select v-model="filters.trigger" placeholder="全部" clearable style="width: 140px" @change="reload">
          <el-option v-for="(label, value) in TRIGGER_LABEL" :key="value" :label="label" :value="value" />
        </el-select>
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" placeholder="全部" clearable style="width: 140px" @change="reload">
          <el-option label="已完成" value="DONE" />
          <el-option label="失败" value="ERROR" />
          <el-option label="失败（扫描）" value="FAILED" />
          <el-option label="排队中" value="QUEUED" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :icon="Search" @click="reload">查询</el-button>
        <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
      </el-form-item>
    </el-form>

    <el-table v-loading="loading" :data="list" stripe>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column label="触发方式" width="110">
        <template #default="{ row }">
          <el-tag size="small" type="info">{{ triggerLabel(row.trigger) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="filePath" label="文件" min-width="200" show-overflow-tooltip />
      <el-table-column prop="branch" label="分支" width="110" show-overflow-tooltip />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="statusTagType(row.status)">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="发现" width="90">
        <template #default="{ row }">
          <span v-if="row.findingsCount != null || row.findings?.length || row.status === 'DONE'">
            {{ row.findingsCount ?? row.findings?.length ?? 0 }}
          </span>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column label="费用" width="90">
        <template #default="{ row }">
          <span v-if="row.cost != null || row.usage">¥{{ (row.cost ?? row.usage?.cost ?? 0).toFixed(2) }}</span>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column label="时间" width="170">
        <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="90" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-model:current-page="pagination.page"
      v-model:page-size="pagination.pageSize"
      class="pagination"
      background
      layout="total, sizes, prev, pager, next"
      :total="pagination.total"
      :page-sizes="[10, 20, 50, 100]"
      @change="reload"
    />

    <!-- 详情抽屉：findings 渲染（A2-3） -->
    <el-drawer v-model="drawerVisible" :title="`评审详情 #${detail?.id ?? ''}`" size="560px">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <el-descriptions :column="2" border size="small" class="detail-meta">
            <el-descriptions-item label="触发方式">{{ triggerLabel(detail.trigger) }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ statusLabel(detail.status) }}</el-descriptions-item>
            <el-descriptions-item label="文件" :span="2">{{ detail.filePath ?? detail.findings?.[0]?.filePath ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="分支">{{ detail.branch ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="commit">{{ detail.commit ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="模型">{{ detail.modelId ?? '-' }}</el-descriptions-item>
            <el-descriptions-item label="耗时">{{ detail.usage?.durationMs ? `${(detail.usage.durationMs / 1000).toFixed(1)}s` : '-' }}</el-descriptions-item>
          </el-descriptions>

          <div v-if="detail.summary" class="summary">{{ detail.summary }}</div>

          <div v-if="detail.findings?.length" class="findings">
            <div v-for="(f, i) in detail.findings" :key="i" class="finding">
              <div class="finding-head">
                <el-tag size="small" :type="SEVERITY_TAG_TYPE[f.severity]">{{ SEVERITY_LABEL[f.severity] }}</el-tag>
                <el-tag size="small" type="info">{{ CATEGORY_LABEL[f.category] ?? f.category }}</el-tag>
                <span class="finding-title">{{ f.title }}</span>
              </div>
              <div class="finding-loc">{{ f.filePath }}:{{ f.startLine }}{{ f.endLine > f.startLine ? `-${f.endLine}` : '' }}</div>
              <div class="finding-msg">{{ f.message }}</div>
              <div v-if="f.suggestion" class="finding-suggestion"><b>建议：</b>{{ f.suggestion }}</div>
              <div class="finding-source">来源 Agent：{{ f.agentSource }}</div>
            </div>
          </div>
          <el-empty v-else-if="detail.status === 'DONE'" description="未发现问题" :image-size="80" />
          <el-empty v-else-if="detail.status === 'FAILED'" description="任务失败" :image-size="80" />
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { Refresh, Search } from '@element-plus/icons-vue';
import { fetchReviewDetail, fetchReviewHistory } from '@/api/review';
import {
  CATEGORY_LABEL,
  SEVERITY_LABEL,
  SEVERITY_TAG_TYPE,
  TRIGGER_LABEL,
  type ReviewTask,
  type ReviewTrigger,
} from '@/types/contracts';

const loading = ref(false);
const list = ref<ReviewTask[]>([]);
const filters = reactive<{ trigger: ReviewTrigger | ''; status: string }>({ trigger: '', status: '' });
const pagination = reactive({ page: 1, pageSize: 20, total: 0 });

const drawerVisible = ref(false);
const detailLoading = ref(false);
const detail = ref<ReviewTask | null>(null);

function statusLabel(status: string): string {
  // 与后端 ReviewStatus 枚举全量对齐（B 端状态机：QUEUED→…→DONE/ERROR，扫描终态 FAILED）
  const map: Record<string, string> = {
    QUEUED: '排队中',
    CONTEXT_BUILD: '构建上下文',
    RAG_RETRIEVE: '检索知识',
    AGENT_REASONING: '模型推理',
    REVIEW_GENERATE: '生成报告',
    ANALYZING: '分析中',
    REPORTING: '生成报告',
    DONE: '已完成',
    ERROR: '失败',
    FAILED: '失败',
  };
  return map[status] ?? status;
}

function triggerLabel(trigger: ReviewTrigger): string {
  return TRIGGER_LABEL[trigger] ?? trigger;
}

function statusTagType(status: string): 'success' | 'warning' | 'primary' | 'danger' | 'info' {
  const map: Record<string, 'success' | 'warning' | 'primary' | 'danger' | 'info'> = {
    QUEUED: 'info',
    CONTEXT_BUILD: 'primary',
    RAG_RETRIEVE: 'primary',
    AGENT_REASONING: 'warning',
    REVIEW_GENERATE: 'warning',
    ANALYZING: 'warning',
    REPORTING: 'warning',
    DONE: 'success',
    ERROR: 'danger',
    FAILED: 'danger',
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

async function reload() {
  loading.value = true;
  try {
    const page = await fetchReviewHistory({
      page: pagination.page,
      pageSize: pagination.pageSize,
      trigger: filters.trigger,
      status: filters.status,
    });
    list.value = page.list ?? [];
    pagination.total = page.total ?? 0;
  } catch {
    // 错误提示已由拦截器统一弹出
  } finally {
    loading.value = false;
  }
}

function resetFilters() {
  filters.trigger = '';
  filters.status = '';
  pagination.page = 1;
  void reload();
}

async function openDetail(row: ReviewTask) {
  drawerVisible.value = true;
  detailLoading.value = true;
  detail.value = null;
  try {
    detail.value = await fetchReviewDetail(row.id);
  } catch {
    // 拉取详情失败时用列表行兜底展示
    detail.value = row;
  } finally {
    detailLoading.value = false;
  }
}

onMounted(() => {
  void reload();
});
</script>

<style scoped>
.filters {
  margin-bottom: 8px;
}
.pagination {
  margin-top: 14px;
  justify-content: flex-end;
}
.detail-meta {
  margin-bottom: 12px;
}
.summary {
  background: #f4f4f5;
  border-radius: 4px;
  padding: 8px 12px;
  font-size: 13px;
  margin-bottom: 12px;
}
.findings {
  display: flex;
  flex-direction: column;
  gap: 10px;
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
  color: #303133;
}
.finding-suggestion {
  font-size: 13px;
  color: #476582;
  background: #f0f6ff;
  border-radius: 4px;
  padding: 6px 8px;
  margin-top: 6px;
}
.finding-source {
  font-size: 12px;
  color: #c0c4cc;
  margin-top: 4px;
}
</style>
