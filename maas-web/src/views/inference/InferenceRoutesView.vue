<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * Canary 灰度路由列表：stable/canary endpoint、权重、状态与事件入口。
 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowsClockwise, PhArrowsLeftRight, PhEye, PhPlus, PhRocket } from '@phosphor-icons/vue'
import {
  DataTable,
  ErrorState,
  PageHeader,
  RefreshControl,
  StatCard,
  StatusTag
} from '@/components/common'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { listInferences } from '@/api/inference'
import { listInferenceRoutes } from '@/api/inferenceRoutes'
import type { InferenceRoute } from '@/api/inferenceRoutes'
import type { InferenceInstance } from '@/api/types'
import type { ColumnDef } from '@/types/ui'
import { cachedLookup } from '@/utils/lookupCache'
import { tt } from '@/utils/i18nText'
import InferenceRouteCreateDialog from './InferenceRouteCreateDialog.vue'

const router = useRouter()
const toast = useToast()
const { formatDate } = useLocale()

const rows = ref<InferenceRoute[]>([])
const endpoints = ref<InferenceInstance[]>([])
const loading = ref(false)
const failed = ref(false)
const createVisible = ref(false)

const total = computed(() => rows.value.length)
const canaryCount = computed(() => rows.value.filter((r) => r.status === 'canary').length)
const productionCount = computed(() => rows.value.filter((r) => r.status === 'production').length)
const rolledBackCount = computed(() => rows.value.filter((r) => r.status === 'rolled_back').length)

const columns: ColumnDef<InferenceRoute>[] = [
  { key: 'name', label: tt('inferenceRoute.name', '路由名称'), width: 220, fixed: 'left' },
  { key: 'stableEndpointId', label: 'stable', width: 210, formatter: (v) => endpointLabel(String(v)) },
  { key: 'canaryEndpointId', label: 'canary', width: 210, formatter: (v) => endpointLabel(String(v)) },
  { key: 'canaryWeight', label: tt('inferenceRoute.weight', '灰度权重'), width: 150, align: 'center' },
  { key: 'status', label: tt('common.status', '状态'), width: 110, align: 'center' },
  { key: 'updatedAt', label: tt('inferenceRoute.updatedAt', '更新时间'), width: 150, align: 'center', formatter: (v) => formatDate(v as string) },
  { key: 'actions', label: tt('common.actions', '操作'), width: 150, fixed: 'right', align: 'right' }
]

/** endpoint ID → 可读名称。 */
function endpointLabel(id: string): string {
  const endpoint = endpoints.value.find((e) => String(e.id) === id)
  return endpoint ? endpoint.name : id
}

/** endpoint 状态。 */
function endpointStatus(id: string): string {
  return endpoints.value.find((e) => String(e.id) === id)?.status || ''
}

let lastSilent = false

const routeList = useResourceList<InferenceRoute>({
  namespace: 'inferenceRoutes:v1',
  keyParts: () => 'all',
  fetch: async () => {
    failed.value = false
    const items = await listInferenceRoutes()
    return { items, total: items.length }
  },
  apply: (items, totalCount, silent) => {
    rows.value = items
    if (!silent && totalCount === 0) rows.value = []
  },
  hasRows: () => rows.value.length > 0,
  setLoading: (value) => { loading.value = value },
  onError: (e) => {
    if (lastSilent) {
      if (import.meta.env.DEV) console.warn('[Polling] routes fetch failed:', e)
    } else {
      failed.value = true
      toast.error((e as Error).message)
    }
  }
})

/** 拉取路由列表。 */
async function fetchList(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await routeList.refresh(silent, manual)
}

/** 加载 endpoint 名称（缓存 60s）。 */
async function loadEndpoints(): Promise<void> {
  try {
    endpoints.value = await cachedLookup('options:inferences', 60_000, async () => {
      const page = await listInferences({ page: 1, size: 200 })
      return page.items
    })
  } catch {
    /* endpoint 名称加载失败不影响路由列表 */
  }
}

const auto = useAutoRefresh({
  key: 'inferenceRoutes',
  fetch: (silent, manual) => fetchList(silent, manual),
  defaultInterval: 15
})

onMounted(() => { void loadEndpoints() })

/** 打开详情。 */
function openDetail(row: InferenceRoute): void {
  void router.push(`/inference/canary/${row.id}`)
}

/** 创建成功。 */
function onCreated(): void {
  createVisible.value = false
  void loadEndpoints()
  void fetchList(false, true)
}
</script>

