<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * PullTaskDetailView 拉取任务详情 —— 对照规划文档 §2.5
 *
 * 进度总览 + 时间线 + 文件列表 + 事件流；进行中每 3s 轮询，终态停止。
 * 文件/阶段事件为后端缺口，阶段一以进度回执推导展示。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowClockwise, PhArrowsClockwise, PhPause, PhPlay, PhTrash, PhX } from '@phosphor-icons/vue'
import { ConfirmDialog, DataTable, EmptyState, ErrorState, PageHeader, ProgressBar, StatusChip, StatusHint, StatusTag, Timeline } from '@/components/common'
import { pullTaskTone } from '@/utils/assetStatus'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useProgressRate } from '@/composables/useProgressRate'
import { cancelPullTask, deletePullTask, getPullTask, listPullTaskEvents, pausePullTask, resumePullTask, type PullTaskEvent } from '@/api/pullTasks'
import { pullBaseModel } from '@/api/baseModels'
import { canCancelPull, canPausePull, canRepoPull, canResumePull, canRetryPull, isPullFailed } from '@/utils/pullLifecycle'
import { listBaseModelFiles } from '@/api/baseModels'
import { retryPullTask } from '@/api/pullTasks'
import type { PullTask, TaskFile } from '@/api/types'
import type { ColumnDef } from '@/types/ui'
import type { TimelineItem } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { avgEtaSeconds, avgRateBps, freshBytes } from '@/utils/pullRate'
import { readableError, pullStatusLabel } from '@/utils/pullText'
import { announce } from '@/utils/announcer'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatBytes, formatDate, formatRate, formatDuration } = useLocale()
const rate = useProgressRate()
const avgRate = ref<number | null>(null)
const avgEta = ref<number | null>(null)

const id = computed(() => String(route.params.id))
const task = ref<PullTask | null>(null)
const confirmVisible = ref(false)

/** 来源展示名。 */
const sourceLabel = computed(() =>
  task.value?.source === 'modelscope' ? 'ModelScope' : 'HuggingFace'
)
const loading = ref(true)
const failed = ref(false)
const events = ref<string[]>([])
const autoScroll = ref(true)
const logBox = ref<HTMLElement | null>(null)

const fileColumns: ColumnDef<TaskFile>[] = [
  { key: 'filename', label: tt('pullTask.fileName', '文件'), minWidth: 220 },
  { key: 'size', label: tt('baseModel.size', '大小'), width: 120, formatter: (v) => formatBytes(v as number) },
  { key: 'status', label: tt('common.status', '状态'), width: 120 }
]

const liveFiles = ref<TaskFile[]>([])
const files = computed<TaskFile[]>(() => (liveFiles.value.length ? liveFiles.value : (task.value?.files ?? [])))

const effectiveRate = computed(() => rate.rateOf(id.value) ?? avgRate.value)
const effectiveEta = computed(() => rate.etaOf(id.value, task.value?.totalBytes || 0) ?? avgEta.value)
const isRunning = computed(() => task.value?.status === 'running' || task.value?.status === 'pending')
/** 下载已完成但仍在校验/上传/清单阶段（字节已满、进度未 100%）。 */
const finishing = computed(() => {
  const t = task.value
  return !!t && t.status === 'running' && (t.totalBytes || 0) > 0
    && (t.downloadedBytes || 0) >= (t.totalBytes || 0) && (t.progress ?? 0) < 100
})

const elapsed = computed(() => {
  if (!task.value?.startedAt) return '-'
  const start = new Date(task.value.startedAt).getTime()
  const end = task.value.finishedAt ? new Date(task.value.finishedAt).getTime() : Date.now()
  return `${Math.max(0, Math.round((end - start) / 1000))}s`
})

const eventsData = ref<PullTaskEvent[]>([])

/** 事件名 → 展示标签。 */
function eventLabel(event: string): string {
  const map: Record<string, [string, string]> = {
    submit: ['pullTask.created', '创建'],
    accept: ['pullTask.started', '开始'],
    progress: ['pullTask.progressEvent', '进度'],
    complete: ['pullTask.finished', '完成'],
    fail: ['pullTask.failed', '失败'],
    cancel: ['pullTask.cancelled', '取消'],
    pause: ['pullTask.paused', '暂停'],
    resume: ['pullTask.resumed', '恢复'],
    retry: ['pullTask.retried', '重试'],
    retry_exhausted: ['pullTask.abandoned', '放弃']
  }
  const hit = map[event]
  return hit ? tt(hit[0], hit[1]) : event
}

