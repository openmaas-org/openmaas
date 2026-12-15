<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 数据集检索面板：构建 BM25 倒排索引 + 关键词检索。 */
import { computed, onMounted, ref } from 'vue'
import { EmptyState, StatusTag } from '@/components/common'
import { useToast } from '@/composables/useToast'
import {
  getLatestDatasetIndexTask, searchDataset, triggerDatasetIndex, type DatasetIndexTask, type DatasetSearchHit
} from '@/api/datasets'
import { tt } from '@/utils/i18nText'
import { readableRuntimeError } from '@/utils/runtimeError'

const props = defineProps<{ datasetId: string }>()
const toast = useToast()
const task = ref<DatasetIndexTask | null>(null)
const query = ref('')
const hits = ref<DatasetSearchHit[]>([])
const busy = ref(false)
const searched = ref(false)

const built = computed(() => task.value?.status === 'succeeded')

async function load(): Promise<void> {
  try { task.value = await getLatestDatasetIndexTask(props.datasetId) } catch { task.value = null }
}
async function build(): Promise<void> {
  busy.value = true
  try { await triggerDatasetIndex(props.datasetId); toast.success(tt('datasetIndex.started', '已提交建索引')); await load() } catch (e) { toast.error((e as Error).message) } finally { busy.value = false }
}
async function doSearch(): Promise<void> {
  if (!query.value.trim()) return
  busy.value = true
  try { hits.value = await searchDataset(props.datasetId, query.value.trim()); searched.value = true } catch (e) { toast.error((e as Error).message) } finally { busy.value = false }
}
onMounted(load)
</script>

<template>
  <section class="panel">
    <div class="idx-head">
      <h3 class="panel__title">{{ tt('datasetIndex.title', '检索索引') }}</h3>
      <div class="idx-actions">
        <StatusTag v-if="task" :status="String(task.status || 'pending')" type="asset-scan" />
        <button class="link" type="button" :disabled="busy" @click="build">{{ built ? tt('datasetIndex.rebuild', '重建索引') : tt('datasetIndex.build', '构建索引') }}</button>
      </div>
    </div>
    <p v-if="task?.errorMessage" class="danger">{{ readableRuntimeError(task.errorMessage) }}</p>
    <div class="idx-search">
      <input v-model="query" :placeholder="tt('datasetIndex.placeholder', '输入关键词检索')" type="search" @keyup.enter="doSearch" />
      <button class="link" type="button" :disabled="busy || !built" @click="doSearch">{{ tt('datasetIndex.search', '检索') }}</button>
    </div>
    <EmptyState v-if="searched && !hits.length" :title="tt('datasetIndex.noResults', '无匹配结果')" />
    <ul v-else-if="hits.length" class="idx-hits">
      <li v-for="h in hits" :key="h.id">
        <span class="score mono">{{ h.score }}</span>
        <span class="snippet">{{ h.snippet }}</span>
      </li>
    </ul>
    <p v-else-if="!built" class="muted">{{ tt('datasetIndex.hint', '构建索引后可检索') }}</p>
  </section>
</template>

<style scoped>
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); margin-bottom: var(--space-4); }
.panel__title { margin: 0; font-size: var(--fs-h3); color: var(--text-primary); }
.idx-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-3); }
.idx-actions { display: flex; align-items: center; gap: var(--space-3); }
.idx-search { display: flex; gap: var(--space-2); margin-bottom: var(--space-3); }
.idx-search input { flex: 1; padding: var(--space-1) var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); }
.idx-hits { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--space-2); font-size: var(--fs-small); }
.idx-hits li { display: flex; gap: var(--space-2); border-bottom: 1px dashed var(--border); padding-bottom: var(--space-1); }
.score { color: var(--color-primary); flex: none; }
.snippet { color: var(--text-secondary); overflow-wrap: anywhere; }
.muted { color: var(--text-tertiary); font-size: var(--fs-small); }
.danger { color: var(--color-danger); font-size: var(--fs-small); }
</style>