<template>
  <div>
    <PageHeader
      :title="tt('inferenceRoute.title', 'Canary 灰度发布')"
      :subtitle="tt('inferenceRoute.subtitle', '按会话粘性切分 stable/canary 流量，支持自动回滚与质量抽样')"
      :breadcrumb="[{ label: tt('nav.inference', '推理服务'), to: '/inference' }, { label: tt('inferenceRoute.title', 'Canary 灰度发布') }]"
    >
      <template #actions>
        <button class="btn btn--primary" type="button" @click="createVisible = true">
          <PhPlus :size="16" weight="bold" />
          {{ tt('inferenceRoute.create', '创建灰度路由') }}
        </button>
        <button class="btn" type="button" @click="router.push('/inference')">
          <PhRocket :size="15" /> {{ tt('inferenceRoute.backToInference', '推理实例') }}
        </button>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value"
          :last-at="auto.lastAt.value" :loading="loading"
          @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)"
          @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <section class="stats">
      <StatCard :label="tt('inferenceRoute.total', '路由总数')" :value="total" :icon="PhArrowsLeftRight" />
      <StatCard :label="tt('inferenceRoute.canary', '灰度中')" :value="canaryCount" :icon="PhArrowsLeftRight" />
      <StatCard :label="tt('inferenceRoute.production', '全量')" :value="productionCount" :icon="PhRocket" />
      <StatCard :label="tt('inferenceRoute.rolledBack', '已回滚')" :value="rolledBackCount" :icon="PhArrowsClockwise" />
    </section>

    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')"
      @retry="() => fetchList()" />

    <template v-else>
      <DataTable
        :columns="columns"
        :rows="rows"
        :loading="loading"
        :empty-title="tt('inferenceRoute.emptyTitle', '暂无灰度路由')"
        :empty-description="tt('inferenceRoute.emptyDesc', '创建路由后可按权重逐步放量')"
        :empty-action-text="tt('inferenceRoute.create', '创建灰度路由')"
        @empty-action="createVisible = true"
      >
        <template #cell-name="{ value, row }">
          <button class="link-text" type="button" @click="openDetail(row)">{{ value }}</button>
        </template>
        <template #cell-stableEndpointId="{ value }">
          <span class="endpoint-cell">
            <span class="endpoint-name">{{ endpointLabel(String(value)) }}</span>
            <StatusTag v-if="endpointStatus(String(value))" :status="endpointStatus(String(value))" type="inference" />
          </span>
        </template>
        <template #cell-canaryEndpointId="{ value }">
          <span class="endpoint-cell">
            <span class="endpoint-name">{{ endpointLabel(String(value)) }}</span>
            <StatusTag v-if="endpointStatus(String(value))" :status="endpointStatus(String(value))" type="inference" />
          </span>
        </template>
        <template #cell-canaryWeight="{ value }">
          <span class="weight-cell">
            <span class="weight-bar"><span class="weight-fill" :style="{ width: `${value}%` }" /></span>
            <span class="weight-value">{{ value }}%</span>
          </span>
        </template>
        <template #cell-status="{ value }">
          <StatusTag :status="String(value)" type="route" />
        </template>
        <template #cell-actions="{ row }">
          <button class="link" type="button" @click="openDetail(row)">
            <PhEye :size="14" /> {{ tt('common.detail', '详情') }}
          </button>
        </template>
      </DataTable>
    </template>

    <InferenceRouteCreateDialog :visible="createVisible" @close="createVisible = false" @success="onCreated" />
  </div>
</template>

<style scoped>
.stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--space-3); margin-bottom: var(--space-4); }
@media (max-width: 900px) { .stats { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 560px) { .stats { grid-template-columns: 1fr; } }
.link-text { border: none; background: none; padding: 0; color: var(--color-primary); cursor: pointer; font: inherit; }
.link { display: inline-flex; align-items: center; gap: 4px; border: none; background: none; padding: 0; color: var(--color-primary); cursor: pointer; font-size: var(--fs-small); }
.endpoint-cell { display: flex; flex-direction: column; gap: 2px; align-items: flex-start; }
.endpoint-name { max-width: 190px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.weight-cell { display: flex; align-items: center; gap: var(--space-2); }
.weight-bar { flex: 1; height: 6px; border-radius: 3px; background: var(--bg-hover); overflow: hidden; }
.weight-fill { display: block; height: 100%; background: var(--color-primary); }
.weight-value { min-width: 38px; text-align: right; font-variant-numeric: tabular-nums; color: var(--text-secondary); font-size: var(--fs-small); }
.btn { display: inline-flex; align-items: center; gap: var(--space-1); height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
</style>