const timeline = computed<TimelineItem[]>(() => {
  const t = task.value
  // 有真实事件则以其构建时间线
  if (eventsData.value.length) {
    return eventsData.value.map((e, i) => ({
      label: eventLabel(e.event),
      time: e.createdAt ? formatDate(e.createdAt, { withSeconds: true }) : undefined,
      status: (i === eventsData.value.length - 1 && isRunning.value ? 'active' : 'done')
    }))
  }
  return [
    { label: tt('pullTask.created', '创建'), time: formatDate(t?.createdAt), status: t ? 'done' : 'pending' },
    { label: tt('pullTask.started', '开始'), time: t?.startedAt ? formatDate(t.startedAt) : undefined, status: t?.startedAt ? (isRunning.value ? 'active' : 'done') : 'pending' },
    { label: tt('pullTask.finished', '结束'), time: t?.finishedAt ? formatDate(t.finishedAt) : undefined, status: t?.finishedAt ? 'done' : 'pending' }
  ]
})

let pollTimer: ReturnType<typeof setInterval> | null = null
/** 实时文件列举节流（避免轮询期间反复全量递归列举 MinIO 对象）。 */
let lastLiveFilesAt = 0

async function load(): Promise<void> {
  try {
    const data = await getPullTask(id.value)
    if (data.status !== 'failed' && data.status !== 'abandoned') data.errorMessage = ''
    const prev = task.value?.status
    task.value = data
    if (prev && prev !== data.status) {
      announce(tt('pullTask.announce', '拉取任务 {id}：{status}', { id: String(data.id).slice(-6), status: pullStatusLabel(data.status) }))
    }
    try {
      eventsData.value = await listPullTaskEvents(id.value)
    } catch { /* 事件可选 */ }
    if (data.status === 'running' || data.status === 'paused') rate.track(data.id, freshBytes(data.downloadedBytes, data.reusedBytes))
    // 均值速率/剩余（新鲜字节口径，排除复用；剩余按未下载量）
    avgRate.value = avgRateBps(data.downloadedBytes, data.reusedBytes, data.startedAt)
    avgEta.value = avgEtaSeconds(data.downloadedBytes, data.totalBytes, data.reusedBytes, data.startedAt)
    events.value.push(`[${formatDate(new Date().toISOString(), { withSeconds: true })}] phase=${data.status} progress=${data.progress}% files=${data.completedFiles}/${data.totalFiles}`)
    // 实时列举 MinIO 已上传文件（拉取中即可见）；节流 10s，避免每次轮询全量递归列举
    if (Date.now() - lastLiveFilesAt > 10_000) {
      lastLiveFilesAt = Date.now()
      try {
        const listed = await listBaseModelFiles(String(data.baseModelId))
        liveFiles.value = listed.map((f) => ({ filename: f.name, size: f.size, status: 'completed' as const }))
      } catch { /* 忽略：沿用任务内文件明细 */ }
    }
    failed.value = false
    if (data.status === 'succeeded' || data.status === 'cancelled' || data.status === 'abandoned') stopPolling()
    void scrollLog()
  } catch (e) {
    failed.value = true
    if (import.meta.env.DEV) console.warn('[PULL-TASK] load failed:', (e as Error).message)
  } finally {
    loading.value = false
  }
}

