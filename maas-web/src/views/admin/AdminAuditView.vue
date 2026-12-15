<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AdminAuditView 审计日志。
 */
import { computed, onMounted, ref } from 'vue'
import { DataTable, ErrorState, PaginationBar, SearchInput } from '@/components/common'
import { listAuditLogs, type AdminAuditLog } from '@/api/admin'
import { usePageSize } from '@/composables/usePageSize'
import { useLocale } from '@/composables/useLocale'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'

const { formatDate } = useLocale()
const rows = ref<AdminAuditLog[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('admin.audit', 10)
const action = ref('')
const resource = ref('')
const loading = ref(false)
const failed = ref(false)

const columns: ColumnDef<AdminAuditLog>[] = [
  { key: 'createdAt', label: tt('admin.audit.time', '时间'), width: 180, formatter: (v) => formatDate(v as string) },
  { key: 'username', label: tt('admin.audit.operator', '操作者'), width: 140 },
  { key: 'action', label: tt('admin.audit.action', '动作'), width: 130 },
  { key: 'resource', label: tt('admin.audit.resource', '资源'), width: 120 },
  { key: 'resourceId', label: 'ID', width: 200 },
  { key: 'ip', label: 'IP', width: 140 }
]

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    const res = await listAuditLogs({
      page: page.value, size: size.value,
      action: action.value || undefined, resource: resource.value || undefined
    })
    rows.value = res.items
    total.value = res.total
    failed.value = false
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

const hasRows = computed(() => rows.value.length > 0)
onMounted(fetchList)
</script>

<template>
  <div>
    <div class="toolbar">
      <SearchInput v-model="action" :placeholder="tt('admin.audit.action', '动作')" @update:model-value="() => { page = 1; fetchList() }" />
      <SearchInput v-model="resource" :placeholder="tt('admin.audit.resource', '资源')" @update:model-value="() => { page = 1; fetchList() }" />
    </div>
    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="fetchList()" />
    <template v-else>
      <DataTable :columns="columns" :rows="rows" :loading="loading" :empty-title="tt('admin.nav.audit', '审计日志')" />
      <PaginationBar v-if="hasRows" :total="total" :page="page" :size="size" @update:page="(p) => { page = p; fetchList() }" @update:size="(s) => { size = s; page = 1; fetchList() }" />
    </template>
  </div>
</template>

<style scoped>
.toolbar { display: flex; gap: var(--space-2); margin-bottom: var(--space-3); }
</style>
