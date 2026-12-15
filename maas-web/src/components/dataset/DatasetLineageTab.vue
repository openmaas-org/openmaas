<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 派生版本 Tab：派生任务历史 + 血缘（来源/派生目标）+ 派生向导入口。 */
import { computed, onMounted, ref, watch } from 'vue'
import { EmptyState, SkeletonBlock } from '@/components/common'
import { useEventStream } from '@/composables/useEventStream'
import {
  getDatasetLineage, listDatasetTransformTasks,
  type DatasetLineage, type DatasetTransformTask
} from '@/api/datasets'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ datasetId: string }>()
const emit = defineEmits<{ (e: 'derive'): void }>()

const { formatDate } = useLocale()
const lineage = ref<DatasetLineage | null>(null)
const tasks = ref<DatasetTransformTask[]>([])
const loading = ref(false)
const scopeSourceId = ref('')
const scopeSourceVersion = ref<number | null>(null)

const source = computed(() => (lineage.value?.self?.provenance as Record<string, unknown> | null) ?? null)
const derivedFrom = computed(() => source.value?.derivedFromDatasetId as string | undefined)
const derived = computed(() => lineage.value?.derived ?? [])

async function load(): Promise<void> {
  loading.value = true
  try {
    const [lin, hist] = await Promise.all([
      getDatasetLineage(props.datasetId),
      listDatasetTransformTasks(props.datasetId)
    ])
    let active = lin
    let activeTasks = hist
    scopeSourceId.value = ''
    scopeSourceVersion.value = null
    const parent = String((lin?.self?.provenance as Record<string, unknown> | undefined)?.derivedFromDatasetId || '')
    if (parent && (!lin.derived.length || !hist.length)) {
      const [parentLineage, parentTasks] = await Promise.all([
        getDatasetLineage(parent).catch(() => null),
        listDatasetTransformTasks(parent).catch(() => [])
      ])
      if (!lin.derived.length && parentLineage) {
        scopeSourceId.value = parent
        scopeSourceVersion.value = Number((lin?.self?.provenance as Record<string, unknown> | undefined)?.derivedFromVersion || parentLineage.self?.version || 0) || null
        active = {
          ...lin,
          derived: (parentLineage.derived || []).filter((d) => d.id !== props.datasetId)
        }
      }
      if (!hist.length) {
        activeTasks = parentTasks
        if (!scopeSourceId.value) {
          scopeSourceId.value = parent
          scopeSourceVersion.value = Number((lin?.self?.provenance as Record<string, unknown> | undefined)?.derivedFromVersion || 0) || null
        }
      }
    }
    lineage.value = active
    tasks.value = activeTasks
  } catch {
    lineage.value = null
    tasks.value = []
  } finally {
    loading.value = false
  }
}
onMounted(load)
watch(() => props.datasetId, load)

useEventStream(['dataset-transform'], (e) => {
  const d = e.data as Record<string, unknown>
  if (String(d.datasetId) === props.datasetId) void load()
})
</script>

