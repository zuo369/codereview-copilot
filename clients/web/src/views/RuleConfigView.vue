<template>
  <div class="page-card">
    <!-- 工具栏 -->
    <div class="toolbar">
      <el-button type="primary" :icon="Plus" @click="openCreate">新建规则</el-button>
      <el-button :icon="Refresh" @click="load">刷新</el-button>
    </div>

    <el-table v-loading="loading" :data="rules" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="name" label="规则名称" min-width="180" show-overflow-tooltip />
      <el-table-column prop="description" label="说明" min-width="220" show-overflow-tooltip />
      <el-table-column label="严重级别" width="120">
        <template #default="{ row }">
          <el-tag size="small" :type="severityTagType(row.severity)">{{ severityLabel(row.severity) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="启用" width="90">
        <template #default="{ row }">
          <el-switch
            :model-value="row.enabled"
            @change="(val: string | number | boolean) => onToggle(row, Boolean(val))"
          />
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="onDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 新建 / 编辑对话框（A2-5） -->
    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑规则' : '新建规则'" width="520px">
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="90px">
        <el-form-item label="规则名称" prop="name">
          <el-input v-model="form.name" placeholder="例如：禁止使用 console.log" maxlength="64" />
        </el-form-item>
        <el-form-item label="严重级别" prop="severity">
          <el-select v-model="form.severity" style="width: 100%">
            <el-option v-for="(label, value) in SEVERITY_LABEL" :key="value" :label="`${label}（${value}）`" :value="value" />
          </el-select>
        </el-form-item>
        <el-form-item label="说明" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="2" placeholder="规则用途说明（可选）" />
        </el-form-item>
        <el-form-item label="提示词片段" prop="promptFragment">
          <el-input
            v-model="form.promptFragment"
            type="textarea"
            :rows="3"
            placeholder="注入评审 Agent 提示词的规则描述（可选）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus';
import { Plus, Refresh } from '@element-plus/icons-vue';
import { createRule, deleteRule, fetchRules, updateRule } from '@/api/rule';
import { SEVERITY_LABEL, SEVERITY_TAG_TYPE, type ReviewRule, type Severity } from '@/types/contracts';

const loading = ref(false);
const saving = ref(false);
const rules = ref<ReviewRule[]>([]);

const dialogVisible = ref(false);
const editingId = ref<number | null>(null);
const formRef = ref<FormInstance>();
const form = reactive<{ name: string; severity: Severity; description: string; promptFragment: string }>({
  name: '',
  severity: 'INFO',
  description: '',
  promptFragment: '',
});

const formRules: FormRules = {
  name: [
    { required: true, message: '请输入规则名称', trigger: 'blur' },
    { max: 64, message: '名称不超过 64 个字符', trigger: 'blur' },
  ],
  severity: [{ required: true, message: '请选择严重级别', trigger: 'change' }],
};

function severityLabel(severity: Severity): string {
  return SEVERITY_LABEL[severity] ?? severity;
}

function severityTagType(severity: Severity): 'danger' | 'warning' | 'primary' | 'info' {
  return SEVERITY_TAG_TYPE[severity] ?? 'info';
}

async function load() {
  loading.value = true;
  try {
    const page = await fetchRules();
    rules.value = page.list ?? [];
  } catch {
    // 错误提示已由拦截器统一弹出
  } finally {
    loading.value = false;
  }
}

function openCreate() {
  editingId.value = null;
  form.name = '';
  form.severity = 'INFO';
  form.description = '';
  form.promptFragment = '';
  dialogVisible.value = true;
}

function openEdit(row: ReviewRule) {
  editingId.value = row.id;
  form.name = row.name;
  form.severity = row.severity;
  form.description = row.description ?? '';
  form.promptFragment = row.promptFragment ?? '';
  dialogVisible.value = true;
}

async function onToggle(row: ReviewRule, enabled: boolean) {
  try {
    await updateRule(row.id, { enabled });
    row.enabled = enabled;
    ElMessage.success(enabled ? '规则已启用' : '规则已禁用');
  } catch {
    // 错误提示已由拦截器统一弹出
  }
}

async function onSave() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) {
    return;
  }
  saving.value = true;
  try {
    const payload = {
      name: form.name,
      severity: form.severity,
      description: form.description,
      promptFragment: form.promptFragment,
    };
    if (editingId.value) {
      await updateRule(editingId.value, payload);
      ElMessage.success('规则已更新');
    } else {
      await createRule({ ...payload, enabled: true });
      ElMessage.success('规则已创建');
    }
    dialogVisible.value = false;
    await load();
  } catch {
    // 错误提示已由拦截器统一弹出
  } finally {
    saving.value = false;
  }
}

async function onDelete(row: ReviewRule) {
  await ElMessageBox.confirm(`确定删除规则「${row.name}」吗？`, '提示', { type: 'warning' });
  try {
    await deleteRule(row.id);
    ElMessage.success('规则已删除');
    await load();
  } catch {
    // 错误提示已由拦截器统一弹出
  }
}

onMounted(() => {
  void load();
});
</script>

<style scoped>
.toolbar {
  margin-bottom: 14px;
}
</style>
