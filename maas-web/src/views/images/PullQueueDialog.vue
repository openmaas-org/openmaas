<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 拉取队列：悬浮窗（可拖动/缩放/最大化/最小化）+ 多选批量操作 + 清理。 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowClockwise } from '@phosphor-icons/vue'
import { usePullQueueStore } from '@/stores/pullQueue'
import {
  cancelPullBaseImage, cleanupPullTasks, cleanupSelectedPullTasks, cancelPullTasks, listPullTasks, pausePullTasks,
  pausePullBaseImage, retryPullTasks, retryPullTask, type PullTaskItem
} from '@/api/images'
import { FloatingPanel, InfoHint, ProgressBar, SearchInput } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useProgressRate } from '@/composables/useProgressRate'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{ (e: 'close'): void }>()
const router = useRouter()
const toast = useToast()
const { formatBytes, formatRate, formatDuration } = useLocale()
const progressRate = useProgressRate()

const tasks = ref<PullTaskItem[]>([])
const selected = ref<string[]>([])
const statusFilter = ref('')
const keyword = ref('')
const queue = usePullQueueStore()
const minimized = computed({ get: () => queue.minimized, set: (v: boolean) => { queue.minimized = v } })
let timer: ReturnType<typeof setInterval> | null = null

/** 终态（不可恢复）任务。 */
function isTerminal(t: PullTaskItem): boolean {
  return t.status === 'succeeded' || t.status === 'failed' || t.status === 'cancelled'
}

/** 关键字过滤后的任务（按镜像名/来源）。 */
const filteredTasks = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return tasks.value
  return tasks.value.filter((t) => `${taskName(t)} ${t.sourceRef || ''} ${t.name || ''}`.toLowerCase().includes(kw))
})
const selectedTasks = computed(() => tasks.value.filter((t) => selected.value.includes(t.id)))
const canPause = computed(() => selectedTasks.value.some((t) => t.status === 'running' || t.status === 'pending'))
const canRetry = computed(() => selectedTasks.value.some((t) => t.status === 'paused' || t.status === 'failed' || t.status === 'cancelled'))
const canCancel = computed(() => selectedTasks.value.some((t) => t.status === 'running' || t.status === 'pending'))
const canDelete = computed(() => selectedTasks.value.length > 0 && selectedTasks.value.every(isTerminal))
const allSelected = computed(() => tasks.value.length > 0 && selected.value.length === tasks.value.length)

async function load(): Promise<void> {
  try {
    tasks.value = await listPullTasks({ limit: 200, status: statusFilter.value || undefined })
    for (const t of tasks.value) {
      if (t.status === 'running') progressRate.track(t.id, t.doneBytes)
      else progressRate.reset(t.id)
    }
    selected.value = selected.value.filter((id) => tasks.value.some((t) => t.id === id))
  } catch (e) { toast.error((e as Error).message) }
}
function stop(): void { if (timer) { clearInterval(timer); timer = null } }

watch(() => props.visible, (open) => {
  if (open) { minimized.value = false; void load(); timer = setInterval(load, 2000) } else { stop() }
})
onBeforeUnmount(stop)

function toggleAll(): void {
  selected.value = allSelected.value ? [] : tasks.value.map((t) => t.id)
}
function toggleOne(id: string): void {
  selected.value = selected.value.includes(id) ? selected.value.filter((x) => x !== id) : [...selected.value, id]
}
function percent(t: PullTaskItem): number {
  return t.totalBytes ? Math.round((t.doneBytes / t.totalBytes) * 100) : 0
}
/** 速率/剩余时间文案（无速率返回空）。 */
function rateText(t: PullTaskItem): string {
  const rate = progressRate.rateOf(t.id)
  if (!rate) return ''
  const eta = progressRate.etaOf(t.id, t.totalBytes)
  const parts = [formatRate(rate)]
  if (eta != null) parts.push(`${tt('images.eta', '剩余')} ${formatDuration(eta)}`)
  return parts.join(' · ')
}
/** 进度详情气泡文案。 */
function progressDetail(t: PullTaskItem): string {
  const parts = [`${formatBytes(t.doneBytes)} / ${formatBytes(t.totalBytes)}`]
  if (t.totalBytes) parts.push(`${percent(t)}%`)
  const r = rateText(t)
  if (r) parts.push(r)
  return parts.join(' · ')
}
function taskName(t: PullTaskItem): string {
  if (t.name) return t.name
  if (t.repository) return `${t.repository}:${t.tag || ''}`
  return `#${t.baseImageId}`
}

async function onPause(baseImageId: string): Promise<void> {
  try { await pausePullBaseImage(baseImageId); toast.success(tt('images.pullPaused', '已暂停（可继续）')); await load() } catch (e) { toast.error((e as Error).message) }
}
async function onRetry(id: string): Promise<void> {
  try { await retryPullTask(id); toast.success(tt('images.pullQueued', '已加入拉取队列')); await load() } catch (e) { toast.error((e as Error).message) }
}
async function onCancel(baseImageId: string): Promise<void> {
  try { await cancelPullBaseImage(baseImageId); toast.success(tt('images.pullCancelled', '已取消')); await load() } catch (e) { toast.error((e as Error).message) }
}

