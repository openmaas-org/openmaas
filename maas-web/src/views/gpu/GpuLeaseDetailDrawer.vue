<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 租约右侧详情抽屉：概览、闭环时间线、进程证据。 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowsClockwise, PhCheckCircle, PhX, PhXCircle } from '@phosphor-icons/vue'
import { ackGpuLease, cancelGpuLease, getGpuLease, getGpuLeaseTimeline, type GpuEvent, type GpuLease } from '@/api/gpu'
import { useLocale } from '@/composables/useLocale'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; leaseId?: string }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'changed'): void }>()
const toast = useToast()
const router = useRouter()
const { formatBytes, formatDate } = useLocale()
const MIB = 1024 * 1024
const loading = ref(false)
const failed = ref('')
const lease = ref<GpuLease | null>(null)
const timeline = ref<GpuEvent[]>([])
const tab = ref<'overview' | 'timeline'>('overview')
/** 任务提示词是否展开；默认折叠，避免挤占概览空间。 */
const promptExpanded = ref(false)
const seq = ref(0)

/** 生命周期阶段文案。 */
const PHASES: Record<string, string> = {
  requested: '已申请', queued: '排队中', promoted: '出队', reserved: '已分配',
  load_started: '开始加载', loaded: '已加载', heartbeat: '心跳',
  release_requested: '请求释放', release_observed: '观察到释放',
  released: '已释放', released_verified: '释放已确认', orphaned: '孤儿',
  orphan_acked: '孤儿已确认', cancelled: '已取消', lease_timeout: '排队超时',
  resident_loaded: '模型开始驻留', resident_unloaded: '模型已卸载'
}

/** 状态文案。 */
const STATES: Record<string, string> = {
  QUEUED: '排队中', RESERVED: '已分配', RUNNING: '运行中', RELEASING: '释放确认中',
  ORPHANED: '需确认', RELEASED: '已结束', CANCELLED: '已取消', EXPIRED: '已过期'
}

const phaseLabel = (phase?: string): string => tt(`gpu.phase.${phase}`, PHASES[phase || ''] || phase || '—')
const stateLabel = (state?: string): string => tt(`gpu.leaseState.${state}`, STATES[state || ''] || state || '—')
const leaseSize = (mb?: number | null): string => mb == null ? '—' : formatBytes(Number(mb) * MIB)
const safeDate = (v?: string): string => v ? formatDate(v) : '—'

/** 从事件详情中提取最近一次 PID/容器证据。 */
const processEvidence = computed(() => {
  const rows: Array<{ phase: string; pids: string; container: string; time?: string }> = []
  for (const event of timeline.value) {
    const detail = event.detail || {}
    const pids = Array.isArray(detail.pids) ? detail.pids.join(', ') : ''
    const container = typeof detail.containerName === 'string' ? detail.containerName : ''
    if (pids || container) rows.push({ phase: phaseLabel(event.phase), pids, container, time: event.createdAt })
  }
  return rows
})

const isClosed = computed(() => lease.value?.state === 'RELEASED')
const isAttention = computed(() => lease.value?.state === 'ORPHANED' || lease.value?.state === 'RELEASING')
const task = computed(() => lease.value?.taskContext)
const taskProgress = computed(() => {
  const value = task.value?.progress
  return value == null ? null : Math.max(0, Math.min(100, value))
})
const runSeconds = computed(() => {
  const item = lease.value
  if (!item?.createdAt || item.state === 'QUEUED') return 0
  return Math.max(0, Math.round((Date.now() - new Date(item.createdAt).getTime()) / 1000))
})
const budgetCost = computed(() => {
  if (!lease.value || runSeconds.value === 0) return '—'
  return `${((Number(lease.value.requiredMb) / 1024) * runSeconds.value / 3600).toFixed(2)} GiB·h`
})
const actualCost = computed(() => {
  if (!lease.value || lease.value.actualMb == null || runSeconds.value === 0) return '—'
  return `${((Number(lease.value.actualMb) / 1024) * runSeconds.value / 3600).toFixed(2)} GiB·h`
})
const taskStarted = computed(() => task.value?.startedAt)
const taskUpdated = computed(() => task.value?.updatedAt)
const taskContextAge = computed(() => {
  if (!taskUpdated.value) return ''
  const seconds = Math.max(0, Math.round((Date.now() - new Date(taskUpdated.value).getTime()) / 1000))
  return seconds < 60 ? tt('gpu.duration.secondsAgo', '{n}s 前', { n: seconds }) : tt('gpu.duration.minutesAgo', '{n}m 前', { n: Math.floor(seconds / 60) })
})
const taskContextStale = computed(() => !task.value?.finishedAt
  && !!taskUpdated.value && Date.now() - new Date(taskUpdated.value).getTime() > 120_000)