const timelineRef = ref<HTMLElement | null>(null)
function scrollToTimeline(): void {
  timelineRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

function startPolling(): void {
  if (pollTimer) return
  pollTimer = setInterval(() => {
    if (!document.hidden && isRunning.value) void load()
  }, 2000)
}
function stopPolling(): void {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}
function onVisibility(): void {
  if (document.hidden) stopPolling()
  else startPolling()
}

async function scrollLog(): Promise<void> {
  if (!autoScroll.value) return
  await nextTick()
  if (logBox.value) logBox.value.scrollTop = logBox.value.scrollHeight
}

async function onCancel(): Promise<void> {
  try {
    await cancelPullTask(id.value)
    toast.success(tt('pullTask.cancelled', '任务已取消'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function onPause(): Promise<void> {
  try { await pausePullTask(id.value); if (task.value) task.value.status = 'paused'; toast.success(tt('baseModel.paused', '已暂停')); await load() } catch (e) { toast.error((e as Error).message) }
}
async function onResume(): Promise<void> {
  try { await resumePullTask(id.value); if (task.value) task.value.status = 'running'; toast.success(tt('baseModel.resumed', '已恢复')); await load() } catch (e) { toast.error((e as Error).message) }
}
async function onRepoPull(): Promise<void> {
  const t = task.value
  if (!t) return
  try { await pullBaseModel(String(t.baseModelId), {}); toast.success(tt('baseModel.pullCreated', '拉取任务已创建')) } catch (e) { toast.error((e as Error).message) }
}
function onDelete(): void {
  confirmVisible.value = true
}
async function doDelete(): Promise<void> {
  confirmVisible.value = false
  try { await deletePullTask(id.value); toast.success(tt('common.delete', '删除') + ' OK'); void router.push('/pull-tasks') } catch (e) { toast.error((e as Error).message) }
}
const showPause = computed(() => canPausePull(task.value?.status))
const showResume = computed(() => canResumePull(task.value?.status))
const showCancel = computed(() => canCancelPull(task.value?.status))
const showRetry = computed(() => canRetryPull(task.value?.status))
const showRepoPull = computed(() => canRepoPull(task.value?.status))
const showAutoRetry = computed(() => isPullFailed(task.value?.status))

async function onRetry(): Promise<void> {
  const t = task.value
  if (!t) return
  try {
    // 复用同任务（保留进度/staging），不新建任务
    await retryPullTask(t.id)
    toast.success(tt('baseModel.retrySubmitted', '已重试，复用原任务继续拉取'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

watch(task, () => void scrollLog())

onMounted(() => {
  void load()
  startPolling()
  document.addEventListener('visibilitychange', onVisibility)
})
onBeforeUnmount(() => {
  stopPolling()
  document.removeEventListener('visibilitychange', onVisibility)
})
</script>

<template>
  <div>
    <ErrorState v-if="failed && !loading" @retry="load" />

    <template v-else>
      <PageHeader :title="`${tt('pullTask.detailTitle', '拉取任务')} / ${id}`" :breadcrumb="[{ label: tt('pullTask.title', '拉取任务'), to: '/pull-tasks' }, { label: id }]">
        <template #actions>
          <StatusTag v-if="task" :status="task.status" type="pull-task" />
          <span v-if="showAutoRetry" class="muted auto-retry">{{ tt('pullTask.autoRetrying', '自动重试中') }}</span>
          <button v-if="showRepoPull" class="btn btn--primary" type="button" @click="onRepoPull">
            <PhArrowsClockwise :size="15" /> {{ tt('baseModel.rerun', '重新运行') }}
          </button>
          <button v-if="showRetry" class="btn btn--primary" type="button" @click="onRetry">
            <PhArrowClockwise :size="15" /> {{ tt('baseModel.retry', '重试') }}
          </button>
          <button v-if="showPause" class="btn" type="button" @click="onPause"><PhPause :size="15" /> {{ tt('baseModel.pause', '暂停') }}</button>
          <button v-if="showResume" class="btn" type="button" @click="onResume"><PhPlay :size="15" /> {{ tt('baseModel.resume', '恢复') }}</button>
          <button v-if="showCancel" class="btn btn--danger" type="button" @click="onCancel"><PhX :size="15" /> {{ tt('baseModel.cancel', '取消') }}</button>
          <span v-if="showRepoPull || showRetry || showPause || showResume || showCancel" class="actions-sep" aria-hidden="true"></span>
          <button class="btn btn--danger" type="button" @click="onDelete"><PhTrash :size="15" /> {{ tt('common.delete', '删除') }}</button>
        </template>
      </PageHeader>

      <section class="overview" :class="task ? ['overview--accent', `tone-${pullTaskTone(task.status)}`] : []">
        <div v-if="task">
          <ProgressBar :value="task.progress" :status="task.status" :height="10" />
          <div class="overview__metrics">
            <StatusChip :label="`${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}`" tone="neutral" />
            <StatusChip :label="`${tt('pullTask.elapsed', '已用')} ${elapsed}`" tone="neutral" />
            <StatusChip :label="`${tt('pullTask.files', '文件')} ${task.completedFiles}/${task.totalFiles}`" tone="neutral" />
            <StatusChip v-if="finishing" :label="tt('pullTask.finishing', '校验/上传中')" tone="info" />
            <StatusChip v-else-if="effectiveRate != null" :label="`${tt('pullTask.rate', '速率')} ${formatRate(effectiveRate)}`" tone="info" />
            <StatusChip v-if="effectiveEta != null" :label="`${tt('pullTask.eta', '剩余')} ${formatDuration(effectiveEta)}`" tone="neutral" />
            <StatusChip v-if="task.retryCount" :label="tt('pullTask.retriedTimes', '已重试 {n} 次', { n: task.retryCount })" tone="warning" />
            <StatusChip :label="`${tt('pullTask.sourceLabel', '来源')} ${sourceLabel}`" tone="neutral" />
            <span class="overview__repo mono">{{ task.repoId }}{{ task.revision ? ' @ ' + task.revision : '' }}</span>
          </div>
          <StatusHint
            v-if="task.status === 'failed' && task.errorMessage"
            class="overview__hint"
            plain
            tone="danger"
            :message="readableError(task.errorMessage)"
          >
            <template #action>
              <button class="link" type="button" @click="scrollToTimeline">{{ tt('pullTask.viewLog', '查看日志') }}</button>
            </template>
          </StatusHint>
        </div>
        <div v-else class="overview__skeleton" />
      </section>

      <section ref="timelineRef" class="panel">
        <h3 class="panel__title">{{ tt('pullTask.timeline', '时间线') }}</h3>
        <Timeline :items="timeline" orientation="horizontal" />
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('pullTask.fileList', '文件列表') }}</h3>
        <DataTable
          :columns="fileColumns"
          :rows="files"
          :loading="loading"
          :empty-title="tt('pullTask.noFiles', '暂无文件明细')"
          :empty-description="tt('pullTask.noFilesDesc', '阶段一由进度回执推导，明细待后端提供')"
        >
          <template #cell-status="{ value }">
            <StatusTag :status="String(value)" type="pull-task" />
          </template>
        </DataTable>
      </section>

      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('pullTask.events', '事件/日志') }}</h3>
          <label class="autoscroll">
            <input v-model="autoScroll" type="checkbox" />
            {{ tt('pullTask.autoScroll', '自动滚动') }}
          </label>
        </div>
        <pre v-if="events.length" ref="logBox" class="logbox">{{ events.join('\n') }}</pre>
        <EmptyState v-else :title="tt('pullTask.noEvents', '暂无事件')" />
      </section>
    </template>

    <ConfirmDialog
      v-model:visible="confirmVisible"
      :title="tt('pullTask.deleteTitle', '删除拉取任务')"
      :message="tt('pullTask.deleteConfirm', '仅删除任务记录（进行中会先取消），已拉取文件不受影响。')"
      danger
      @confirm="doDelete"
    />
  </div>
</template>

<style scoped>
.overview {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
  margin-bottom: var(--space-4);
}
.overview--accent { border-inline-start: 3px solid var(--color-neutral); }
.overview--accent.tone-primary { border-inline-start-color: var(--color-primary); }
.overview--accent.tone-success { border-inline-start-color: var(--color-success); }
.overview--accent.tone-warning { border-inline-start-color: var(--color-warning); }
.overview--accent.tone-danger { border-inline-start-color: var(--color-danger); }
.overview__metrics {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-3);
  color: var(--text-secondary);
  font-size: var(--fs-body);
}
.overview__repo { color: var(--text-tertiary); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-small); }
.actions-sep { display: inline-block; width: 1px; height: 22px; background: var(--border); }
.overview__error {
  color: var(--color-danger);
  margin: var(--space-2) 0 0;
}
.overview__skeleton {
  height: 40px;
  border-radius: var(--radius-md);
  background: var(--bg-skeleton);
}
.grid {
  display: grid;
  grid-template-columns: 280px 1fr;
  gap: var(--space-4);
  margin-bottom: var(--space-4);
}
.panel {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
}
.panel__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.panel__title {
  margin: 0 0 var(--space-3);
  font-size: var(--fs-h3);
}
.panel__head .panel__title {
  margin-bottom: 0;
}
.autoscroll {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  color: var(--text-secondary);
  font-size: var(--fs-small);
}
.logbox {
  margin: var(--space-3) 0 0;
  max-height: 260px;
  overflow: auto;
  padding: var(--space-3);
  background: var(--bg-muted);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-mono);
  color: var(--text-secondary);
  white-space: pre-wrap;
}
.btn {
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  cursor: pointer;
}
.btn--danger {
  background: var(--color-danger);
  border-color: var(--color-danger);
  color: #fff;
}
.auto-retry { font-size: var(--fs-small); }
</style>
