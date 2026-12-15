<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 基础镜像详情：概览 / 仓库路径 / 使用说明 / 结构 / 构件。 */
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhArrowClockwise, PhMagnifyingGlass, PhRobot, PhTrash } from '@phosphor-icons/vue'
import { ConfirmDialog, FormSection, ImagePullStatus, InfoHint, LogPanel, ProgressBar, RegistryPathsCard, ResourceDetailLayout, SecurityTable, StatusTag, type VulnItem } from '@/components/common'
import {
  cancelPullBaseImage, contentScanBaseImage, deleteBaseImage, getBaseImage, listBaseImagePage,
  cancelScannerTask, getBaseImageSecurity, listBaseImagePullLogs, pullBaseImage, pullPreviewBaseImage, scanBaseImage, searchBaseImagesByFeature,
  verifyLocalBaseImage, type BaseImageRecord, type BaseImageSecurity, getBaseImageDisposition, waiverBaseImage,
  type DispositionRow} from '@/api/images'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useProgressRate } from '@/composables/useProgressRate'
import { useRecordNav } from '@/composables/useRecordNav'
import { useBackToList } from '@/composables/useBackToList'
import { useToast } from '@/composables/useToast'
import { useAssistantStore } from '@/stores/assistant'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'
import ImageProfilePanels from './ImageProfilePanels.vue'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const assistant = useAssistantStore()
const { formatBytes, formatDate, formatRate, formatDuration } = useLocale()
const { track, rateOf, etaOf, reset } = useProgressRate()
const id = String(route.params.id)
const goBack = useBackToList('/images')
const nav = useRecordNav<BaseImageRecord>({
  id: () => id,
  basePath: '/images/base-images',
  getId: (it) => String(it.id),
  fetchPage: async (ctx) => {
    if (ctx.feature) {
      const [k, v] = ctx.feature.split(':')
      const items = await searchBaseImagesByFeature(k, v)
      return { items, total: items.length }
    }
    return listBaseImagePage({ page: ctx.page, size: ctx.size, keyword: ctx.keyword, category: ctx.category })
  }
})
const image = ref<BaseImageRecord | null>(null)
const disposition = ref<DispositionRow | null>(null)
/** 拉取日志折叠（按镜像记忆；拉取/分析中展开，结束后折叠）。 */
const logPref = ((): boolean | null => { try { const v = localStorage.getItem(`maas.image.logOpen.${id}`); return v === null ? null : v === '1' } catch { return null } })()
const logOpen = ref<boolean>(logPref ?? false)
let logUserToggled = logPref !== null
const confirmVisible = ref(false)
const pullConfirmVisible = ref(false)
const pullForce = ref(false)
const pullTitle = ref('')
const pullMessage = ref('')
let pendingAutoAnalyze = false
const pullLogs = ref<string[]>([])
const lastLogId = ref<string>('')
const logsLoading = ref(false)
const security = ref<BaseImageSecurity | null>(null)
/** 安全漏洞（映射为共享表项）。 */
const securityVulns = computed<VulnItem[]>(() => (security.value?.vulnerabilities || []).map((v) => ({
  id: v.id, pkgName: v.pkgName, installedVersion: v.installedVersion, fixedVersion: v.fixedVersion,
  severity: v.severity, title: v.title
})))

/** 活动扫描已运行分钟数。 */
const scanElapsedMin = computed(() => {
  const s = image.value?.contentScanStartedAt
  if (!s || !image.value?.contentScanTaskId) return null
  return Math.max(0, Math.floor((Date.now() - new Date(s).getTime()) / 60000))
})
/** 结构面板刷新键：拉取完成/结构更新时递增触发重载。 */
const profileRefreshKey = ref(0)

/** 是否正在拉取（决定轮询）。 */
const isPulling = computed(() => image.value?.pullStatus === 'pulling' || image.value?.pullStatus === 'queued')

/** 结构是否仍在分析（mirror 完成但结构未就绪）。 */
const structurePending = computed(() => image.value?.pullStatus === 'mirrored' && !image.value?.scannedAt)