const taskRunSeconds = computed(() => {
  if (!taskStarted.value) return 0
  return Math.max(0, Math.round((Date.now() - new Date(taskStarted.value).getTime()) / 1000))
})
const taskRunLabel = computed(() => {
  const seconds = taskRunSeconds.value
  if (!seconds) return '—'
  const minutes = Math.floor(seconds / 60)
  return minutes < 60 ? tt('gpu.duration.minutes', '{n} 分钟', { n: minutes }) : tt('gpu.duration.hoursMinutes', '{h} 小时 {m} 分钟', { h: Math.floor(minutes / 60), m: minutes % 60 })
})
const taskActualMb = computed(() => task.value?.actualVramMb ?? lease.value?.actualMb)
const taskCostReliable = computed(() => lease.value?.leaseType === 'TASK'
  || taskActualMb.value != null)
const taskBudgetCost = computed(() => {
  if (!lease.value || !taskCostReliable.value || taskRunSeconds.value === 0) return '—'
  return `${((Number(lease.value.requiredMb) / 1024) * taskRunSeconds.value / 3600).toFixed(2)} GiB·h`
})
const taskActualCost = computed(() => {
  if (taskActualMb.value == null || taskRunSeconds.value === 0) return '—'
  return `${((Number(taskActualMb.value) / 1024) * taskRunSeconds.value / 3600).toFixed(2)} GiB·h`
})
const runLabel = computed(() => {
  const seconds = runSeconds.value
  if (!seconds) return '—'
  const minutes = Math.floor(seconds / 60)
  return minutes < 60 ? tt('gpu.duration.minutes', '{n} 分钟', { n: minutes }) : tt('gpu.duration.hoursMinutes', '{h} 小时 {m} 分钟', { h: Math.floor(minutes / 60), m: minutes % 60 })
})

/** 打开任务详情页。 */
function openTask(): void {
  if (task.value?.refUrl) void router.push(task.value.refUrl)
}

/** 加载租约与时间线。 */
async function load(): Promise<void> {
  if (!props.visible || !props.leaseId) return
  const current = ++seq.value
  loading.value = true
  failed.value = ''
  try {
    const [item, events] = await Promise.all([
      getGpuLease(props.leaseId),
      getGpuLeaseTimeline(props.leaseId).catch(() => [])
    ])
    if (current !== seq.value) return
    lease.value = item
    timeline.value = events
  } catch (e) {
    if (current === seq.value) failed.value = (e as Error).message
  } finally {
    if (current === seq.value) loading.value = false
  }
}

