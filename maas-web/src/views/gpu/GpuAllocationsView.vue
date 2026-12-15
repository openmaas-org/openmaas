<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * GpuAllocationsView GPU 任务级视图（M1 只读）
 *
 * 列：运行时类型 / 任务 / 节点·卡 / 显存(实际/限额) / 优先级 / 状态 / 空闲 / 创建时间。
 */
import { computed, ref } from 'vue'
import { PhArrowLineDown, PhArrowsClockwise } from '@phosphor-icons/vue'
import { PageHeader, DataTable, PaginationBar, FilterDropdown, ErrorState, ConfirmDialog, RefreshControl } from '@/components/common'
import { listGpuAllocations, releaseGpuAllocation, type GpuAllocation } from '@/api/gpu'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { usePageSize } from '@/composables/usePageSize'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'

const { formatBytes, formatDate } = useLocale()
const toast = useToast()
const confirmVisible = ref(false)
const confirmRow = ref<GpuAllocation | null>(null)

const rows = ref<GpuAllocation[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('gpuallocations', 10)
const loading = ref(false)
const failed = ref(false)
const status = ref<string | number | null>(null)
const runtimeType = ref<string | number | null>(null)

const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('gpu.status.running', '运行中'), value: 'running' },
  { label: tt('gpu.status.released', '已释放'), value: 'released' }
]
const runtimeOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('gpu.runtimeType.model-trainer', '训练'), value: 'model-trainer' },
  { label: tt('gpu.runtimeType.inference-worker', '推理'), value: 'inference-worker' },
  { label: tt('gpu.runtimeType.model-server', '模型服务'), value: 'model-server' }
]

const columns: ColumnDef<GpuAllocation>[] = [
  { key: 'runtimeType', label: tt('gpu.runtimeTypeLabel', '运行时'), width: 120, formatter: (v) => tt(`gpu.runtimeType.${v}`, String(v || '—')) },
  { key: 'taskId', label: tt('gpu.task', '任务'), width: 190 },
  { key: 'nodeId', label: tt('gpu.node', '节点'), width: 140 },
  { key: 'deviceIndexes', label: tt('gpu.device', 'GPU'), width: 90, align: 'center', formatter: (v) => (Array.isArray(v) ? v.join(',') : '—') },
  { key: 'vramUsedBytes', label: tt('gpu.vramUsed', '已用显存'), width: 130, align: 'right', formatter: (v) => formatBytes(Number(v)) },
  { key: 'priority', label: tt('gpu.priority', '优先级'), width: 100, align: 'center' },
  { key: 'status', label: tt('common.status', '状态'), width: 110, align: 'center' },
  { key: 'reason', label: tt('gpu.reason', '原因'), width: 130, formatter: (v) => (v ? tt(`gpu.releaseReason.${v}`, String(v)) : '—') },
  { key: 'idleSince', label: tt('gpu.idleFor', '空闲'), width: 110, align: 'center', formatter: (v) => idleText(v as string) },
  { key: 'createdAt', label: tt('gpu.createdAt', '创建时间'), width: 140, align: 'center', formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 120, fixed: 'right', align: 'right' }
]

/** ISO 时间 → `YYYY-MM-DD HH:MM:SS`（去毫秒与时区）。 */
function shortDateTime(iso?: string): string {
  if (!iso) return '—'
  const d = new Date(iso)
  const p = (n: number): string => String(n).padStart(2, '0')
  if (Number.isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 19)
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}
function resetFilter(): void { status.value = null; runtimeType.value = null; page.value = 1; void fetchList() }