/** 速率/剩余时间文案（无速率返回空）。 */
const progressMeta = computed(() => {
  const rate = rateOf(id)
  if (!rate || !image.value) return ''
  const eta = etaOf(id, Number(image.value.progressTotalBytes || 0))
  const parts = [formatRate(rate)]
  if (eta != null) parts.push(`${tt('images.eta', '剩余')} ${formatDuration(eta)}`)
  return parts.join(' · ')
})

async function onWaiver(): Promise<void> {
  const reason = window.prompt(tt('images.waiverReason', '豁免原因（记录审计）'))
  if (!reason) return
  try {
    await waiverBaseImage(id, reason)
    toast.success(tt('images.waived', '已豁免'))
    await load(true)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function load(_silent = false): Promise<void> {
  try {
    image.value = await getBaseImage(id)
    disposition.value = await getBaseImageDisposition(id).catch(() => null)
    if (image.value?.pullStatus === 'pulling') track(id, Number(image.value.progressDoneBytes || 0))
    else reset(id)
    await loadPullLogs()
    await loadSecurity()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 增量加载拉取日志。 */
async function loadPullLogs(): Promise<void> {
  logsLoading.value = true
  try {
    const items = await listBaseImagePullLogs(id, { afterId: lastLogId.value || undefined, limit: 300 })
    if (items.length) {
      lastLogId.value = String(items[items.length - 1].id)
      for (const it of items) {
        const ts = it.createdAt ? new Date(it.createdAt).toLocaleTimeString() : ''
        pullLogs.value.push(`${ts} [${it.level}] ${it.message}`)
      }
      if (pullLogs.value.length > 3000) pullLogs.value = pullLogs.value.slice(pullLogs.value.length - 3000)
    }
  } catch { /* ignore */ } finally { logsLoading.value = false }
}
/** 自动刷新：拉取中或结构分析中用 2s，空闲 10s；点拉取后自动生效。 */
const auto = useAutoRefresh({
  key: `baseImage.${id}`,
  fetch: (silent) => load(silent),
  defaultInterval: 10,
  fastWhen: () => isPulling.value || structurePending.value
    || image.value?.contentScanStatus === 'pending' || image.value?.contentScanStatus === 'running',
  fastInterval: 2
})

/** 拉取完成/结构更新时刷新结构面板。 */
watch(() => [image.value?.pullStatus, image.value?.scannedAt], () => {
  profileRefreshKey.value++
})

watch(() => image.value?.pullStatus, (nv) => {
  if (!pendingAutoAnalyze) return
  if (nv === 'mirrored') { pendingAutoAnalyze = false; void onScan() }
  else if (nv === 'failed' || nv === 'cancelled') pendingAutoAnalyze = false
})
watch(logOpen, (v) => saveLogOpen(id, v))
watch([isPulling, structurePending], ([p, s]) => {
  if (p || s) logOpen.value = true
  else if (!logUserToggled) logOpen.value = false
}, { immediate: true })
/** 用户手动切换折叠。 */
function onLogToggle(v: boolean): void {
  logUserToggled = true
  logOpen.value = v
}

onMounted(async () => {
  if (window.location.hash) {
    document.querySelector(window.location.hash)?.scrollIntoView()
  }
  if (image.value?.localRef) {
    try { image.value = await verifyLocalBaseImage(id) } catch { /* ignore */ }
  }
})

/** 点击拉取：取预览并弹确认（始终确认，防误点）。 */
async function openPullConfirm(): Promise<void> {
  try {
    const pv = await pullPreviewBaseImage(id)
    const resumable = !!pv.resumable
    const alreadyLocal = !resumable && (!!image.value?.localAvailable || image.value?.pullStatus === 'mirrored')
    pullForce.value = alreadyLocal
    if (alreadyLocal) {
      pullTitle.value = tt('images.repull', '重拉')
      pullMessage.value = tt('images.repullConfirmDetail',
        '将强制重新拉取「{name}」并覆盖本地镜像（适用于本地失效/命名或摘要不一致）。\n上游：{up}\n当前：{cur}',
        { name: image.value?.name || '', up: (pv.upstreamDigest || '—').slice(0, 23), cur: (pv.currentDigest || '—').slice(0, 23) })
    } else {
      pullTitle.value = resumable ? tt('images.resumePull', '继续') : tt('images.pull', '拉取')
      pullMessage.value = tt('images.pullConfirm', '将拉取「{name}」到本地仓库，是否继续？', { name: image.value?.name || '' })
    }
    pullConfirmVisible.value = true
  } catch (e) { toast.error((e as Error).message) }
}
/** 确认后执行拉取。 */
async function doPull(): Promise<void> {
  pullConfirmVisible.value = false
  try {
    const taskId = await pullBaseImage(id, pullForce.value)
    if (taskId === -1 || taskId === '-1') {
      toast.info(tt('images.pullNoChange', '上游摘要未变化，如需强制更新请用“重拉”'))
      return
    }
    if (image.value) image.value = { ...image.value, pullStatus: 'queued' }
    pendingAutoAnalyze = true
    toast.success(tt('images.pullQueued', '已加入拉取队列'))
    void auto.refreshNow()
  } catch (e) { toast.error((e as Error).message) }
}
async function onCancelPull(): Promise<void> {
  try {
    await cancelPullBaseImage(id)
    toast.success(tt('images.pullCancelled', '已取消'))
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
async function onScan(): Promise<void> {
  try {
    image.value = await scanBaseImage(id)
    toast.success(tt('images.structureScanned', '结构分析完成'))
  } catch (e) { toast.error((e as Error).message) }
}
async function onContentScan(): Promise<void> {
  try {
    await contentScanBaseImage(id)
    toast.success(tt('images.contentScanSubmitted', '已提交安全扫描'))
  } catch (e) { toast.error((e as Error).message) }
}
async function onDelete(): Promise<void> {
  try {
    await deleteBaseImage(id)
    toast.success(tt('images.deleted', '已删除'))
    router.push('/images')
  } catch (e) { toast.error((e as Error).message) } finally { confirmVisible.value = false }
}

/** 加载安全扫描结果（失败静默）。 */
async function loadSecurity(): Promise<void> {
  try { security.value = await getBaseImageSecurity(id) } catch { /* ignore */ }
}
/** 漏洞列表。 */
const vulns = computed(() => security.value?.vulnerabilities || [])
/** 各严重级数量。 */
const sevCounts = computed(() => {
  const c: Record<string, number> = { CRITICAL: 0, HIGH: 0, MEDIUM: 0, LOW: 0 }
  for (const v of vulns.value) {
    const s = (v.severity || '').toUpperCase()
    if (c[s] !== undefined) c[s]++
  }
  return c
})
/** 取消当前扫描任务。 */
async function onScanCancel(): Promise<void> {
  const taskId = image.value?.contentScanTaskId
  if (!taskId) return
  try {
    await cancelScannerTask(taskId)
    toast.success(tt('images.scanCancelled', '已取消扫描'))
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
/** 重试扫描（重新提交安全扫描）。 */
async function onScanRetry(): Promise<void> {
  try {
    await contentScanBaseImage(id)
    toast.success(tt('images.contentScanSubmitted', '已提交安全扫描'))
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
/** 打开智伴并注入本页上下文。 */
function askAssistant(): void {
  assistant.setContext({ page: 'image-base-detail', facts: {
    name: image.value?.name, digest: image.value?.digest, pullStatus: image.value?.pullStatus,
    scanStatus: security.value?.status, componentCount: security.value?.componentCount,
    severityCounts: sevCounts.value
  } })
  assistant.open()
}
/** 保存某镜像的日志折叠记忆。 */
function saveLogOpen(id: string, v: boolean): void {
  try { localStorage.setItem(`maas.image.logOpen.${id}`, v ? '1' : '0') } catch { /* ignore */ }
}
</script>

<template>
  <ResourceDetailLayout
    :title="image?.name || tt('images.baseImageDetail', '基础镜像详情')"
    :subtitle="image?.description || ''"
    :breadcrumb="[
      { label: tt('images.title', '容器镜像'), to: '/images' },
      { label: tt('images.tab.baseImages', '基础镜像'), to: '/images?tab=baseImages' },
      { label: image?.name || '' }
    ]"
    :has-prev="!!nav.prev.value" :has-next="!!nav.next.value" @prev="nav.goPrev" @next="nav.goNext">
      <template #actions>
        <button v-if="image?.pullStatus === 'pulling' || image?.pullStatus === 'queued'" class="btn btn--danger" type="button" @click="onCancelPull">{{ tt('images.cancelPull', '取消拉取') }}</button>
        <button v-else class="btn btn--primary" type="button" @click="openPullConfirm"><PhArrowClockwise :size="15" />{{ tt('images.pull', '拉取') }}</button>
        <button class="btn" type="button" :disabled="!image?.localRef" :title="tt('images.rescanTip', '解析镜像结构与分层，更新平台画像')" @click="onScan"><PhMagnifyingGlass :size="15" />{{ tt('images.rescan', '结构分析') }}</button>
        <button v-if="!image?.artifact" class="btn" type="button" :title="tt('images.contentScanTip', '扫描 SBOM 构件与漏洞（安全）')" @click="onContentScan">{{ tt('images.contentScan', '安全扫描') }}</button>
        <button class="btn" type="button" @click="askAssistant"><PhRobot :size="15" weight="duotone" />{{ tt('images.analyzeWithAi', '智伴分析') }}</button>
        <InfoHint :text="tt('images.aiAnalyzeTip', '提取本页内容进行上下文深度分析，可就本页相关问题问答')" />
        <span class="action-sep" aria-hidden="true"></span>
        <button class="btn btn--danger" type="button" @click="confirmVisible = true"><PhTrash :size="16" />{{ tt('common.delete', '删除') }}</button>
      </template>
    <template #back>
      <button class="btn" type="button" @click="goBack()"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
    </template>

    <section v-if="image" class="panel" id="overview">
      <h3 class="panel__title">{{ tt('images.overview', '概览') }}</h3>
      <div v-if="image.pullStatus === 'pulling' || image.pullStatus === 'queued'" class="pull-progress">
        <span class="muted">{{ image.pullStatus }} · {{ formatBytes(Number(image.progressDoneBytes || 0)) }} / {{ formatBytes(Number(image.progressTotalBytes || 0)) }}<template v-if="progressMeta"> · {{ progressMeta }}</template></span>
        <ProgressBar :value="image.progressTotalBytes ? Math.round((Number(image.progressDoneBytes) / Number(image.progressTotalBytes)) * 100) : 0" status="running" />
      </div>
      <dl class="kv">
        <dt>{{ tt('images.pullStatus', '拉取状态') }}</dt><dd><ImagePullStatus :status="image.pullStatus" /></dd>
        <dt>{{ tt('images.category', '分类') }}</dt><dd>{{ image.category || '—' }} {{ image.framework || '' }}</dd>
        <dt>{{ tt('images.digest', '摘要') }}</dt><dd class="mono">{{ image.digest || '—' }}</dd>
        <dt>{{ tt('images.size', '大小') }}</dt><dd>{{ image.sizeBytes ? formatBytes(image.sizeBytes) : '—' }}</dd>
        <dt>{{ tt('images.vendor', '厂商') }}</dt><dd>{{ image.vendor || '—' }} {{ image.accelerator || '' }}</dd>
        <dt>{{ tt('images.disposition', '处置策略') }}</dt>
        <dd>
          <span class="disposition" :class="'is-' + (disposition?.disposition || 'allow')">{{ disposition?.disposition || '—' }}</span>
          <span v-if="disposition" class="muted"> · C{{ disposition.critical || 0 }}/H{{ disposition.high || 0 }}/M{{ disposition.medium || 0 }}/L{{ disposition.low || 0 }}</span>
          <span v-if="disposition?.waived" class="muted"> · {{ tt('images.waivedTag', '已豁免') }}</span>
          <button v-else-if="disposition && (disposition.disposition === 'block' || disposition.disposition === 'quarantine')"
                  class="link" type="button" @click="onWaiver">{{ tt('images.waive', '豁免') }}</button>
        </dd>
        <dt>{{ tt('images.updatedAt', '更新时间') }}</dt><dd>{{ image.updatedAt ? formatDate(image.updatedAt) : '—' }}</dd>
        <dt>{{ tt('images.publishedAt', '发布时间') }}</dt><dd>{{ image.publishedAt ? formatDate(image.publishedAt) : '—' }}</dd>
        <dt>{{ tt('images.lockedDigest', '锁定摘要') }}</dt>
        <dd class="mono">{{ image.lockedDigest || image.digest || '—' }}<span v-if="image.lockedDigest && image.digest && image.lockedDigest !== image.digest" class="muted"> (当前 {{ image.digest.slice(0, 19) }})</span></dd>
        <template v-if="image.artifact">
          <dt>{{ tt('images.artifact', '数据制品') }}</dt>
          <dd>{{ tt('images.artifactHint', '非容器镜像（数据制品），不支持结构分析与安全扫描') }}</dd>
        </template>
        <template v-else>
        <dt>{{ tt('images.structureScan', '结构分析') }}</dt>
        <dd><StatusTag type="image-scan" :status="image.scannedAt ? 'succeeded' : 'none'" /><span v-if="image.scannedAt" class="muted"> · {{ formatDate(image.scannedAt) }}</span></dd>
        <dt>{{ tt('images.contentScan', '安全扫描') }}</dt>
        <dd>
          <StatusTag type="image-scan" :status="image.contentScanStatus || 'none'" />
          <span v-if="image.contentScanStatus === 'succeeded'" class="muted"> · {{ image.componentCount || 0 }} {{ tt('images.components', '构件') }}<template v-if="image.contentScanResult === 'scanned' || image.contentScanResult === 'flagged'"> · {{ image.contentScanResult === 'flagged' ? tt('images.scanResultFlagged', '风险') : tt('images.scanResultScanned', '通过') }}</template></span>
          <span v-if="image.contentScanAt" class="muted"> · {{ formatDate(image.contentScanAt) }}</span>
          <template v-if="image.contentScanTaskId">
            <span class="muted"> · {{ tt('images.scanRunning', '扫描中') }}<template v-if="scanElapsedMin != null"> {{ scanElapsedMin }} min</template></span>
            <button class="link link--danger" type="button" @click="onScanCancel">{{ tt('images.scanCancel', '取消扫描') }}</button>
          </template>
          <button v-else-if="image.contentScanStatus === 'failed' || image.contentScanStatus === 'cancelled'" class="link" type="button" @click="onScanRetry">{{ tt('images.scanRetry', '重试扫描') }}</button>
          <div v-if="image.contentScanError" class="scan-error-wrap">
            <InfoHint :text="tt('images.scanError', '失败原因')" :detail="image.contentScanError" />
            <span class="scan-error">{{ tt('images.scanError', '失败原因') }}: {{ image.contentScanError }}</span>
          </div>
        </dd>
        </template>
      </dl>
    </section>



    <FormSection id="pull-logs" :title="tt('images.pullLogs', '拉取日志')" :open="logOpen" @update:open="onLogToggle">
      <LogPanel :lines="pullLogs" :loading="logsLoading" :height="300" />
    </FormSection>

    <RegistryPathsCard v-if="image" :source-ref="image.sourceRef" :local-ref="image.localRef"
      :pull-command="image.localRef || (image.repository ? image.repository + ':' + image.tag : image.name)" :available="image.localAvailable" :platforms="image.localPlatforms" />

    <ImageProfilePanels v-if="image" subject="base" :id="id" :refresh-key="profileRefreshKey" :pending="structurePending" />

    <SecurityTable v-if="image" :vulnerabilities="securityVulns" :status="security?.status"
      :scanned-at="security?.scannedAt" :component-count="security?.componentCount" filterable />


    <ConfirmDialog v-model:visible="pullConfirmVisible" :title="pullTitle" :message="pullMessage" :danger="pullForce"
      :confirm-text="pullForce ? tt('images.repull', '重拉') : tt('images.pull', '拉取')" @confirm="doPull" />
    <ConfirmDialog v-model:visible="confirmVisible" :title="tt('images.deleteTitle', '删除确认')"
      :message="tt('images.deleteConfirm', '确定删除「{name}」？', { name: image?.name || '' })" danger @confirm="onDelete" />
  </ResourceDetailLayout>
</template>

<style scoped>
.disposition { padding: 1px 8px; border-radius: 10px; font-size: var(--fs-caption); background: var(--bg-surface); border: 1px solid var(--border); }
.disposition.is-allow { color: var(--color-success, #2e7d32); border-color: currentColor; }
.disposition.is-warn { color: var(--color-warning, #d68b00); border-color: currentColor; }
.disposition.is-block, .disposition.is-quarantine { color: var(--color-danger, #d33); border-color: currentColor; }
.panel { border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); background: var(--bg-surface); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); }
.panel, :deep(.form-section) { scroll-margin-top: 84px; }
:deep(.page-header) { position: sticky; top: 0; z-index: 20; background: var(--bg-page); padding-bottom: var(--space-2); }
.kv { display: grid; grid-template-columns: 140px 1fr; gap: var(--space-1) var(--space-3); margin: 0; }
.kv dt { color: var(--text-secondary); }
.kv dd { margin: 0; word-break: break-all; }
.pull-progress { margin-bottom: var(--space-3); }
.record-nav-bottom { display: flex; justify-content: center; margin: var(--space-3) 0; }
.mono { font-family: var(--font-mono, monospace); }
.chip { display: inline-block; margin: 0 4px 4px 0; padding: 0 6px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); }
.pull { padding: 0 6px; border-radius: 999px; border: 1px solid var(--border); font-size: var(--fs-small); }
.pull--mirrored { color: var(--color-success); border-color: var(--color-success); }
.pull--failed { color: var(--color-danger); border-color: var(--color-danger); }
.code { background: var(--bg-subtle, var(--bg-surface)); border: 1px solid var(--border); border-radius: var(--radius-md); padding: 2px 6px; }
.scan { display: inline-flex; align-items: center; padding: 1px 8px; border-radius: 999px; font-size: 12px; border: 1px solid var(--border-color); }
.scan--none { color: var(--text-secondary); }
.scan--pending, .scan--running { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
.scan--succeeded { color: var(--color-success); border-color: var(--color-success); }
.scan--failed { color: var(--color-danger); border-color: var(--color-danger); }

.security__head { display: flex; align-items: center; gap: var(--space-2); margin-bottom: var(--space-2); }
.scan-error { color: var(--color-danger); font-size: var(--fs-small); }
.scan-error-wrap { display: flex; align-items: flex-start; gap: var(--space-1); margin-top: 4px; }
.scan-error-wrap .scan-error { white-space: pre-wrap; word-break: break-word; }
.sev-stats { display: flex; gap: var(--space-2); margin-bottom: var(--space-2); flex-wrap: wrap; }
.sev { display: inline-flex; align-items: center; padding: 1px 8px; border-radius: 999px; font-size: 12px; color: #fff; background: var(--text-secondary); }
.sev--critical { background: #b91c1c; }
.sev--high { background: #dc2626; }
.sev--medium { background: #d97706; }
.sev--low { background: #0891b2; }
.tbl--vulns { width: 100%; }
.security__actions { margin-top: var(--space-3); }
.cmd { display: flex; align-items: center; gap: var(--space-2); }
.cmd .code { flex: 0 1 auto; min-width: 0; max-width: min(100%, 1000px); overflow-x: auto; }

.tbl { width: 100%; border-collapse: collapse; }
.tbl th, .tbl td { text-align: left; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); }
.tbl--vulns .col-seq { width: 44px; color: var(--text-secondary); }
/* 安全扫描卡整体字号与「分层结构」卡（.tbl）一致 */
#security { font-size: var(--fs-small); }
#security .security__head { font-size: var(--fs-small); }
.sev { border: 1px solid var(--border-color, var(--border)); cursor: pointer; }
.sev--active { outline: 2px solid var(--text-primary); outline-offset: 1px; }
.action-sep { width: 1px; height: 22px; flex: none; background: var(--border); }
</style>
