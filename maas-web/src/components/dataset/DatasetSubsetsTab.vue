<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 数据子集 Tab：列出/管理 train/val/test/自定义子集，从扫描结果导入，按子集派生。 */
import { onMounted, ref, watch } from 'vue'
import { ConfirmDialog, EmptyState, SkeletonBlock } from '@/components/common'
import { useToast } from '@/composables/useToast'
import {
  deleteDatasetSubset, getDatasetLineage, importDatasetSubsetsFromScan, listDatasetSubsets,
  type DatasetSubset
} from '@/api/datasets'
import { tt } from '@/utils/i18nText'
import DatasetSubsetDialog from './DatasetSubsetDialog.vue'

const props = defineProps<{ datasetId: string }>()
const emit = defineEmits<{ (e: 'derive'): void; (e: 'changed'): void }>()

const toast = useToast()
const subsets = ref<DatasetSubset[]>([])
const sourceSubsets = ref<DatasetSubset[]>([])
const sourceDatasetId = ref('')
const sourceVersion = ref<number | null>(null)
const loading = ref(false)
const dialogVisible = ref(false)
const editing = ref<DatasetSubset | null>(null)
const confirmVisible = ref(false)
const removing = ref<DatasetSubset | null>(null)

async function load(): Promise<void> {
  loading.value = true
  sourceSubsets.value = []
  sourceDatasetId.value = ''
  sourceVersion.value = null
  try {
    subsets.value = await listDatasetSubsets(props.datasetId)
    if (!subsets.value.length) {
      const lineage = await getDatasetLineage(props.datasetId).catch(() => null)
      const parent = String((lineage?.self?.provenance as Record<string, unknown> | undefined)?.derivedFromDatasetId || '')
      if (parent) {
        const parentLineage = await getDatasetLineage(parent).catch(() => null)
        sourceDatasetId.value = parent
        sourceVersion.value = Number((lineage?.self?.provenance as Record<string, unknown> | undefined)?.derivedFromVersion || parentLineage?.self?.version || 0) || null
        sourceSubsets.value = await listDatasetSubsets(parent).catch(() => [])
      }
    }
  } catch {
    subsets.value = []
  } finally {
    loading.value = false
  }
}
onMounted(load)
watch(() => props.datasetId, load)

function openNew(): void {
  editing.value = null
  dialogVisible.value = true
}
function openEdit(s: DatasetSubset): void {
  editing.value = s
  dialogVisible.value = true
}
function askRemove(s: DatasetSubset): void {
  removing.value = s
  confirmVisible.value = true
}
async function doRemove(): Promise<void> {
  if (!removing.value) return
  try {
    await deleteDatasetSubset(props.datasetId, removing.value.id)
    toast.success(tt('datasetSubsets.removed', '已删除'))
    await load()
    emit('changed')
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    confirmVisible.value = false
  }
}
async function importScan(): Promise<void> {
  try {
    await importDatasetSubsetsFromScan(props.datasetId)
    toast.success(tt('datasetSubsets.imported', '已从扫描结果导入'))
    await load()
    emit('changed')
  } catch (e) {
    toast.error((e as Error).message)
  }
}
</script>

