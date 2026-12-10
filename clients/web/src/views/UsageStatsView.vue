<template>
  <div>
    <!-- 汇总卡片 -->
    <div class="summary-cards">
      <el-card class="page-card summary-card">
        <div class="summary-label">总调用次数</div>
        <div class="summary-value">{{ summary?.totalRequests ?? 0 }}</div>
      </el-card>
      <el-card class="page-card summary-card">
        <div class="summary-label">总 token 消耗</div>
        <div class="summary-value">{{ formatNumber(summary?.totalTokens ?? 0) }}</div>
      </el-card>
      <el-card class="page-card summary-card">
        <div class="summary-label">总费用（元）</div>
        <div class="summary-value">¥{{ (summary?.totalCost ?? 0).toFixed(2) }}</div>
      </el-card>
    </div>

    <!-- 按日趋势（A2-6）：调用次数 / token / 费用 -->
    <el-card class="page-card chart-card">
      <template #header>
        <div class="chart-header">
          <span>按日趋势</span>
          <el-radio-group v-model="dailyMetric" size="small">
            <el-radio-button value="requests">调用次数</el-radio-button>
            <el-radio-button value="tokens">Token</el-radio-button>
            <el-radio-button value="cost">费用</el-radio-button>
          </el-radio-group>
        </div>
      </template>
      <div ref="dailyChartRef" class="chart" />
    </el-card>

    <!-- 按模型聚合（A2-6） -->
    <el-card class="page-card chart-card">
      <template #header>
        <div class="chart-header"><span>按模型聚合</span></div>
      </template>
      <div ref="modelChartRef" class="chart chart-sm" />
      <el-table :data="summary?.byModel ?? []" size="small" stripe class="model-table">
        <el-table-column prop="modelId" label="模型" min-width="140" />
        <el-table-column prop="requests" label="调用次数" width="110" align="right" />
        <el-table-column label="Token" width="120" align="right">
          <template #default="{ row }">{{ formatNumber(row.tokens) }}</template>
        </el-table-column>
        <el-table-column label="费用（元）" width="110" align="right">
          <template #default="{ row }">¥{{ Number(row.cost).toFixed(2) }}</template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue';
import * as echarts from 'echarts';
import { fetchUsageSummary } from '@/api/usage';
import type { UsageSummary } from '@/types/contracts';

const summary = ref<UsageSummary | null>(null);
const dailyMetric = ref<'requests' | 'tokens' | 'cost'>('requests');
const dailyChartRef = ref<HTMLElement>();
const modelChartRef = ref<HTMLElement>();
let dailyChart: echarts.ECharts | undefined;
let modelChart: echarts.ECharts | undefined;
let resizeHandler: (() => void) | undefined;

function formatNumber(n: number): string {
  if (n >= 10000) {
    return `${(n / 10000).toFixed(1)}w`;
  }
  return String(n);
}

function renderDailyChart() {
  if (!dailyChartRef.value || !summary.value) {
    return;
  }
  if (!dailyChart) {
    dailyChart = echarts.init(dailyChartRef.value);
  }
  const daily = summary.value.daily ?? [];
  const names: Record<string, string> = { requests: '调用次数', tokens: 'Token', cost: '费用（元）' };
  dailyChart.setOption({
    tooltip: { trigger: 'axis' },
    grid: { left: 50, right: 20, top: 30, bottom: 30 },
    xAxis: { type: 'category', data: daily.map((d) => d.date) },
    yAxis: { type: 'value' },
    series: [
      {
        name: names[dailyMetric.value],
        type: 'line',
        smooth: true,
        areaStyle: { opacity: 0.15 },
        data: daily.map((d) => d[dailyMetric.value]),
      },
    ],
  });
}

function renderModelChart() {
  if (!modelChartRef.value || !summary.value) {
    return;
  }
  if (!modelChart) {
    modelChart = echarts.init(modelChartRef.value);
  }
  const byModel = summary.value.byModel ?? [];
  modelChart.setOption({
    tooltip: { trigger: 'item', formatter: '{b}: {c} 次 ({d}%)' },
    legend: { bottom: 0 },
    series: [
      {
        type: 'pie',
        radius: ['35%', '62%'],
        center: ['50%', '45%'],
        data: byModel.map((m) => ({ name: m.modelId ?? '未知模型', value: m.requests })),
      },
    ],
  });
}

async function load() {
  try {
    summary.value = await fetchUsageSummary();
    renderDailyChart();
    renderModelChart();
  } catch {
    // 错误提示已由拦截器统一弹出
  }
}

watch(dailyMetric, () => {
  renderDailyChart();
});

onMounted(() => {
  void load();
  resizeHandler = () => {
    dailyChart?.resize();
    modelChart?.resize();
  };
  window.addEventListener('resize', resizeHandler);
});

onBeforeUnmount(() => {
  if (resizeHandler) {
    window.removeEventListener('resize', resizeHandler);
  }
  dailyChart?.dispose();
  modelChart?.dispose();
});
</script>

<style scoped>
.summary-cards {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 12px;
  margin-bottom: 12px;
}
.summary-card {
  text-align: center;
}
.summary-label {
  color: #909399;
  font-size: 13px;
}
.summary-value {
  font-size: 26px;
  font-weight: 700;
  margin-top: 6px;
}
.chart-card {
  margin-bottom: 12px;
}
.chart-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.chart {
  height: 300px;
}
.chart-sm {
  height: 260px;
}
.model-table {
  margin-top: 12px;
}
</style>