<template>
  <div class="lineage">
    <div v-if="scopeSourceId" class="scope-hint">
      {{ tt('datasetLineage.scopeHint', '当前为派生版本，派生历史按源版本 v{v} 展示。', { v: scopeSourceVersion ?? '?' }) }}
      <a class="link" :href="`/datasets/${scopeSourceId}`">{{ tt('common.detail', '详情') }}</a>
    </div>
    <SkeletonBlock v-if="loading" :lines="5" />
    <template v-else>
      <section class="panel">
        <div class="head">
          <h3 class="panel__title">{{ tt('datasetLineage.title', '血缘关系') }}</h3>
          <button class="btn btn--primary" type="button" @click="emit('derive')">{{ tt('datasetLineage.derive', '从当前数据集派生') }}</button>
        </div>
        <dl class="kv">
          <div>
            <dt>{{ tt('datasetLineage.source', '来源') }}</dt>
            <dd>
              <a v-if="derivedFrom" class="link" :href="`/datasets/${derivedFrom}`">
                {{ tt('datasetLineage.fromVersion', '派生自版本 {v}', { v: source?.derivedFromVersion ?? '?' }) }}
              </a>
              <span v-else class="muted">{{ tt('datasetLineage.origin', '原始数据集（无派生来源）') }}</span>
            </dd>
          </div>
          <div v-if="source?.ops">
            <dt>{{ tt('datasetLineage.ops', '派生操作') }}</dt>
            <dd class="mono">{{ source.ops }}</dd>
          </div>
        </dl>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('datasetLineage.derivedList', '派生出的版本') }}（{{ derived.length }}）</h3>
        <EmptyState v-if="!derived.length" :title="tt('datasetLineage.noDerived', '暂无派生版本')" />
        <table v-else class="tbl">
          <thead>
            <tr>
              <th>{{ tt('datasetSubsets.name', '名称') }}</th>
              <th class="num">v</th>
              <th>{{ tt('common.status', '状态') }}</th>
              <th>{{ tt('common.createdAt', '创建时间') }}</th>
              <th class="num">{{ tt('common.actions', '操作') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="d in derived" :key="d.id">
              <td class="mono">{{ d.name }}</td>
              <td class="num">{{ d.version ?? '-' }}</td>
              <td>{{ d.status || '-' }}</td>
              <td>{{ formatDate(d.createdAt) }}</td>
              <td class="num"><a class="link" :href="`/datasets/${d.id}`">{{ tt('common.detail', '详情') }}</a></td>
            </tr>
          </tbody>
        </table>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('datasetLineage.history', '派生任务历史') }}（{{ tasks.length }}）</h3>
        <EmptyState v-if="!tasks.length" :title="tt('datasetLineage.noHistory', '暂无派生任务')" />
        <table v-else class="tbl">
          <thead>
            <tr>
              <th class="num">v</th>
              <th>{{ tt('common.status', '状态') }}</th>
              <th class="num">{{ tt('datasetLineage.progress', '进度') }}</th>
              <th>{{ tt('datasetLineage.derived', '派生版本') }}</th>
              <th>{{ tt('common.createdAt', '创建时间') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="t in tasks" :key="t.id">
              <td class="num">{{ t.sourceVersion ?? '-' }}</td>
              <td>{{ t.status || '-' }}<span v-if="t.errorMessage" class="danger" :title="t.errorMessage"> !</span></td>
              <td class="num">{{ t.progress ?? 0 }}%</td>
              <td><a v-if="t.derivedDatasetId" class="link" :href="`/datasets/${t.derivedDatasetId}`">{{ tt('common.detail', '详情') }}</a><span v-else>-</span></td>
              <td>{{ formatDate(t.startedAt || t.finishedAt) }}</td>
            </tr>
          </tbody>
        </table>
      </section>
    </template>
  </div>
</template>

<style scoped>
.lineage { display: flex; flex-direction: column; gap: var(--space-4); }
.scope-hint { padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: rgba(59, 130, 246, 0.08); color: var(--text-secondary); font-size: var(--fs-small); }
.scope-hint .link { margin-left: var(--space-2); }
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); }
.panel__title { margin: 0; font-size: var(--fs-h3); color: var(--text-primary); }
.head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-3); }
.kv { display: flex; flex-direction: column; gap: var(--space-2); margin: 0; font-size: var(--fs-small); }
.kv div { display: flex; gap: var(--space-3); }
.kv dt { color: var(--text-secondary); min-width: 88px; }
.kv dd { margin: 0; color: var(--text-primary); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; }
.link--danger { color: var(--color-danger); }
.danger { color: var(--color-danger); }
.muted { color: var(--text-tertiary); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
.btn { display: inline-flex; align-items: center; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl th, .tbl td { text-align: start; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border-subtle, var(--border)); }
.tbl th { color: var(--text-secondary); font-weight: 500; }
.tbl td.num, .tbl th.num { text-align: end; }
</style>
