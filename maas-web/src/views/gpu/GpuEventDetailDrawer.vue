<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 调度事件详情：事件链、关联对象、显存证据与原始 detail。 */
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { FloatingPanel } from '@/components/common'
import { PhArrowLeft, PhArrowRight, PhCopy } from '@phosphor-icons/vue'
import type { GpuEventGroup } from '@/api/gpu'
import { useLocale } from '@/composables/useLocale'
import { useToast } from '@/composables/useToast'
import { copyText } from '@/utils/clipboard'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  visible: boolean
  group?: GpuEventGroup | null
  index: number
  count: number
  hasPrev: boolean
  hasNext: boolean
  minimized: boolean
}>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'prev'): void
  (e: 'next'): void
  (e: 'update:minimized', value: boolean): void
  (e: 'restore'): void
}>()
const router = useRouter()
const toast = useToast()
const { formatBytes, formatDate } = useLocale()
const MIB = 1024 * 1024

const TYPE_LABELS: Record<string, string> = {
  alloc: '分配', release: '释放', idle_unload: '空闲卸载', timeout_unload: '空闲超时卸载',
  wakeup: '唤醒', manual_release: '手动释放', guard_unload: 'Guard 卸载',
  cache_eviction: '缓存淘汰', observed_mismatch: '释放差异',
  resident_loaded: '模型开始驻留', resident_unloaded: '模型已卸载',
  known_resident: '已知驻留', offline: '节点离线', lease: '租约生命周期'
}
const PHASE_LABELS: Record<string, string> = {
  requested: '已申请', queued: '排队中', promoted: '出队', reserved: '已分配',
  load_started: '开始加载', loaded: '已加载', heartbeat: '心跳',
  release_requested: '请求释放', release_observed: '观察到释放',
  released: '已释放', released_verified: '释放已确认', orphaned: '孤儿',
  orphan_acked: '孤儿已确认', cancelled: '已取消', lease_timeout: '排队超时',
  resident_loaded: '模型开始驻留', resident_unloaded: '模型已卸载'
}
const DETAIL_LABELS: Record<string, string> = {
  observedMb: '观察释放', baselineMb: '释放基线', actualDropMb: '实际下降',
  residentMb: '驻留显存', peakMb: '峰值显存', requiredMb: '预算显存',
  modelId: '模型', summary: '摘要', digest: '模型 digest', result: '结果', reason: '原因',
  taskId: '任务', nodeId: '节点', workerId: 'Worker', leaseId: '租约'
}
const CONTEXT_KEYS = ['modelId', 'summary', 'result', 'reason']
const EVIDENCE_KEYS = ['residentMb', 'peakMb', 'observedMb', 'actualDropMb', 'baselineMb', 'requiredMb']

const primary = computed(() => props.group?.primary)
const typeLabel = computed(() => tt(`gpu.event.${primary.value?.type || ''}`,
  TYPE_LABELS[primary.value?.type || ''] || primary.value?.type || '—'))
const phaseLabel = computed(() => tt(`gpu.phase.${primary.value?.phase || ''}`,
  PHASE_LABELS[primary.value?.phase || ''] || primary.value?.phase || '—'))
const detailEntries = computed(() => Object.entries(primary.value?.detail || {}))
const contextRows = computed(() => detailEntries.value
  .filter(([key]) => CONTEXT_KEYS.includes(key))
  .sort(([a], [b]) => CONTEXT_KEYS.indexOf(a) - CONTEXT_KEYS.indexOf(b))
  .map(([key, value]) => ({ key, label: tt(`gpu.detail.${key}`, DETAIL_LABELS[key] || key), value: formatValue(key, value) })))
const evidenceRows = computed(() => detailEntries.value
  .filter(([key]) => EVIDENCE_KEYS.includes(key))
  .sort(([a], [b]) => EVIDENCE_KEYS.indexOf(a) - EVIDENCE_KEYS.indexOf(b))
  .map(([key, value]) => ({ key, label: tt(`gpu.detail.${key}`, DETAIL_LABELS[key] || key), value: formatValue(key, value) })))

/** detail 数值按 MiB 格式化；其他值保留 JSON 可读形式。 */
function formatValue(key: string, value: unknown): string {
  if (value == null) return '—'
  if ((key.endsWith('Mb') || key.endsWith('MB')) && typeof value === 'number' && Number.isFinite(value)) {
    return formatBytes(value * MIB)
  }
  if (typeof value === 'object') return JSON.stringify(value)
  return String(value)
}

