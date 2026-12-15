<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 镜像规约详情：概览 / 内容 / 校验 / 关联构建。 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhHammer, PhPencil, PhTrash } from '@phosphor-icons/vue'
import { ConfirmDialog, PageHeader, PaginationBar, RecordNav, StatusTag } from '@/components/common'
import {
  createBuild, deleteImageSpec, getImageSpec, listImageSpecs, listSpecBuilds, listSpecHistory, listSpecStats,
  rollbackImageSpec, diffImageSpecs, type BuildTaskItem, type ImageSpecDetail, type ImageSpecItem,
  type SpecHistoryItem, type SpecStatsItem, type SpecDiffEntry
} from '@/api/images'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useRecordNav } from '@/composables/useRecordNav'
import { useBackToList } from '@/composables/useBackToList'
import { tt } from '@/utils/i18nText'
import { resolveBaseImageOrigin } from '@/utils/imageOrigin'
import SpecEditorDialog from './SpecEditorDialog.vue'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatDate } = useLocale()
const goBack = useBackToList('/images')
const id = String(route.params.id)
const nav = useRecordNav<ImageSpecItem>({
  id: () => id,
  basePath: '/images/specs',
  getId: (it) => String(it.id),
  fetchPage: (ctx) => listImageSpecs({ page: ctx.page, size: ctx.size, keyword: ctx.keyword })
})
const spec = ref<ImageSpecDetail | null>(null)
const builds = ref<BuildTaskItem[]>([])
const editorVisible = ref(false)
const confirmVisible = ref(false)
const historyItems = ref<SpecHistoryItem[]>([])
const rollbackTarget = ref<SpecHistoryItem | null>(null)
const diffVisible = ref(false)
const diffEntries = ref<SpecDiffEntry[]>([])
const diffFrom = ref('')
const stats = ref<SpecStatsItem | null>(null)
const buildPage = ref(1)
const buildSize = ref(10)
const buildTotal = ref(0)
const rollbackVisible = computed({ get: () => !!rollbackTarget.value, set: (v: boolean) => { if (!v) rollbackTarget.value = null } })

const parsed = computed<Record<string, any>>(() => {
  if (!spec.value) return {}
  try { return JSON.parse(spec.value.specJson).spec || JSON.parse(spec.value.specJson) } catch { return {} }
})

/** 标签（labelsJson → 键值对）。 */
const labels = computed<Array<[string, string]>>(() => {
  if (!spec.value?.labelsJson) return []
  try {
    const obj = JSON.parse(spec.value.labelsJson)
    return Object.entries(obj).map(([k, v]) => [k, String(v)])
  } catch { return [] }
})

async function load(): Promise<void> {
  try {
    spec.value = await getImageSpec(id)
    historyItems.value = await listSpecHistory(id)
    const [st] = await listSpecStats([id])
    stats.value = st || null
    await loadBuilds(1)
  } catch (e) { toast.error((e as Error).message) }
}

