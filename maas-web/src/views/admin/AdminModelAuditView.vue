<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 模型体验审计：Chat/ImageGen 全生命周期调用记录。 */
import { computed, onMounted, ref } from 'vue'
import {
  DataTable, ErrorState, FilterDropdown, Modal, PaginationBar, SearchInput
} from '@/components/common'
import { listAuditLogs, type AdminAuditLog } from '@/api/admin'
import { usePageSize } from '@/composables/usePageSize'
import { useLocale } from '@/composables/useLocale'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'

const { formatDate } = useLocale()
const rows = ref<AdminAuditLog[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('admin.modelAudit', 20)
const action = ref<string | number | null>(null)
const resourceId = ref('')
const loading = ref(false)
const failed = ref(false)
const detail = ref<AdminAuditLog | null>(null)

const actionOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('admin.modelAudit.chatStart', '对话开始'), value: 'chat.start' },
  { label: tt('admin.modelAudit.chatComplete', '对话完成'), value: 'chat.complete' },
  { label: tt('admin.modelAudit.chatFail', '对话失败'), value: 'chat.fail' },
  { label: tt('admin.modelAudit.chatCancel', '对话取消'), value: 'chat.cancel' },
  { label: tt('admin.modelAudit.imageCreate', '生图提交'), value: 'imagegen.create' },
  { label: tt('admin.modelAudit.imageComplete', '生图完成'), value: 'imagegen.complete' },
  { label: tt('admin.modelAudit.imageFail', '生图失败'), value: 'imagegen.fail' },
  { label: tt('admin.modelAudit.imageCancel', '生图取消'), value: 'imagegen.cancel' }
]

const columns: ColumnDef<AdminAuditLog>[] = [
  { key: 'createdAt', label: tt('admin.audit.time', '时间'), width: 180, formatter: (v) => formatDate(v as string) },
  { key: 'username', label: tt('admin.audit.operator', '操作者'), width: 120 },
  { key: 'action', label: tt('admin.audit.action', '动作'), width: 130, formatter: (v) => actionLabel(String(v)) },
  { key: 'resourceId', label: 'ID', width: 190 },
  { key: 'summary', label: tt('admin.modelAudit.summary', '结果'), width: 220, formatter: (_v, row) => summary(row) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 90, align: 'right' }
]

/** 动作展示名。 */
function actionLabel(value: string): string {
  return actionOptions.find((option) => option.value === value)?.label || value
}

/** 从 detailJson 提取安全摘要。 */
function detailOf(row: AdminAuditLog): Record<string, unknown> {
  if (!row.detailJson) return {}
  try {
    const parsed = JSON.parse(row.detailJson)
    return parsed && typeof parsed === 'object' ? parsed as Record<string, unknown> : {}
  } catch {
    return {}
  }
}

/** 结果摘要。 */
function summary(row: AdminAuditLog): string {
  const data = detailOf(row)
  const parts: string[] = []
  if (data.status) parts.push(String(data.status))
  if (data.tokens != null) parts.push(`tokens=${data.tokens}`)
  if (data.promptTokens != null || data.completionTokens != null) {
    parts.push(`tokens=${Number(data.promptTokens || 0) + Number(data.completionTokens || 0)}`)
  }
  if (data.durationSeconds != null) parts.push(`${data.durationSeconds}s`)
  if (data.width && data.height) parts.push(`${data.width}x${data.height}`)
  return parts.join(' · ') || '—'
}

/** 详情 JSON 格式化。 */
const prettyDetail = computed(() => {
  if (!detail.value?.detailJson) return '{}'
  try {
    return JSON.stringify(JSON.parse(detail.value.detailJson), null, 2)
  } catch {
    return detail.value.detailJson
  }
})

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    const res = await listAuditLogs({
      page: page.value,
      size: size.value,
      action: typeof action.value === 'string' ? action.value : undefined,
      resource: 'model-service'
    })
    rows.value = res.items.filter((row) => !resourceId.value
      || String(row.resourceId || '').includes(resourceId.value.trim()))
    total.value = resourceId.value ? rows.value.length : res.total
    failed.value = false
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function onFilter(): void {
  page.value = 1
  void fetchList()
}

onMounted(fetchList)
</script>

<template>
  <div>
    <div class="toolbar">
      <FilterDropdown v-model="action" :options="actionOptions" :label="tt('admin.audit.action', '动作')" @update:model-value="onFilter" />
      <SearchInput v-model="resourceId" :placeholder="tt('admin.modelAudit.resourceId', '服务/任务 ID')" @update:model-value="onFilter" />
    </div>
    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="fetchList()" />
    <template v-else>
      <DataTable :columns="columns" :rows="rows" :loading="loading"
        :empty-title="tt('admin.modelAudit.empty', '暂无模型体验审计')">
        <template #cell-actions="{ row }">
          <button class="link" type="button" @click="detail = row">{{ tt('common.detail', '详情') }}</button>
        </template>
      </DataTable>
      <PaginationBar v-if="!resourceId && total > 0" :total="total" :page="page" :size="size"
        @update:page="(p) => { page = p; fetchList() }"
        @update:size="(s) => { size = s; page = 1; fetchList() }" />
    </template>

    <Modal :visible="!!detail" :title="tt('admin.modelAudit.detailTitle', '体验审计详情')" size="lg"
      @close="detail = null">
      <pre class="detail-json">{{ prettyDetail }}</pre>
    </Modal>
  </div>
</template>

<style scoped>
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); margin-bottom: var(--space-3); }
.detail-json { margin: 0; max-height: 60vh; overflow: auto; padding: var(--space-3); background: var(--bg-subtle); border: 1px solid var(--border); border-radius: var(--radius-md); font-size: var(--fs-small); font-family: var(--font-mono); white-space: pre-wrap; word-break: break-all; }
</style>
