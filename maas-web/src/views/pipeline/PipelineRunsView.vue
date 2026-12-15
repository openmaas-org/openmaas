<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 流水线运行列表：服务端分页与筛选。 */
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowLeft, PhPlus, PhMagnifyingGlass } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import { listPipelineRunsPage, type PipelineRunPage, type PipelineRunRecord } from '@/api/pipeline'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const page = ref<PipelineRunPage>({ page: 1, size: 20, total: 0, records: [] })
const pageNo = ref(1)
const size = ref(20)
const keyword = ref('')
const status = ref('')
const pathType = ref('')
const loading = ref(false)
const createdFrom = ref('')
const createdTo = ref('')
const createdBy = ref('')
const showColumns = ref(false)
const columns = [
  { key: 'path', label: '路径' },
  { key: 'stage', label: '当前阶段' },
  { key: 'status', label: '状态' },
  { key: 'created', label: '创建时间' }
]
const visible = ref<Record<string, boolean>>(columns.reduce((acc, c) => ({ ...acc, [c.key]: true }), {}))

/** 加载列表。 */
async function load(): Promise<void> {
  loading.value = true
  try {
    page.value = await listPipelineRunsPage({
      page: pageNo.value,
      size: size.value,
      keyword: keyword.value.trim() || undefined,
      status: status.value || undefined,
      pathType: pathType.value || undefined,
      createdFrom: createdFrom.value ? `${createdFrom.value}T00:00:00+08:00` : undefined,
      createdTo: createdTo.value ? `${createdTo.value}T23:59:59+08:00` : undefined,
      createdBy: createdBy.value.trim() || undefined
    })
  } finally {
    loading.value = false
  }
}

/** 搜索。 */
function search(): void {
  pageNo.value = 1
  void load()
}

/** 翻页。 */
function go(next: number): void {
  pageNo.value = next
  void load()
}

/** 打开详情。 */
function open(row: PipelineRunRecord): void {
  void router.push(`/pipeline/runs/${row.runId}`)
}

/** 状态样式。 */
function tone(value: string): string {
  if (['SUCCEEDED', 'PASS'].includes(value)) return 'ok'
  if (['FAILED', 'BLOCK'].includes(value)) return 'danger'
  if (['RUNNING', 'QUEUED', 'PREFLIGHTED', 'WARN'].includes(value)) return 'warn'
  return ''
}

/** 列显示。 */
function show(key: string): boolean {
  return visible.value[key] !== false
}

/** 切换列。 */
function toggleColumn(key: string): void {
  visible.value = { ...visible.value, [key]: !show(key) }
  localStorage.setItem('pipeline.runs.columns', JSON.stringify(visible.value))
}

/** 清除筛选。 */
function clearFilters(): void {
  keyword.value = ''; status.value = ''; pathType.value = ''; createdFrom.value = ''; createdTo.value = ''; createdBy.value = ''
  pageNo.value = 1
  void load()
}

onMounted(() => {
  try {
    const saved = localStorage.getItem('pipeline.runs.columns')
    if (saved) visible.value = { ...visible.value, ...JSON.parse(saved) }
  } catch { /* ignore */ }
  void load()
})
</script>

