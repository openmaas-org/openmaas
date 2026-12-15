<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 镜像产物详情：概览 / 仓库路径 / 结构 / 构件 / 安全（复用共享骨架与卡片）。 */
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhTrash } from '@phosphor-icons/vue'
import { ConfirmDialog, OverviewMeta, RegistryPathsCard, ResourceDetailLayout, SecurityTable, StatusTag, type VulnItem } from '@/components/common'
import ImageProfilePanels from './ImageProfilePanels.vue'
import {
  cancelScannerTask, contentScanArtifact, deleteImageArtifact, getArtifactDisposition, getArtifactProfile,
  getImageArtifact, inspectArtifact, listArtifactEvents, listImageArtifacts, verifyLocalArtifact, waiverArtifact,
  type ArtifactEventItem, type DispositionRow, type ImageArtifactDetail, type ImageProfileItem, type LocalStatus
} from '@/api/images'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useRecordNav } from '@/composables/useRecordNav'
import { useBackToList } from '@/composables/useBackToList'
import { useResourceDetail } from '@/composables/useResourceDetail'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { tt } from '@/utils/i18nText'
import { parseVulns } from '@/utils/imageProfile'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatBytes, formatDate } = useLocale()
const id = String(route.params.id)
const goBack = useBackToList('/images')
const nav = useRecordNav<ImageArtifactDetail>({
  id: () => id,
  basePath: '/images/artifacts',
  getId: (it) => String(it.id),
  fetchPage: (ctx) => listImageArtifacts({ page: ctx.page, size: ctx.size, keyword: ctx.keyword, sort: String(route.query.lsort || 'builtAt') })
})
const artifact = ref<ImageArtifactDetail | null>(null)
const disposition = ref<DispositionRow | null>(null)
const profile = ref<ImageProfileItem | null>(null)
const local = ref<LocalStatus | null>(null)
const confirmVisible = ref(false)
const events = ref<ArtifactEventItem[]>([])
const profileRefreshKey = ref(0)
const structurePending = computed(() => !!artifact.value && !artifact.value.structureScannedAt)

const vulns = computed<VulnItem[]>(() => parseVulns(artifact.value?.scanJson).map((v) => ({
  id: v.id, pkgName: v.pkg, installedVersion: v.installed, fixedVersion: v.fixed,
  severity: v.severity, title: v.title
})))