/** 复制文本。 */
async function copy(value: unknown): Promise<void> {
  if (await copyText(typeof value === 'string' ? value : JSON.stringify(value, null, 2))) {
    toast.success(tt('common.copied', '已复制'))
  } else {
    toast.error(tt('common.copyFailed', '复制失败'))
  }
}

/** 打开关联租约。 */
function openLease(): void {
  if (!primary.value?.leaseId) return
  emit('close')
  void router.push({ path: '/gpu/allocations', query: { leaseId: primary.value.leaseId } })
}

/** 键盘翻页。 */
function onKey(e: KeyboardEvent): void {
  if (!props.visible) return
  if (e.key === 'ArrowLeft' && props.hasPrev) { e.preventDefault(); emit('prev') }
  if (e.key === 'ArrowRight' && props.hasNext) { e.preventDefault(); emit('next') }
}
onMounted(() => window.addEventListener('keydown', onKey))
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))
</script>

<template>
  <FloatingPanel :visible="visible" :minimized="minimized" storage-key="gpu-event-detail"
    :title="tt('gpu.eventDetail', '事件详情')" :width="800" :height="680"
    @close="emit('close')" @update:minimized="emit('update:minimized', $event)" @restore="emit('restore')">
    <template #actions>
      <div class="event__nav">
        <button class="icon-btn" type="button" :disabled="!hasPrev" :title="tt('gpu.prevEvent', '上一条')" @click="emit('prev')">
          <PhArrowLeft :size="16" />
        </button>
        <span class="event__counter">{{ index + 1 }} / {{ count }}</span>
        <button class="icon-btn" type="button" :disabled="!hasNext" :title="tt('gpu.nextEvent', '下一条')" @click="emit('next')">
          <PhArrowRight :size="16" />
        </button>
      </div>
    </template>
    <div v-if="primary" class="event">
      <header class="event__head">
        <div class="event__heading">
          <div class="event__eyebrow">{{ typeLabel }} · {{ phaseLabel }}</div>
          <h3 class="event__title">{{ primary.reason || typeLabel }}</h3>
          <div class="event__time">{{ formatDate(primary.createdAt) }} · {{ primary.actor || 'system' }}<span v-if="primary.source"> · {{ primary.source }}</span></div>
        </div>
        <button v-if="primary.leaseId" class="btn btn--primary" type="button" @click="openLease">{{ tt('gpu.viewLease', '查看租约') }} →</button>
      </header>

      <div class="event__body">
        <dl class="event__kv">
          <div><dt>{{ tt('gpu.eventObject', '对象') }}</dt><dd class="mono">{{ primary.taskId || primary.workerId || primary.leaseId || '—' }}</dd></div>
          <div><dt>{{ tt('gpu.node', '节点') }}</dt><dd class="mono">{{ primary.nodeHostname || primary.nodeId || '—' }}<template v-if="primary.deviceIndex != null"> / GPU{{ primary.deviceIndex }}</template></dd></div>
          <div><dt>{{ tt('gpu.lease', '租约') }}</dt><dd class="mono">{{ primary.leaseId || '—' }}</dd></div>
          <div><dt>{{ tt('gpu.worker', 'Worker') }}</dt><dd class="mono">{{ primary.workerId || '—' }}</dd></div>
          <div class="event__id-row"><dt>{{ tt('gpu.eventId', '事件 ID') }}</dt><dd class="mono">{{ primary.id }} <button class="icon-btn" type="button" :title="tt('gpu.copyEventId', '复制事件 ID')" @click="copy(primary.id)"><PhCopy :size="12" /></button></dd></div>
        </dl>

        <section v-if="contextRows.length" class="event__section">
          <h4>{{ tt('gpu.eventContext', '模型 / 摘要') }}</h4>
          <div class="event__facts">
            <div v-for="item in contextRows" :key="item.key">
              <span>{{ item.label }}</span><strong>{{ item.value }}</strong>
            </div>
          </div>
        </section>

        <section class="event__section">
          <h4>{{ tt('gpu.memoryEvidence', '显存证据') }}</h4>
          <div v-if="evidenceRows.length" class="event__facts">
            <div v-for="item in evidenceRows" :key="item.key">
              <span>{{ item.label }}</span><strong>{{ item.value }}</strong>
            </div>
          </div>
          <p v-else class="muted">{{ tt('gpu.noMemoryEvidence', '该事件没有额外显存数据') }}</p>
        </section>

        <section v-if="(group?.events?.length || 0) > 1" class="event__section">
          <h4>{{ tt('gpu.eventChain', '原始事件链') }} · {{ group?.events.length }}</h4>
          <ol class="event__chain">
            <li v-for="item in group?.events" :key="item.id">
              <span>{{ tt(`gpu.event.${item.type}`, TYPE_LABELS[item.type] || item.type) }}<template v-if="item.phase"> · {{ tt(`gpu.phase.${item.phase}`, PHASE_LABELS[item.phase] || item.phase) }}</template></span>
              <span class="muted">{{ item.reason || '—' }}</span>
              <time>{{ formatDate(item.createdAt) }}</time>
            </li>
          </ol>
        </section>

        <details class="event__section event__raw">
          <summary>
            <span>{{ tt('gpu.rawDetail', '原始详情') }}</span>
            <button class="icon-btn" type="button" :title="tt('common.copy', '复制')" @click.stop="copy(primary.detail || {})"><PhCopy :size="13" /></button>
          </summary>
          <pre class="event__json">{{ JSON.stringify(primary.detail || {}, null, 2) }}</pre>
        </details>
      </div>
    </div>
  </FloatingPanel>