<template>
  <div>
    <PageHeader :title="tt('pipelineRuns.title', '运行记录')" :subtitle="tt('pipelineRuns.subtitle', '查看训练与部署流水线的执行历史')">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/pipeline')"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
        <button class="btn btn--primary" type="button" @click="router.push('/pipeline/new')"><PhPlus :size="15" />{{ tt('pipelineRuns.new', '新建流水线') }}</button>
      </template>
    </PageHeader>

    <section class="panel filters">
      <div class="filter-search"><PhMagnifyingGlass :size="16" /><input v-model="keyword" :placeholder="tt('pipelineRuns.search', '搜索运行名称或 ID')" @keyup.enter="search" /></div>
      <select v-model="status" class="field__control" @change="search"><option value="">{{ tt('pipelineRuns.allStatus', '全部状态') }}</option><option value="QUEUED">QUEUED</option><option value="RUNNING">RUNNING</option><option value="SUCCEEDED">SUCCEEDED</option><option value="FAILED">FAILED</option><option value="CANCELLED">CANCELLED</option></select>
      <select v-model="pathType" class="field__control" @change="search"><option value="">{{ tt('pipelineRuns.allPaths', '全部路径') }}</option><option value="TRAIN_DEPLOY">{{ tt('pipelineNew.path.TRAIN_DEPLOY.title', '训练并部署') }}</option><option value="TRAIN_ONLY">{{ tt('pipelineNew.path.TRAIN_ONLY.title', '只训练，产出制品') }}</option><option value="DEPLOY_ARTIFACT">{{ tt('pipelineNew.path.DEPLOY_ARTIFACT.title', '部署已有制品') }}</option><option value="DEPLOY_BASE">{{ tt('pipelineNew.path.DEPLOY_BASE.title', '直接部署基座') }}</option></select>
      <input v-model="createdFrom" type="date" class="field__control" :title="tt('pipelineRuns.from', '开始日期')" />
      <input v-model="createdTo" type="date" class="field__control" :title="tt('pipelineRuns.to', '结束日期')" />
      <input v-model="createdBy" class="field__control" :placeholder="tt('pipelineRuns.owner', '创建人 ID')" />
      <button class="btn" type="button" @click="search">{{ tt('common.search', '搜索') }}</button>
      <button class="btn btn--ghost" type="button" @click="clearFilters">{{ tt('common.reset', '重置') }}</button>
      <div class="columns">
        <button class="btn btn--ghost" type="button" @click="showColumns = !showColumns">{{ tt('pipelineRuns.columns', '列设置') }}</button>
        <div v-if="showColumns" class="columns__pop">
          <label v-for="c in columns" :key="c.key"><input type="checkbox" :checked="show(c.key)" @change="toggleColumn(c.key)" />{{ tt(`pipelineRuns.${c.key}`, c.label) }}</label>
        </div>
      </div>
    </section>

    <section class="panel table-wrap">
      <table class="runs-table">
        <thead><tr><th>{{ tt('pipelineRuns.name', '运行') }}</th><th v-if="show('path')">{{ tt('pipelineRuns.path', '路径') }}</th><th v-if="show('stage')">{{ tt('pipelineRuns.stage', '当前阶段') }}</th><th v-if="show('status')">{{ tt('pipelineRuns.status', '状态') }}</th><th v-if="show('created')">{{ tt('pipelineRuns.created', '创建时间') }}</th><th /></tr></thead>
        <tbody>
          <tr v-for="r in page.records" :key="r.runId">
            <td><button class="name-link" type="button" @click="open(r)">{{ r.name || r.runId }}</button><small class="muted">{{ r.runId }}</small></td>
            <td v-if="show('path')">{{ tt(`pipelineNew.path.${r.pathType}.title`, r.pathType) }}</td>
            <td v-if="show('stage')">{{ r.currentStage ? tt(`pipelineDetail.stageName.${r.currentStage}`, r.currentStage) : '—' }}</td>
            <td v-if="show('status')"><span class="badge" :class="'badge--' + tone(r.status)">{{ tt(`pipelineRuns.statusValue.${r.status}`, r.status) }}</span></td>
            <td v-if="show('created')" class="muted">{{ r.createdAt ? new Date(r.createdAt).toLocaleString() : '—' }}</td>
            <td><button class="link" type="button" @click="open(r)">{{ tt('common.view', '查看') }}</button></td>
          </tr>
          <tr v-if="!page.records.length"><td colspan="6" class="empty">{{ loading ? tt('common.loading', '加载中…') : tt('pipelineRuns.empty', '暂无运行记录') }}</td></tr>
        </tbody>
      </table>
      <div class="pager">
        <span class="muted">{{ tt('common.total', '共') }} {{ page.total }} {{ tt('common.items', '条') }}</span>
        <button class="btn btn--ghost" type="button" :disabled="pageNo <= 1 || loading" @click="go(pageNo - 1)">{{ tt('common.prev', '上一页') }}</button>
        <span>{{ pageNo }}</span>
        <button class="btn btn--ghost" type="button" :disabled="pageNo * size >= page.total || loading" @click="go(pageNo + 1)">{{ tt('common.next', '下一页') }}</button>
      </div>
    </section>
  </div>
</template>

<style scoped>
.filters { display: flex; gap: var(--space-2); align-items: center; flex-wrap: wrap; margin-bottom: var(--space-3); }
.filter-search { display: flex; align-items: center; gap: var(--space-2); min-width: 260px; flex: 1; height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); color: var(--text-secondary); }
.filter-search input { flex: 1; border: 0; outline: 0; background: transparent; color: var(--text-primary); }
.field__control { height: var(--control-height); padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.table-wrap { overflow-x: auto; }
.runs-table { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.runs-table th, .runs-table td { padding: var(--space-2); border-bottom: 1px solid var(--border); text-align: left; vertical-align: top; }
.runs-table th { color: var(--text-secondary); font-weight: 500; }
.name-link { border: 0; background: transparent; color: var(--text-primary); font-weight: 600; cursor: pointer; text-align: left; }
.name-link + small { display: block; }
.badge { padding: 2px 8px; border-radius: var(--radius-full); background: var(--bg-muted); font-size: var(--fs-caption); }
.badge--ok { color: var(--color-success); }
.badge--warn { color: var(--color-warning); }
.badge--danger { color: var(--color-danger); }
.columns { position: relative; }
.columns__pop { position: absolute; right: 0; top: calc(100% + 6px); z-index: 10; display: flex; flex-direction: column; gap: var(--space-2); min-width: 160px; padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); box-shadow: var(--shadow-md); }
.columns__pop label { display: flex; align-items: center; gap: var(--space-2); font-size: var(--fs-small); }
.runs-table { min-width: 720px; }
@media (max-width: 640px) {
  .filters { display: grid; grid-template-columns: 1fr 1fr; }
  .filter-search { grid-column: 1 / -1; }
  .filters .btn { width: 100%; }
  .columns { grid-column: 1 / -1; }
}
.pager { display: flex; justify-content: flex-end; align-items: center; gap: var(--space-2); padding-top: var(--space-3); }
.empty { text-align: center; color: var(--text-secondary); padding: var(--space-6); }
</style>