async function onWaiver(): Promise<void> {
  const reason = window.prompt(tt('images.waiverReason', '豁免原因（记录审计）'))
  if (!reason) return
  try {
    await waiverArtifact(id, reason)
    toast.success(tt('images.waived', '已豁免'))
    await load(true)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function load(_silent = false): Promise<void> {
  artifact.value = await getImageArtifact(id)
  profile.value = await getArtifactProfile(id)
  disposition.value = await getArtifactDisposition(id).catch(() => null)
  local.value = await verifyLocalArtifact(id)
  events.value = await listArtifactEvents(id)
}
const { failed, run } = useResourceDetail({ load })
const auto = useAutoRefresh({
  key: `artifact.${id}`,
  fetch: (silent) => load(silent),
  defaultInterval: 10,
  fastWhen: () => structurePending.value
    || artifact.value?.contentScanStatus === 'pending' || artifact.value?.contentScanStatus === 'running',
  fastInterval: 2
})
watch(() => [artifact.value?.structureScannedAt, artifact.value?.contentScanStatus], () => { profileRefreshKey.value++ })

async function onInspect(): Promise<void> {
  try { await inspectArtifact(id); toast.success(tt('images.structureScanned', '结构分析完成')); await run() } catch (e) { toast.error((e as Error).message) }
}
async function onVerify(): Promise<void> {
  try { local.value = await verifyLocalArtifact(id); toast.success(tt('common.refreshed', '已刷新')) } catch (e) { toast.error((e as Error).message) }
}
async function onContentScan(): Promise<void> {
  try { await contentScanArtifact(id); toast.success(tt('images.contentScanSubmitted', '已提交安全扫描')); void auto.refreshNow() } catch (e) { toast.error((e as Error).message) }
}
async function onScanCancel(): Promise<void> {
  if (!artifact.value?.contentScanTaskId) return
  try { await cancelScannerTask(artifact.value.contentScanTaskId); toast.success(tt('images.scanCancelled', '已取消')); void auto.refreshNow() } catch (e) { toast.error((e as Error).message) }
}
async function onScanRetry(): Promise<void> {
  try { await contentScanArtifact(id); toast.success(tt('images.contentScanSubmitted', '已提交安全扫描')); void auto.refreshNow() } catch (e) { toast.error((e as Error).message) }
}
async function onDelete(): Promise<void> {
  try {
    await deleteImageArtifact(id)
    toast.success(tt('images.deleted', '已删除'))
    const navigated = await nav.afterDelete()
    if (!navigated) router.push({ path: '/images', query: { tab: 'artifacts' } })
  } catch (e) { toast.error((e as Error).message) } finally { confirmVisible.value = false }
}
const imageRef = computed(() => {
  const a = artifact.value
  if (!a) return ''
  const name = `${a.repository}${a.tag ? ':' + a.tag : ''}`
  return `${name}${a.digest ? '@' + a.digest : ''}`
})
</script>

<template>
  <ResourceDetailLayout
    :title="tt('images.artifactDetail', '镜像产物详情')"
    :subtitle="imageRef"
    :breadcrumb="[
      { label: tt('images.title', '容器镜像'), to: '/images' },
      { label: tt('images.tab.artifacts', '镜像产物'), to: '/images?tab=artifacts' },
      { label: imageRef }
    ]"
    :has-prev="!!nav.prev.value" :has-next="!!nav.next.value" @prev="nav.goPrev" @next="nav.goNext">
    <template #actions>
      <button class="btn btn--primary" type="button" @click="onContentScan">{{ tt('images.contentScan', '安全扫描') }}</button>
      <button v-if="artifact" class="btn" type="button" @click="onInspect">{{ tt('images.rescan', '结构分析') }}</button>
      <button class="btn" type="button" @click="onVerify">{{ tt('images.verifyLocal', '重新校验') }}</button>
      <span class="action-sep" aria-hidden="true"></span>
      <button class="btn btn--danger" type="button" @click="confirmVisible = true"><PhTrash :size="16" />{{ tt('common.delete', '删除') }}</button>
    </template>
    <template #back>
      <button class="btn" type="button" @click="goBack()"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
    </template>

    <template #overview>
      <OverviewMeta v-if="artifact">
        <dt>{{ tt('images.size', '大小') }}</dt><dd>{{ artifact.sizeBytes ? formatBytes(artifact.sizeBytes) : '—' }}</dd>
        <dt>{{ tt('images.builtAt', '构建时间') }}</dt><dd>{{ artifact.builtAt ? formatDate(artifact.builtAt) : '—' }}</dd>
        <dt>{{ tt('images.publishedAt', '发布时间') }}</dt><dd>{{ profile?.publishedAt ? formatDate(profile.publishedAt) : '—' }}</dd>
        <dt>{{ tt('images.signature', '签名') }}</dt><dd>{{ artifact.signature || tt('images.unsigned', '未签名') }}</dd>
        <dt>{{ tt('images.disposition', '处置策略') }}</dt>
        <dd>
          <span class="disposition" :class="'is-' + (disposition?.disposition || 'allow')">{{ disposition?.disposition || '—' }}</span>
          <span v-if="disposition" class="muted"> · C{{ disposition.critical || 0 }}/H{{ disposition.high || 0 }}/M{{ disposition.medium || 0 }}/L{{ disposition.low || 0 }}</span>
          <span v-if="disposition?.waived" class="muted"> · {{ tt('images.waivedTag', '已豁免') }}</span>
          <button v-else-if="disposition && (disposition.disposition === 'block' || disposition.disposition === 'quarantine')"
                  class="link" type="button" @click="onWaiver">{{ tt('images.waive', '豁免') }}</button>
        </dd>
        <dt>{{ tt('images.structureScan', '结构分析') }}</dt>
        <dd><StatusTag type="image-scan" :status="artifact.structureScannedAt ? 'succeeded' : 'none'" /><span v-if="artifact.structureScannedAt" class="muted"> · {{ formatDate(artifact.structureScannedAt) }}</span></dd>
        <dt>{{ tt('images.contentScan', '安全扫描') }}</dt>
        <dd>
          <StatusTag type="image-scan" :status="artifact.contentScanStatus || 'none'" />
          <span v-if="artifact.contentScanAt" class="muted"> · {{ formatDate(artifact.contentScanAt) }}</span>
          <template v-if="artifact.contentScanTaskId">
            <span class="muted"> · {{ tt('images.scanRunning', '扫描中') }}</span>
            <button class="link link--danger" type="button" @click="onScanCancel">{{ tt('images.scanCancel', '取消扫描') }}</button>
          </template>
          <button v-else-if="artifact.contentScanStatus === 'failed' || artifact.contentScanStatus === 'cancelled'" class="link" type="button" @click="onScanRetry">{{ tt('images.scanRetry', '重试扫描') }}</button>
          <span v-if="artifact.contentScanError" class="muted"> · {{ tt('images.scanError', '失败原因') }}: {{ artifact.contentScanError }}</span>
        </dd>
        <dt>{{ tt('images.buildTask', '构建任务') }}</dt>
        <dd v-if="artifact.buildId"><button class="link" type="button" @click="router.push(`/images/builds/${artifact.buildId}`)">#{{ artifact.buildId }}</button></dd>
        <dd v-else>—</dd>
      </OverviewMeta>
    </template>

    <template #panels>
      <RegistryPathsCard v-if="artifact" :local-ref="imageRef" :pull-command="imageRef"
        :available="local?.available ?? null" :platforms="local?.platforms || []" :loading="local === null" />
      <ImageProfilePanels subject="artifact" :id="id" :refresh-key="profileRefreshKey" :pending="structurePending" />
      <SecurityTable v-if="artifact" :vulnerabilities="vulns" :status="profile?.scanStatus"
        :scanned-at="profile?.scannedAt" filterable />
      <section class="panel">
        <h3 class="panel-title">{{ tt('images.events', '事件时间线') }}</h3>
        <p v-if="!events.length" class="muted">{{ tt('common.noData', '暂无数据') }}</p>
        <ul v-else class="timeline">
          <li v-for="(e, i) in events" :key="i" class="timeline__item">
            <span class="timeline__dot" :class="'timeline__dot--' + e.source"></span>
            <span class="timeline__time muted">{{ e.at ? formatDate(e.at) : '—' }}</span>
            <span class="timeline__src" :class="'timeline__src--' + e.source">{{ e.source === 'build' ? tt('images.sourceBuild', '构建') : tt('images.sourceScan', '扫描') }}</span>
            <span class="timeline__event">{{ e.event }}</span>
            <span v-if="e.fromState || e.toState" class="muted">{{ e.fromState || '—' }} → {{ e.toState || '—' }}</span>
            <span v-if="e.detail" class="muted ellipsis" :title="e.detail">{{ e.detail }}</span>
          </li>
        </ul>
      </section>
      <p v-if="failed" class="muted">{{ tt('common.loadFailed', '加载失败') }}</p>
    </template>
  </ResourceDetailLayout>

  <ConfirmDialog v-model:visible="confirmVisible" :title="tt('images.deleteTitle', '删除确认')"
    :message="tt('images.deleteConfirm', '确定删除「{name}」？', { name: artifact?.repository || '' })" danger @confirm="onDelete" />
</template>

<style scoped>
.disposition { padding: 1px 8px; border-radius: 10px; font-size: var(--fs-caption); background: var(--bg-surface); border: 1px solid var(--border); }
.disposition.is-allow { color: var(--color-success, #2e7d32); border-color: currentColor; }
.disposition.is-warn { color: var(--color-warning, #d68b00); border-color: currentColor; }
.disposition.is-block, .disposition.is-quarantine { color: var(--color-danger, #d33); border-color: currentColor; }
.timeline { list-style: none; margin: 0; padding: 0; }
.timeline__item { display: flex; align-items: center; gap: 8px; padding: 6px 0; border-bottom: 1px solid var(--border); font-size: 13px; }
.timeline__dot { width: 8px; height: 8px; border-radius: 50%; background: var(--muted); flex: none; }
.timeline__dot--build { background: var(--primary, #3b82f6); }
.timeline__dot--scan { background: var(--success, #22c55e); }
.timeline__time { flex: none; width: 150px; }
.timeline__src { flex: none; padding: 0 6px; border-radius: 4px; font-size: 12px; background: var(--surface-2, #f3f4f6); }
.timeline__event { font-weight: 500; }
.action-sep { width: 1px; height: 22px; flex: none; background: var(--border); }
</style>