</template>

<style scoped>
.event { display: flex; flex-direction: column; height: 100%; min-height: 0; }
.event__head { display: flex; align-items: flex-start; gap: 12px; padding: 16px 20px 12px; border-bottom: 1px solid var(--border); }
.event__nav { display: flex; align-items: center; gap: 4px; }
.event__counter { min-width: 48px; color: var(--text-tertiary); font-size: var(--fs-caption); text-align: center; }
.event__heading { flex: 1; min-width: 0; }
.event__eyebrow { color: var(--text-tertiary); font-size: var(--fs-caption); }
.event__title { margin: 3px 0; font-size: var(--fs-h4); }
.event__time { color: var(--text-tertiary); font-size: var(--fs-caption); }
.event__body { flex: 1; overflow: auto; padding: 18px 20px 28px; }
.event__kv { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 18px; margin: 0; }
.event__kv dt { color: var(--text-tertiary); font-size: var(--fs-caption); }
.event__kv dd { margin: 2px 0 0; overflow-wrap: anywhere; color: var(--text-primary); font-size: var(--fs-small); }
.event__id-row { grid-column: 1 / -1; }
.event__section { margin-top: 20px; }
.event__section h4 { margin: 0 0 8px; color: var(--text-secondary); font-size: var(--fs-small); }
.event__section-head { display: flex; align-items: baseline; justify-content: space-between; }
.event__raw > summary { display: flex; align-items: center; justify-content: space-between; cursor: pointer; list-style: none; color: var(--text-secondary); font-size: var(--fs-small); }
.event__raw > summary::-webkit-details-marker { display: none; }
.event__raw[open] > summary { margin-bottom: 8px; }
.event__facts { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 6px 16px; padding: 10px 12px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-subtle); font-size: var(--fs-small); }
.event__facts div { display: flex; justify-content: space-between; gap: 12px; }
.event__facts span { color: var(--text-tertiary); }
.event__facts strong { overflow-wrap: anywhere; color: var(--text-primary); font-weight: var(--fw-medium); text-align: right; }
.event__chain { display: flex; flex-direction: column; gap: 6px; margin: 0; padding-left: 18px; color: var(--text-secondary); font-size: var(--fs-small); }
.event__chain li { padding-left: 3px; }
.event__chain span { margin-right: 8px; }
.event__chain time { float: right; color: var(--text-tertiary); font-size: var(--fs-caption); }
.event__json { max-height: 220px; overflow: auto; margin: 0; padding: 10px 12px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-subtle); color: var(--text-secondary); font-size: var(--fs-caption); white-space: pre-wrap; }
.icon-btn { border: 0; background: none; color: var(--text-secondary); cursor: pointer; padding: 3px; border-radius: var(--radius-sm); }
.icon-btn:disabled { opacity: 0.35; cursor: default; }
.icon-btn:not(:disabled):hover { background: var(--bg-hover); color: var(--text-primary); }
.mono { font-family: var(--font-mono, monospace); }
.muted { color: var(--text-secondary); }
</style>