/** GPU 分配列表统一封装（SWR 缓存 + 竞态取消 + 加载态计数）。 */
const gpuList = useResourceList<GpuAllocation>({
  namespace: 'gpuAllocations:v1',
  keyParts: () => `${page.value}|${size.value}|${status.value}|${runtimeType.value}`,
  fetch: async () => {
    failed.value = false
    const res = await listGpuAllocations({
      page: page.value,
      size: size.value,
      status: status.value ? String(status.value) : undefined,
      runtimeType: runtimeType.value ? String(runtimeType.value) : undefined
    })
    return { items: res.items, total: res.total }
  },
  apply: (items, totalCount) => {
    rows.value = items
    total.value = totalCount
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => {
    loading.value = value
  },
  onError: () => {
    failed.value = true
  }
})

/** 拉取数据（silent=后台静默；manual=手动刷新显示加载态）。 */
async function fetchList(silent = false, manual = false): Promise<void> {
  await gpuList.refresh(silent, manual)
}

function onFilter(): void {
  page.value = 1
  void fetchList()
}
function onPage(p: number): void {
  page.value = p
  void fetchList()
}

const auto = useAutoRefresh({ key: 'gpuallocations', fetch: (silent, manual) => fetchList(silent, manual), defaultInterval: 10 })

const hasRows = computed(() => rows.value.length > 0)
function canRelease(row: GpuAllocation): boolean {
  return row.status === 'running' && (row.runtimeType === 'inference-worker' || row.runtimeType === 'model-server')
}
function askRelease(row: GpuAllocation): void {
  confirmRow.value = row
  confirmVisible.value = true
}
async function doRelease(): Promise<void> {
  const row = confirmRow.value
  confirmVisible.value = false
  if (!row) return
  try {
    await releaseGpuAllocation(row.id)
    toast.success(tt('gpu.action.releaseSuccess', '显存已释放'))
    await fetchList()
  } catch (e) {
    if (row.runtimeType === 'model-trainer') {
      toast.error(tt('gpu.action.releaseTrainingHint', '训练任务暂不支持释放，请在训练详情页暂停'))
    } else {
      toast.error(`${tt('gpu.action.releaseFail', '释放失败')}: ${(e as Error).message}`)
    }
  }
}
function idleText(iso?: string): string {
  if (!iso) return '—'
  const secs = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 1000))
  if (secs < 60) return `${secs}s`
  if (secs < 3600) return `${Math.round(secs / 60)}m`
  return `${Math.round(secs / 3600)}h`
}
function onSize(s: number): void {
  size.value = s
  page.value = 1
  void fetchList()
}
</script>

<template>
  <div>
    <PageHeader :title="tt('gpu.allocations', 'GPU 任务分配')" :subtitle="tt('gpu.allocationsSubtitle', '任务级显存占用与空闲（只读）')">
      <template #actions>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <div class="toolbar">
      <FilterDropdown v-model="runtimeType" :options="runtimeOptions" :label="tt('gpu.runtimeTypeLabel', '运行时')" @update:model-value="onFilter" />
      <FilterDropdown v-model="status" :options="statusOptions" :label="tt('common.status', '状态')" @update:model-value="onFilter" />
      <span class="toolbar-sep" aria-hidden="true"></span>
      <button class="btn" type="button" @click="resetFilter"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
    </div>

    <ErrorState v-if="failed && !loading" :message="tt('gpu.loadFailed', '数据加载失败')" @retry="fetchList()" />
    <template v-else>
      <DataTable
        :columns="columns"
        :rows="rows"
        :loading="loading"
        :empty-title="tt('gpu.noAllocations', '暂无 GPU 分配记录')"
        :empty-description="tt('gpu.noAllocationsDesc', '运行时上报后可见')"
      >
        <template #cell-status="{ value }">
          <span class="badge" :class="`badge--${value}`">{{ tt(`gpu.status.${value}`, String(value)) }}</span>
        </template>
        <template #cell-createdAt="{ row }">
          <span class="cell-time">{{ shortDateTime(row.createdAt) }}</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button v-if="canRelease(row)" class="link link--danger" type="button" @click.stop="askRelease(row)"><PhArrowLineDown :size="14" /> {{ tt('gpu.action.release', '释放显存') }}</button>
          </div>
        </template>
      </DataTable>
      <PaginationBar
        v-if="hasRows"
        :total="total"
        :page="page"
        :size="size"
        @update:page="onPage"
        @update:size="onSize"
      />
    </template>
    <ConfirmDialog
      v-model:visible="confirmVisible"
      :title="tt('gpu.action.releaseConfirm', '确认释放显存')"
      :message="tt('gpu.action.releaseContent', '将卸载 {runtimeType} 任务 \'{taskId}\' 占用的显存，该任务将进入 cold 状态。确定继续？', { runtimeType: confirmRow?.runtimeType || '', taskId: confirmRow?.taskId || '' })"
      :confirm-text="tt('gpu.action.confirm', '释放')"
      :cancel-text="tt('gpu.action.cancel', '取消')"
      :danger="true"
      @confirm="doRelease"
    />
  </div>
</template>

<style scoped>
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}
.toolbar-sep { width: 1px; height: 18px; background: var(--border); }
.cell-time { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.row-actions { display: inline-flex; align-items: center; justify-content: flex-end; gap: var(--space-2); }
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); }
.row-actions .link svg { width: 13px; height: 13px; }
:deep(.data-table__table tbody td) { font-size: 13px; }
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
.badge {
  padding: 1px 8px;
  border-radius: 999px;
  font-size: var(--fs-caption);
  border: 1px solid var(--border);
}
.badge--running {
  color: var(--color-primary);
  border-color: var(--color-primary);
}
.badge--released {
  color: var(--text-tertiary);
}
</style>