/** 批量操作公共执行。 */
async function runBatch(action: (ids: string[]) => Promise<number>, done: string): Promise<void> {
  const ids = selectedTasks.value.map((t) => t.id)
  if (!ids.length) return
  try {
    const n = await action(ids)
    toast.success(`${done} × ${n}`)
    selected.value = []
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
const onBatchPause = (): Promise<void> => runBatch(pausePullTasks, tt('images.pullPaused', '已暂停（可继续）'))
const onBatchRetry = (): Promise<void> => runBatch(retryPullTasks, tt('images.pullQueued', '已加入拉取队列'))
const onBatchCancel = (): Promise<void> => runBatch(cancelPullTasks, tt('images.pullCancelled', '已取消'))
const onBatchDelete = (): Promise<void> => runBatch((ids) => cleanupSelectedPullTasks(ids, false), tt('images.cleanupFinished', '清理已结束'))
const onBatchDeleteHard = (): Promise<void> => runBatch((ids) => cleanupSelectedPullTasks(ids, true), tt('images.cleanupHard', '彻底清理'))

async function onCleanup(): Promise<void> {
  try {
    const n = await cleanupPullTasks(false)
    toast.success(tt('images.cleanupDone', '已清理 {n} 条', { n: String(n) }))
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
async function onHardCleanup(): Promise<void> {
  try {
    const n = await cleanupPullTasks(true)
    toast.success(tt('images.cleanupHardDone', '已彻底清理 {n} 条', { n: String(n) }))
    await load()
  } catch (e) { toast.error((e as Error).message) }
}
</script>

<template>
  <button v-if="visible && minimized" class="queue-dock" type="button" @click="minimized = false">
    {{ tt('images.pullQueue', '拉取队列') }} ({{ tasks.length }})
  </button>

  <FloatingPanel :visible="visible" :minimized="minimized" storage-key="pull-queue"
    :title="tt('images.pullQueue', '拉取队列')" :width="1080" :height="600"
    @minimize="minimized = true" @close="emit('close')">
    <div class="queue">
      <div class="queue__bar">
        <label class="queue__all">
          <input type="checkbox" :checked="allSelected" @change="toggleAll">
          <span>{{ tt('images.selectAll', '全选') }}</span>
        </label>
        <span v-if="selected.length" class="muted">{{ tt('images.selectedCount', '已选 {n}', { n: String(selected.length) }) }}</span>
        <button class="btn btn--sm" type="button" :disabled="!canPause" @click="onBatchPause">{{ tt('images.batchPause', '批量暂停') }}</button>
        <button class="btn btn--sm" type="button" :disabled="!canRetry" @click="onBatchRetry">{{ tt('images.batchRetry', '批量重试') }}</button>
        <button class="btn btn--sm" type="button" :disabled="!canCancel" @click="onBatchCancel">{{ tt('images.batchCancel', '批量取消') }}</button>
        <button class="btn btn--sm" type="button" :disabled="!canDelete" :title="tt('images.cleanupSelectedHint', '仅从列表隐藏所选已结束任务，记录仍保留可审计')" @click="onBatchDelete">{{ tt('images.cleanupSelected', '清理所选') }}</button>
        <button class="btn btn--sm btn--danger" type="button" :disabled="!canDelete" :title="tt('images.cleanupSelectedHardHint', '永久删除所选已结束任务及其拉取日志与临时文件，不可恢复')" @click="onBatchDeleteHard">{{ tt('images.cleanupSelectedHard', '彻底删除所选') }}</button>
        <span class="spacer" />
        <SearchInput v-model="keyword" :placeholder="tt('images.searchQueue', '搜索镜像')" />
        <select v-model="statusFilter" class="select" @change="load">
          <option value="">{{ tt('common.all', '全部') }}</option>
          <option value="running">running</option>
          <option value="pending">pending</option>
          <option value="paused">paused</option>
          <option value="failed">failed</option>
          <option value="succeeded">succeeded</option>
        </select>
        <span class="cleanup-group">
          <button class="btn btn--sm" type="button" @click="onCleanup">{{ tt('images.cleanupFinished', '清理已结束') }}</button>
          <InfoHint :text="tt('images.cleanupFinishedHint', '仅从列表隐藏已结束任务，记录仍保留，可审计')" />
        </span>
        <span class="cleanup-group">
          <button class="btn btn--sm" type="button" @click="onHardCleanup">{{ tt('images.cleanupHard', '彻底清理') }}</button>
          <InfoHint :text="tt('images.cleanupHardHint', '永久删除已结束任务及其拉取日志与临时文件，不可恢复')" />
        </span>
        <button class="btn btn--sm" type="button" @click="load"><PhArrowClockwise :size="14" /></button>
      </div>

      <div class="queue__body">
        <p v-if="!tasks.length" class="muted">{{ tt('images.pullQueueEmpty', '暂无拉取任务') }}</p>
        <table v-else class="tbl">
          <thead>
            <tr>
              <th class="col-check"><input type="checkbox" :checked="allSelected" @change="toggleAll"></th>
              <th class="col-name">{{ tt('images.colImage', '镜像') }}</th>
              <th class="col-status">{{ tt('common.status', '状态') }}</th>
              <th class="col-progress">{{ tt('common.progress', '进度') }}</th>
              <th class="col-attempt">{{ tt('images.attempt', '尝试') }}</th>
              <th class="col-error">{{ tt('images.colError', '错误信息') }}</th>
              <th class="col-actions" />
            </tr>
          </thead>
          <tbody>
            <tr v-for="t in filteredTasks" :key="t.id">
              <td class="col-check"><input type="checkbox" :checked="selected.includes(t.id)" @change="toggleOne(t.id)"></td>
              <td class="col-name">
                <div class="name-wrap" :title="t.sourceRef || taskName(t)">
                  <button class="link name" type="button" :disabled="!t.baseImageId"
                    @click="queue.minimize(); router.push(`/images/base-images/${t.baseImageId}`)">{{ taskName(t) }}</button>
                  <span v-if="t.sourceRef" class="muted source">{{ t.sourceRef }}</span>
                  <span v-if="t.executorId" class="muted source">{{ tt('images.executor', '执行器') }}: {{ t.executorHost || t.executorId }}</span>
                </div>
              </td>
              <td class="col-status"><span class="pull" :class="'pull--' + t.status">{{ t.status }}</span></td>
              <td class="col-progress" :title="progressDetail(t)">
                <ProgressBar v-if="t.status === 'running' || t.status === 'pending'" :value="percent(t)" status="running" />
                <div class="muted bytes">
                  {{ formatBytes(t.doneBytes) }} / {{ formatBytes(t.totalBytes) }}<template v-if="t.totalBytes"> · {{ percent(t) }}%</template>
                </div>
                <div v-if="t.status === 'running'" class="muted rate">{{ rateText(t) || tt('images.rateCalculating', '计算中…') }}</div>
              </td>
              <td class="col-attempt">{{ t.attempts }}/{{ t.maxAttempts }}</td>
              <td class="col-error"><span v-if="t.errorMessage" class="err" :title="t.errorMessage">{{ t.errorMessage }}</span></td>
              <td class="col-actions">
                <button v-if="t.status === 'pending' || t.status === 'running'" class="link" type="button" @click="onPause(t.baseImageId)">{{ tt('images.pausePull', '暂停') }}</button>
                <button v-if="t.status === 'pending' || t.status === 'running'" class="link link--danger" type="button" @click="onCancel(t.baseImageId)">{{ tt('images.cancelPull', '取消') }}</button>
                <button v-if="t.status === 'failed' || t.status === 'cancelled' || t.status === 'paused'" class="link" type="button" @click="onRetry(t.id)">{{ tt('images.retry', '重试') }}</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </FloatingPanel>
</template>

<style scoped>
.queue { display: flex; flex-direction: column; height: 100%; min-height: 0; }
.queue__bar { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); flex-wrap: wrap; }
.queue__all { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); }
.spacer { flex: 1; }
.cleanup-group { display: inline-flex; align-items: center; gap: 2px; }
.queue__body { flex: 1; min-height: 0; overflow: auto; padding: var(--space-2) var(--space-3); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); table-layout: fixed; }
.tbl th, .tbl td { text-align: left; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); vertical-align: top; }
.col-check { width: 32px; }
.col-name { width: 240px; }
.col-status { width: 88px; }
.col-progress { width: 300px; }
.col-attempt { width: 56px; }
.col-actions { width: 140px; text-align: right; white-space: nowrap; }
.name-wrap { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.name { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.source { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: var(--fs-small); }
.bytes { font-size: var(--fs-small); }
.col-error { white-space: normal; }
.err { display: block; word-break: break-word; color: var(--color-danger); }
.muted { color: var(--text-secondary); }
.err { display: inline-block; max-width: 260px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--color-danger); }
.pull { padding: 0 6px; border-radius: 999px; border: 1px solid var(--border); }
.pull--succeeded { color: var(--color-success); border-color: var(--color-success); }
.pull--running, .pull--pending { color: var(--color-primary); border-color: var(--color-primary); }
.pull--failed, .pull--cancelled { color: var(--color-danger); border-color: var(--color-danger); }
.pull--paused { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
.rate { font-size: var(--fs-small); white-space: nowrap; }
.btn--sm { padding: 2px 8px; font-size: var(--fs-small); }
.queue-dock { position: fixed; right: var(--space-4); bottom: var(--space-4); z-index: 1200; padding: 6px 12px; border: 1px solid var(--border); border-radius: 999px; background: var(--bg-surface); color: var(--text-primary); cursor: pointer; box-shadow: var(--shadow-md, 0 4px 12px rgba(0,0,0,0.2)); }
</style>