/** 取消排队中的租约；只放弃未开始的准入。 */
async function cancelQueued(): Promise<void> {
  if (!lease.value) return
  if (!window.confirm(tt('gpu.cancelQueueConfirm', '确认取消租约 {id} 的排队？不会影响已运行任务。', { id: lease.value.id }))) return
  try {
    await cancelGpuLease(lease.value.id)
    toast.success(tt('gpu.cancelQueueSuccess', '已取消排队'))
    emit('changed')
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 标记异常租约为已释放；只更新租约，不终止进程。 */
async function ackOrphan(): Promise<void> {
  if (!lease.value) return
  const reason = window.prompt(tt('gpu.orphanAckReason', '请输入标记原因（例如：已确认进程释放）'))
  if (reason == null) return
  if (!reason.trim()) {
    toast.error(tt('gpu.orphanAckReasonRequired', '请填写确认原因'))
    return
  }
  try {
    await ackGpuLease(lease.value.id, reason.trim())
    toast.success(tt('gpu.orphanAckSuccess', '租约已标记为已释放'))
    emit('changed')
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** Esc 关闭。 */
function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape' && props.visible) emit('close')
}

watch(() => [props.visible, props.leaseId], (open) => {
  if (open[0]) {
    tab.value = 'overview'
    promptExpanded.value = false
    lease.value = null
    timeline.value = []
    void load()
    window.addEventListener('keydown', onKey)
  } else {
    window.removeEventListener('keydown', onKey)
  }
}, { immediate: true })
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))
</script>

<template>
  <Teleport to="body">
    <Transition name="drawer">
      <div v-if="visible" class="drawer-root">
        <div class="drawer-backdrop" @click="emit('close')" />
        <aside class="drawer" role="dialog" aria-modal="true" :aria-label="tt('gpu.leaseDetail', '租约详情')">
          <header class="drawer__head">
            <div>
              <div class="drawer__eyebrow">{{ tt('gpu.leaseDetail', '租约详情') }}</div>
              <h2 class="drawer__title">{{ lease?.taskId || leaseId }}</h2>
            </div>
            <div class="drawer__actions">
              <button class="icon-btn" type="button" :title="tt('common.refresh', '刷新')" @click="load">
                <PhArrowsClockwise :size="17" />
              </button>
              <button class="icon-btn" type="button" :title="tt('common.close', '关闭')" @click="emit('close')">
                <PhX :size="18" />
              </button>
            </div>
          </header>

          <div v-if="loading" class="drawer__state">{{ tt('common.loading', '加载中...') }}</div>
          <div v-else-if="failed" class="drawer__state is-error">
            {{ failed }}
            <button class="link" type="button" @click="load">{{ tt('common.retry', '重试') }}</button>
          </div>

          <template v-else-if="lease">
            <div class="drawer__summary" :class="{ 'is-attention': isAttention, 'is-closed': isClosed }">
              <span class="state-dot" />
              <strong>{{ stateLabel(lease.state) }}</strong>
              <span class="drawer__summary-text">
                {{ lease.runtimeType || '—' }} · {{ lease.nodeId || '—' }} / GPU{{ lease.deviceIndex }}
              </span>
              <span v-if="isClosed" class="closed-mark"><PhCheckCircle :size="15" /> {{ tt('gpu.closedLoop', '已闭环') }}</span>
            </div>

            <section v-if="task" class="task-context">
              <div class="task-context__head">
                <div>
                  <h3 class="task-context__title">{{ task.title }}</h3>
                  <p v-if="task.subtitle" class="task-context__prompt"
                    :class="{ 'is-expanded': promptExpanded }">{{ task.subtitle }}</p>
                  <button v-if="task.subtitle && task.subtitle.length > 120" class="link task-context__toggle"
                    type="button" :aria-expanded="promptExpanded" @click="promptExpanded = !promptExpanded">
                    {{ promptExpanded ? tt('gpu.promptCollapse', '收起提示词') : tt('gpu.promptExpand', '展开提示词') }}
                  </button>
                </div>
                <span v-if="task.phase" class="task-context__phase">{{ task.phase }}</span>
              </div>
              <div v-if="taskProgress != null" class="task-context__progress">
                <span class="task-context__bar"><i :style="{ width: taskProgress + '%' }" /></span>
                <span>{{ taskProgress }}%</span>
              </div>
              <dl v-if="task.facts && Object.keys(task.facts).length" class="task-context__facts">
                <div v-for="(value, key) in task.facts" :key="key">
                  <dt>{{ key }}</dt><dd>{{ value || '—' }}</dd>
                </div>
              </dl>
              <div class="task-context__meta">
                {{ tt('gpu.taskStarted', '任务开始') }} {{ safeDate(taskStarted) }} ·
                {{ tt('gpu.taskRunning', '已运行') }} {{ taskRunLabel }} ·
                {{ tt('gpu.taskUpdated', '最近更新') }} {{ safeDate(taskUpdated) }}
                <span v-if="taskContextAge" :class="{ stale: taskContextStale }">
                  · {{ tt('gpu.taskContextAge', '上下文') }} {{ taskContextAge }}
                  <template v-if="taskContextStale">（{{ tt('gpu.taskStale', '可能过期') }}）</template>
                </span>
              </div>
              <div class="task-context__cost">
                {{ tt('gpu.taskBudgetCost', '任务预算消耗') }} {{ taskBudgetCost }}
                · {{ tt('gpu.taskActualCost', '任务实际消耗') }} {{ taskActualCost }}
                <span v-if="!taskCostReliable" class="muted">· {{ tt('gpu.taskCostUnreported', '驻留租约未上报单任务占用') }}</span>
              </div>
              <div v-if="task.actualVramMb != null || task.peakVramMb != null" class="task-context__cost">
                {{ tt('gpu.taskActualVram', '实际显存') }} {{ task.actualVramMb == null ? '—' : `${task.actualVramMb} MiB` }}
                · {{ tt('gpu.taskPeakVram', '峰值显存') }} {{ task.peakVramMb == null ? '—' : `${task.peakVramMb} MiB` }}
              </div>
              <button v-if="task.refUrl" class="link" type="button" @click="openTask">
                {{ tt('gpu.openTask', '打开任务详情') }} →
              </button>
            </section>

            <div class="drawer__tabs">
              <button class="drawer__tab" :class="{ 'is-active': tab === 'overview' }" @click="tab = 'overview'">
                {{ tt('gpu.overview', '概览') }}
              </button>
              <button class="drawer__tab" :class="{ 'is-active': tab === 'timeline' }" @click="tab = 'timeline'">
                {{ tt('gpu.timeline', '时间线') }} <span class="count">{{ timeline.length }}</span>
              </button>
            </div>

            <div v-if="tab === 'overview'" class="drawer__body">
              <dl class="kv">
                <div><dt>{{ tt('gpu.task', '任务') }}</dt><dd class="mono">{{ lease.taskId || '—' }}</dd></div>
                <div><dt>Worker</dt><dd class="mono">{{ lease.workerId || '—' }}</dd></div>
                <div><dt>{{ tt('gpu.runtimeTypeLabel', '运行时') }}</dt><dd>{{ lease.runtimeType || '—' }}</dd></div>
                <div><dt>{{ tt('gpu.leaseType', '类型') }}</dt><dd>{{ lease.leaseType || 'TASK' }}</dd></div>
                <div><dt>{{ tt('gpu.node', '节点') }}</dt><dd class="mono">{{ lease.nodeId || '—' }}</dd></div>
                <div><dt>{{ tt('gpu.device', 'GPU') }}</dt><dd>{{ lease.deviceIndex }}</dd></div>
                <div><dt>{{ tt('gpu.leaseBudget', '显存预算') }}</dt><dd>{{ leaseSize(lease.requiredMb) }}</dd></div>
                <div><dt>{{ tt('gpu.leaseActual', '租约实际') }}</dt><dd>{{ lease.actualMb == null ? tt('gpu.notReported', '未上报') : leaseSize(lease.actualMb) }}</dd></div>
                <div><dt>{{ tt('gpu.deviceUsage', '设备占用') }}</dt><dd>{{ lease.deviceUsedMb == null ? '—' : `${leaseSize(lease.deviceUsedMb)} / ${leaseSize(lease.deviceTotalMb ?? 0)}` }}</dd></div>
                <div><dt>{{ tt('gpu.rentalRuntime', '租约已运行') }}</dt><dd>{{ runLabel }}</dd></div>
                <div><dt>{{ tt('gpu.rentalBudgetCost', '租约预算消耗') }}</dt><dd>{{ budgetCost }}</dd></div>
                <div><dt>{{ tt('gpu.rentalActualCost', '租约实际消耗') }}</dt><dd>{{ actualCost }}</dd></div>
                <div><dt>{{ tt('gpu.leaseObserved', '实际释放') }}</dt><dd>{{ leaseSize(lease.observedMb) }}</dd></div>
                <div><dt>{{ tt('gpu.leaseBaseline', '释放基线') }}</dt><dd>{{ leaseSize(lease.releaseBaselineMb) }}</dd></div>
                <div><dt>{{ tt('gpu.priority', '优先级') }}</dt><dd>{{ lease.priority }}</dd></div>
                <div><dt>{{ tt('gpu.queueWait', '排队') }}</dt><dd>{{ safeDate(lease.queuedAt) }}</dd></div>
                <div><dt>{{ tt('gpu.heartbeat', '心跳') }}</dt><dd>{{ safeDate(lease.heartbeatAt) }}</dd></div>
                <div><dt>PID</dt><dd class="mono">{{ lease.ownerPid ?? '—' }}</dd></div>
                <div><dt>Container</dt><dd class="mono">{{ lease.containerId || '—' }}</dd></div>
                <div><dt>{{ tt('gpu.leaseUpdated', '最近对账') }}</dt><dd>{{ safeDate(lease.lastVerifiedAt) }}</dd></div>
              </dl>

              <section class="evidence">
                <h3>{{ tt('gpu.processEvidence', '进程证据') }}</h3>
                <div v-if="processEvidence.length" class="evidence__list">
                  <div v-for="item in processEvidence" :key="item.phase + item.time" class="evidence__row">
                    <span>{{ item.phase }}</span>
                    <span class="mono">{{ item.container || '—' }}</span>
                    <span class="mono">PID {{ item.pids || '—' }}</span>
                    <span class="muted">{{ safeDate(item.time) }}</span>
                  </div>
                </div>
                <p v-else class="muted">{{ tt('gpu.noProcessEvidence', '暂无进程快照') }}</p>
              </section>

              <button v-if="lease.state === 'QUEUED'" class="btn btn--danger" type="button" @click="cancelQueued">
                <PhXCircle :size="14" /> {{ tt('gpu.cancelQueue', '取消排队') }}
              </button>
              <button v-if="lease.state === 'ORPHANED'" class="btn btn--danger" type="button" @click="ackOrphan">
                {{ tt('gpu.markReleased', '标记为已释放') }}
              </button>
            </div>

            <div v-else class="drawer__body">
              <ol v-if="timeline.length" class="timeline">
                <li v-for="(event, index) in timeline" :key="event.id" class="timeline__item"
                  :class="{ 'is-current': index === timeline.length - 1, 'is-danger': event.phase === 'orphaned' || event.phase === 'lease_timeout' }">
                  <span class="timeline__dot" />
                  <div class="timeline__content">
                    <div class="timeline__head">
                      <strong>{{ phaseLabel(event.phase) }}</strong>
                      <time>{{ safeDate(event.createdAt) }}</time>
                    </div>
                    <div v-if="event.reason" class="timeline__reason">{{ event.reason }}</div>
                    <div v-if="event.detail?.modelId" class="timeline__meta">
                      {{ tt('gpu.model', '模型') }}: {{ event.detail.modelId }}
                      <span v-if="event.detail?.observedMb != null" class="timeline__meta-sep">
                        · {{ tt('gpu.releasedVram', '释放显存') }} {{ formatBytes(Number(event.detail.observedMb) * MIB) }}
                      </span>
                    </div>
                    <div v-if="event.actor" class="timeline__meta">{{ tt('gpu.actor', '操作者') }}: {{ event.actor }}</div>
                  </div>
                </li>
              </ol>
              <p v-else class="muted">{{ tt('gpu.noTimeline', '暂无时间线（历史租约可能未关联）') }}</p>
            </div>
          </template>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.task-context { margin: 12px var(--space-5); padding: 12px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-subtle); }