/** 关联构建（后端按 specId 分页）。 */
async function loadBuilds(page: number): Promise<void> {
  const res = await listSpecBuilds(id, { page, size: buildSize.value })
  builds.value = res.items
  buildTotal.value = res.total
  buildPage.value = page
}
async function onRollback(): Promise<void> {
  if (!rollbackTarget.value) return
  try {
    await rollbackImageSpec(id, rollbackTarget.value.id)
    toast.success(tt('images.rolledBack', '已回滚'))
    rollbackTarget.value = null
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
async function onDiff(h: SpecHistoryItem): Promise<void> {
  try {
    diffEntries.value = await diffImageSpecs(h.specJson, spec.value?.specJson || '')
    diffFrom.value = h.createdAt ? formatDate(h.createdAt) : h.id
    diffVisible.value = true
  } catch (e) { toast.error((e as Error).message) }
}
onMounted(load)

async function onBuild(): Promise<void> {
  try { await createBuild({ specId: id }); toast.success(tt('images.buildSubmitted', '已提交构建')); router.push('/images') } catch (e) { toast.error((e as Error).message) }
}
async function onDelete(): Promise<void> {
  try { await deleteImageSpec(id); toast.success(tt('images.deleted', '已删除')); router.push('/images') } catch (e) { toast.error((e as Error).message) } finally { confirmVisible.value = false }
}
</script>

<template>
  <div>
    <PageHeader
      two-row
      :title="spec?.name || tt('images.specDetail', '镜像规约详情')"
      :subtitle="spec?.description || ''"
      :breadcrumb="[
        { label: tt('images.title', '容器镜像'), to: '/images' },
        { label: tt('images.tab.specs', '镜像规约'), to: '/images?tab=specs' },
        { label: spec?.name || '' }
      ]"
    >
      <template #nav>
        <RecordNav icon-only direction="horizontal" :has-prev="!!nav.prev.value" :has-next="!!nav.next.value" @prev="nav.goPrev" @next="nav.goNext" />
        <button class="btn" type="button" @click="goBack()"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
      </template>
      <template #actions>
        <button class="btn btn--primary" type="button" @click="onBuild"><PhHammer :size="15" />{{ tt('images.build', '构建') }}</button>
        <button class="btn" type="button" @click="editorVisible = true"><PhPencil :size="15" />{{ tt('common.edit', '编辑') }}</button>
        <span class="action-sep" aria-hidden="true"></span>
        <button class="btn btn--danger" type="button" @click="confirmVisible = true"><PhTrash :size="16" />{{ tt('common.delete', '删除') }}</button>
      </template>
    </PageHeader>

    <section class="panel">
      <h3 class="panel__title">{{ tt('images.overview', '概览') }}</h3>
      <dl class="kv">
        <dt>{{ tt('images.baseImage', '基础镜像') }}</dt>
        <dd class="mono">
          <span v-if="parsed.baseImage" class="origin-badge" :class="'is-' + resolveBaseImageOrigin(parsed)">
            {{ resolveBaseImageOrigin(parsed) === 'public' ? tt('images.originPublic', '公网') : tt('images.originLocal', '本地仓') }}</span>
          {{ parsed.baseImage || '—' }}
        </dd>
        <dt>{{ tt('images.platform', '平台') }}</dt><dd>{{ (parsed.platforms || []).join(', ') || '—' }}</dd>
        <dt>{{ tt('images.vendor', '厂商') }}</dt><dd>{{ parsed.vendor || '—' }} {{ parsed.accelerator || '' }}</dd>
        <dt>{{ tt('images.specVersions', '版本数') }}</dt><dd>{{ stats?.historyCount ?? historyItems.length }}</dd>
        <dt>{{ tt('images.specBuilds', '构建数') }}</dt><dd>{{ stats?.buildCount ?? buildTotal }}</dd>
        <dt>{{ tt('images.latestBuild', '最近构建') }}</dt>
        <dd>
          <template v-if="stats?.latestBuildStatus"><StatusTag type="image-build" :status="stats.latestBuildStatus" /><span v-if="stats.latestBuildAt" class="muted"> · {{ formatDate(stats.latestBuildAt) }}</span></template>
          <span v-else class="muted">{{ tt('images.noBuild', '未构建') }}</span>
        </dd>
        <dt>{{ tt('common.createdAt', '创建时间') }}</dt><dd>{{ spec?.createdAt ? formatDate(spec.createdAt, { withSeconds: true }) : '—' }}</dd>
        <dt>{{ tt('common.updatedAt', '更新时间') }}</dt><dd>{{ spec?.updatedAt ? formatDate(spec.updatedAt, { withSeconds: true }) : '—' }}</dd>
        <dt>{{ tt('images.createdBy', '创建人') }}</dt><dd>{{ spec?.createdBy ?? '—' }}</dd>
        <dt>{{ tt('images.updatedBy', '更新人') }}</dt><dd>{{ spec?.updatedBy ?? '—' }}</dd>
        <dt>{{ tt('images.specHash', '规约哈希') }}</dt><dd class="mono">{{ spec?.specHash ? spec.specHash.slice(0, 16) + '…' : '—' }}</dd>
        <dt>{{ tt('images.labels', '标签') }}</dt>
        <dd>
          <template v-if="labels.length"><span v-for="[k, v] in labels" :key="k" class="badge">{{ k }}={{ v }}</span></template>
          <span v-else class="muted">—</span>
        </dd>
      </dl>
    </section>

    <section class="panel">
      <h3 class="panel__title">{{ tt('images.specContent', '规约内容') }}</h3>
      <pre class="json">{{ spec ? JSON.stringify(JSON.parse(spec.specJson), null, 2) : '' }}</pre>
    </section>

    <section class="panel">
      <h3 class="panel__title">{{ tt('images.history', '历史版本') }} <span class="muted">{{ historyItems.length }}</span></h3>
      <p v-if="!historyItems.length" class="muted">{{ tt('images.noHistory', '暂无历史版本') }}</p>
      <table v-else class="tbl">
        <thead><tr><th>{{ tt('common.createdAt', '时间') }}</th><th>{{ tt('images.name', '名称') }}</th><th>{{ tt('images.description', '说明') }}</th><th>{{ tt('images.createdBy', '创建人') }}</th><th /></tr></thead>
        <tbody>
          <tr v-for="h in historyItems" :key="h.id">
            <td>{{ h.createdAt ? formatDate(h.createdAt, { withSeconds: true }) : '—' }}</td>
            <td>{{ h.name }}</td>
            <td class="ellipsis">{{ h.description || '—' }}</td>
            <td>{{ h.createdBy ?? '—' }}</td>
            <td>
              <button class="link" type="button" @click="onDiff(h)">{{ tt('images.diffCurrent', '对比当前') }}</button>
              <button class="link" type="button" @click="rollbackTarget = h">{{ tt('images.rollback', '回滚') }}</button>
            </td>
          </tr>
        </tbody>
      </table>
    </section>

    <section class="panel">
      <h3 class="panel__title">{{ tt('images.relatedBuilds', '关联构建') }} <span class="muted">{{ builds.length }}</span></h3>
      <p v-if="!builds.length" class="muted">{{ tt('images.emptyBuilds', '暂无构建任务') }}</p>
      <table v-else class="tbl">
        <thead><tr><th>{{ tt('images.buildId', '构建 ID') }}</th><th>{{ tt('common.status', '状态') }}</th><th>{{ tt('common.progress', '进度') }}</th><th>{{ tt('images.builtAt', '创建时间') }}</th><th>{{ tt('images.repository', '仓库') }}</th><th /></tr></thead>
        <tbody>
          <tr v-for="b in builds" :key="b.id">
            <td class="mono">{{ b.id }}</td>
            <td><StatusTag :status="b.status" type="image-build" /></td>
            <td>{{ b.progress }}%</td>
            <td>{{ b.submittedAt ? formatDate(b.submittedAt) : (b.status === 'pending' ? '—' : '') }}</td>
            <td class="mono ellipsis">{{ b.imageRepository || '—' }}</td>
            <td><button class="link" type="button" @click="router.push(`/images/builds/${b.id}`)">{{ tt('common.detail', '详情') }}</button></td>
          </tr>
        </tbody>
      </table>
      <PaginationBar v-if="buildTotal > buildSize" :total="buildTotal" :page="buildPage" :size="buildSize"
        @update:page="loadBuilds" @update:size="(s) => { buildSize = s; loadBuilds(1) }" />
    </section>

    <div class="record-nav-bottom">
      <RecordNav :has-prev="!!nav.prev.value" :has-next="!!nav.next.value" @prev="nav.goPrev" @next="nav.goNext" />
    </div>

    <SpecEditorDialog :visible="editorVisible" :spec="spec" @close="editorVisible = false" @saved="() => { editorVisible = false; load() }" />
    <Teleport to="body">
      <div v-if="diffVisible" class="diff-overlay" @mousedown.self="diffVisible = false">
        <div class="diff-box">
          <h3 class="diff-title">{{ tt('images.diff', '差异对比') }} · {{ diffFrom }} → {{ tt('images.current', '当前') }}</h3>
          <p v-if="!diffEntries.length" class="muted">{{ tt('images.noDiff', '无差异') }}</p>
          <table v-else class="tbl diff-tbl">
            <thead><tr><th>path</th><th>{{ tt('images.oldValue', '旧') }}</th><th>{{ tt('images.newValue', '新') }}</th></tr></thead>
            <tbody>
              <tr v-for="(d, i) in diffEntries" :key="i" :class="'d-' + d.kind">
                <td class="mono">{{ d.path }}</td>
                <td class="mono">{{ d.left ?? '—' }}</td>
                <td class="mono">{{ d.right ?? '—' }}</td>
              </tr>
            </tbody>
          </table>
          <div class="diff-actions"><button class="btn" type="button" @click="diffVisible = false">{{ tt('common.close', '关闭') }}</button></div>
        </div>
      </div>
    </Teleport>

    <ConfirmDialog v-model:visible="rollbackVisible" :title="tt('images.rollback', '回滚')"
      :message="tt('images.rollbackConfirm', '确定回滚到该历史版本？将生成新版本。')" @confirm="onRollback" @cancel="rollbackTarget = null" />
    <ConfirmDialog v-model:visible="confirmVisible" :title="tt('images.deleteTitle', '删除确认')"
      :message="tt('images.deleteConfirm', '确定删除「{name}」？', { name: spec?.name || '' })" danger @confirm="onDelete" />
  </div>
</template>

<style scoped>
.record-nav-bottom { display: flex; justify-content: center; margin: var(--space-3) 0; }
.panel { border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); background: var(--bg-surface); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); display: flex; gap: var(--space-2); align-items: baseline; }
.kv { display: grid; grid-template-columns: 140px 1fr; gap: var(--space-1) var(--space-3); margin: 0; }
.kv dt { color: var(--text-secondary); }
.kv dd { margin: 0; word-break: break-all; }
.json { max-height: 420px; overflow: auto; background: var(--bg-subtle, var(--bg-surface)); border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-3); font-family: var(--font-mono, monospace); font-size: var(--fs-small); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl th, .tbl td { text-align: left; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); }
.mono { font-family: var(--font-mono, monospace); }
.muted { color: var(--text-secondary); }
.diff-overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.diff-box { width: min(880px, 92vw); max-height: 80vh; overflow: auto; background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); }
.diff-title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); }
.diff-tbl tr.d-added td { background: rgba(46,160,67,0.12); }
.diff-tbl tr.d-removed td { background: rgba(248,81,73,0.10); }
.diff-tbl tr.d-changed td { background: rgba(210,153,34,0.10); }
.diff-actions { display: flex; justify-content: flex-end; margin-top: var(--space-3); }
.origin-badge { display: inline-block; margin-right: 6px; padding: 0 6px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); color: var(--text-secondary); }
.origin-badge.is-local { color: var(--color-primary); border-color: var(--color-primary); }
.origin-badge.is-public { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
.action-sep { width: 1px; height: 22px; flex: none; background: var(--border); }
</style>