<template>
  <section class="panel">
    <div class="head">
      <h3 class="panel__title">{{ tt('datasetSubsets.title', '数据子集') }}</h3>
      <div class="head__actions">
        <a v-if="sourceDatasetId" class="link" :href="`/datasets/${sourceDatasetId}`">
          {{ tt('datasetSubsets.viewSource', '查看源版本') }} v{{ sourceVersion ?? '?' }}
        </a>
        <button v-if="!sourceDatasetId" class="link" type="button" @click="importScan">{{ tt('datasetSubsets.importScan', '从扫描导入') }}</button>
        <button v-if="!sourceDatasetId" class="link" type="button" @click="emit('derive')">{{ tt('datasetSubsets.derive', '生成派生版本') }}</button>
        <button v-if="!sourceDatasetId" class="btn btn--primary" type="button" @click="openNew">{{ tt('datasetSubsets.new', '新建子集') }}</button>
      </div>
    </div>

    <SkeletonBlock v-if="loading" :lines="4" />
    <template v-else>
    <div v-if="sourceSubsets.length" class="source-hint">
      {{ tt('datasetSubsets.sourceHint', '当前版本为派生版本，以下为源版本 v{v} 的子集配方（只读）。', { v: sourceVersion ?? '?' }) }}
    </div>
    <EmptyState
      v-if="!subsets.length && !sourceSubsets.length"
      :title="tt('datasetSubsets.empty', '暂无子集')"
      :description="tt('datasetSubsets.emptyDesc', '新建子集或从扫描结果导入 train/val/test 划分')"
      :action-text="tt('datasetSubsets.new', '新建子集')"
      @action="openNew"
    />
    <table v-else class="tbl">
      <thead>
        <tr>
          <th>{{ tt('datasetSubsets.name', '名称') }}</th>
          <th>{{ tt('datasetSubsets.kindLabel', '类型') }}</th>
          <th>{{ tt('datasetSubsets.strategyLabel', '策略') }}</th>
          <th class="num">{{ tt('datasetSubsets.ratio', '占比') }}</th>
          <th class="num">{{ tt('datasetScan.rows', '样本数') }}</th>
          <th>{{ tt('common.status', '状态') }}</th>
          <th class="num">{{ tt('common.actions', '操作') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="s in (subsets.length ? subsets : sourceSubsets)" :key="s.id">
          <td class="mono">{{ s.name }}</td>
          <td>{{ tt(`datasetSubsets.kind.${s.kind}`, s.kind || '-') }}</td>
          <td>{{ tt(`datasetSubsets.strategy.${s.strategy}`, s.strategy || '-') }}</td>
          <td class="num">{{ s.ratio != null ? s.ratio : '-' }}</td>
          <td class="num">{{ s.sampleCount ?? '-' }}</td>
          <td :title="s.materializedUri || ''">{{ tt(`datasetSubsets.status.${s.status}`, s.status || '-') }}</td>
          <td class="num">
            <template v-if="!sourceDatasetId">
              <button class="link" type="button" @click="openEdit(s)">{{ tt('common.edit', '编辑') }}</button>
              <button class="link link--danger" type="button" @click="askRemove(s)">{{ tt('common.delete', '删除') }}</button>
            </template>
            <span v-else class="muted">{{ tt('datasetSubsets.readOnly', '只读') }}</span>
          </td>
        </tr>
      </tbody>
    </table>
    </template>

    <DatasetSubsetDialog
      v-model:visible="dialogVisible"
      :dataset-id="datasetId"
      :subset="editing"
      @saved="load(); emit('changed')"
    />
    <ConfirmDialog
      v-model:visible="confirmVisible"
      :title="tt('datasetSubsets.deleteTitle', '删除子集')"
      :message="tt('datasetSubsets.deleteConfirm', '确定删除子集「{name}」？', { name: removing?.name || '' })"
      danger
      @confirm="doRemove"
    />
  </section>
</template>

<style scoped>
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); }
.panel__title { margin: 0; font-size: var(--fs-h3); color: var(--text-primary); }
.source-hint { margin-bottom: var(--space-3); padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: rgba(59, 130, 246, 0.08); color: var(--text-secondary); font-size: var(--fs-small); }
.head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-3); }
.head__actions { display: flex; align-items: center; gap: var(--space-3); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; }
.link--danger { color: var(--color-danger); }
.btn { display: inline-flex; align-items: center; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl th, .tbl td { text-align: start; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border-subtle, var(--border)); }
.tbl th { color: var(--text-secondary); font-weight: 500; }
.tbl td.num, .tbl th.num { text-align: end; }
.tbl .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
</style>