.task-context__head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
.task-context__title { margin: 0; font-size: var(--fs-body); }
.task-context__prompt { display: -webkit-box; margin: 4px 0 0; overflow: hidden; color: var(--text-secondary); font-size: var(--fs-small); line-height: 1.45; white-space: pre-wrap; overflow-wrap: anywhere; -webkit-box-orient: vertical; -webkit-line-clamp: 2; }
.task-context__prompt.is-expanded { display: block; max-height: 30vh; overflow: auto; -webkit-line-clamp: unset; }
.task-context__toggle { margin-top: 2px; padding: 0; font-size: var(--fs-caption); }
.task-context__phase { flex: none; padding: 2px 7px; border-radius: 999px; background: var(--bg-surface); color: var(--text-tertiary); font-size: var(--fs-caption); }
.task-context__progress { display: flex; align-items: center; gap: 8px; margin-top: 10px; color: var(--text-secondary); font-size: var(--fs-caption); }
.task-context__bar { flex: 1; height: 5px; overflow: hidden; border-radius: 999px; background: var(--border); }
.task-context__bar i { display: block; height: 100%; background: var(--color-primary); }
.task-context__meta { margin: 10px 0 4px; color: var(--text-tertiary); font-size: var(--fs-caption); }
.task-context__cost { margin-bottom: 4px; color: var(--text-secondary); font-size: var(--fs-caption); }
.task-context__meta .stale { color: var(--color-warning); }
.task-context__facts { display: flex; flex-wrap: wrap; gap: 6px 18px; margin: 10px 0 0; font-size: var(--fs-caption); }
.task-context__facts div { display: flex; gap: 5px; }
.task-context__facts dt { color: var(--text-tertiary); }
.task-context__facts dd { margin: 0; color: var(--text-primary); }
.drawer-root { position: fixed; inset: 0; z-index: 1300; }
.drawer-backdrop { position: absolute; inset: 0; background: rgba(0, 0, 0, 0.25); }
.drawer { position: absolute; top: 0; right: 0; display: flex; flex-direction: column; width: min(560px, 100vw); height: 100%; background: var(--bg-surface); border-left: 1px solid var(--border); box-shadow: -12px 0 32px rgba(0,0,0,0.18); }
.drawer__head { display: flex; align-items: flex-start; justify-content: space-between; gap: var(--space-3); padding: var(--space-4) var(--space-5); border-bottom: 1px solid var(--border); }
.drawer__eyebrow { color: var(--text-tertiary); font-size: var(--fs-caption); }
.drawer__title { margin: 2px 0 0; font-size: var(--fs-h4); word-break: break-all; }
.drawer__actions { display: flex; gap: var(--space-1); }
.icon-btn { border: 0; background: transparent; color: var(--text-secondary); cursor: pointer; padding: 4px; border-radius: var(--radius-sm); }
.icon-btn:hover { background: var(--bg-hover); color: var(--text-primary); }
.drawer__state { padding: var(--space-6); color: var(--text-secondary); }
.drawer__state.is-error { color: var(--color-danger); }
.drawer__summary { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-2); padding: var(--space-3) var(--space-5); background: var(--bg-subtle); color: var(--text-secondary); }
.drawer__summary.is-attention { background: color-mix(in srgb, var(--color-warning) 12%, var(--bg-surface)); }
.drawer__summary.is-closed { background: color-mix(in srgb, var(--color-success) 10%, var(--bg-surface)); }
.drawer__summary strong { color: var(--text-primary); }
.drawer__summary-text { font-size: var(--fs-small); }
.state-dot { width: 8px; height: 8px; border-radius: 50%; background: var(--color-primary); }
.is-attention .state-dot { background: var(--color-warning); }
.is-closed .state-dot { background: var(--color-success); }
.closed-mark { display: inline-flex; align-items: center; gap: 4px; color: var(--color-success); font-size: var(--fs-small); }
.drawer__tabs { display: flex; gap: var(--space-1); padding: 0 var(--space-5); border-bottom: 1px solid var(--border); }
.drawer__tab { padding: var(--space-2) var(--space-3); border: 0; border-bottom: 2px solid transparent; background: none; color: var(--text-secondary); cursor: pointer; }
.drawer__tab.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: var(--fw-medium); }
.count { display: inline-block; margin-inline-start: 4px; padding: 0 5px; border-radius: 999px; background: var(--bg-hover); font-size: var(--fs-caption); }
.drawer__body { flex: 1; overflow: auto; padding: var(--space-4) var(--space-5); }
.kv { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-3); margin: 0; }
.kv dt { color: var(--text-tertiary); font-size: var(--fs-caption); }
.kv dd { margin: 2px 0 0; color: var(--text-primary); font-size: var(--fs-small); word-break: break-all; }
.mono { font-family: var(--font-mono, monospace); }
.muted { color: var(--text-secondary); }
.evidence { margin-top: var(--space-5); }
.evidence h3 { margin: 0 0 var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.evidence__list { display: flex; flex-direction: column; }
.evidence__row { display: grid; grid-template-columns: 0.9fr 1.2fr 1fr 0.9fr; gap: var(--space-2); padding: var(--space-1) 0; border-bottom: 1px solid var(--border); font-size: var(--fs-caption); }
.timeline { list-style: none; margin: 0; padding: 0; }
.timeline__item { position: relative; padding: 0 0 var(--space-4) 22px; border-left: 1px solid var(--border); margin-left: 4px; }
.timeline__item:last-child { border-left-color: transparent; }
.timeline__dot { position: absolute; left: -5px; top: 4px; width: 9px; height: 9px; border-radius: 50%; background: var(--color-primary); border: 2px solid var(--bg-surface); }
.timeline__item.is-current .timeline__dot { box-shadow: 0 0 0 3px color-mix(in srgb, var(--color-primary) 20%, transparent); }
.timeline__item.is-danger .timeline__dot { background: var(--color-danger); }
.timeline__head { display: flex; align-items: baseline; justify-content: space-between; gap: var(--space-2); }
.timeline__head time { color: var(--text-tertiary); font-size: var(--fs-caption); white-space: nowrap; }
.timeline__reason { margin-top: 2px; color: var(--text-secondary); font-size: var(--fs-small); }
.timeline__meta-sep { color: var(--text-tertiary); }
.timeline__meta { margin-top: 2px; color: var(--text-tertiary); font-size: var(--fs-caption); }
.btn--danger { margin-top: var(--space-5); border-color: var(--color-danger); color: var(--color-danger); }
.link { border: 0; background: none; color: var(--color-primary); cursor: pointer; }
.drawer-enter-active, .drawer-leave-active { transition: opacity 0.18s ease; }
.drawer-enter-from, .drawer-leave-to { opacity: 0; }
.drawer-enter-active .drawer, .drawer-leave-active .drawer { transition: transform 0.18s ease; }
.drawer-enter-from .drawer, .drawer-leave-to .drawer { transform: translateX(100%); }
</style>
