<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 构建任务详情：进度/日志/产物，支持取消/重试。 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { PhCopy, PhX } from '@phosphor-icons/vue'
import { cancelBuild, getBuild, listBuildEvents, retryBuild, type BuildEventItem, type BuildTaskItem } from '@/api/images'
import { StatusTag, ProgressBar } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; buildId?: string | null }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'changed'): void }>()

const toast = useToast()
const task = ref<BuildTaskItem | null>(null)
const events = ref<BuildEventItem[]>([])
let timer: ReturnType<typeof setInterval> | null = null

const running = computed(() => task.value?.status === 'running' || task.value?.status === 'pending')

async function load(): Promise<void> {
  if (!props.buildId) return
  try {
    task.value = await getBuild(props.buildId)
    const res = await listBuildEvents(props.buildId, { page: 1, size: 200 })
    events.value = res.items
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function stop(): void {
  if (timer) { clearInterval(timer); timer = null }
}

watch(() => props.visible, (open) => {
  if (open) {
    void load()
    stop()
    timer = setInterval(() => { if (running.value) void load() }, 2000)
  } else {
    stop()
  }
})
onBeforeUnmount(stop)

async function onCancel(): Promise<void> {
  if (!props.buildId) return
  await cancelBuild(props.buildId).catch((e) => toast.error((e as Error).message))
  await load(); emit('changed')
}
async function onRetry(): Promise<void> {
  if (!props.buildId) return
  await retryBuild(props.buildId).catch((e) => toast.error((e as Error).message))
  await load(); emit('changed')
}

function eventText(e: BuildEventItem): string {
  try {
    const p = JSON.parse(e.payload || '{}')
    if (e.type === 'log') return `[${p.level || 'INFO'}] ${p.message || ''}`
    if (e.type === 'progress') return `${p.phase || ''} ${p.percent ?? ''}%`
    if (e.type === 'result') return `result: ${p.status}`
    if (e.type === 'error') return `error: ${p.message}`
  } catch { /* ignore */ }
  return e.type
}

/** 日志框可见内容（含时间戳），用于复制。 */
const logText = computed(() => events.value
  .map((e) => `${new Date(e.createdAt).toLocaleTimeString()} ${eventText(e)}`)
  .join('\n'))

/** 复制日志框内容到剪贴板（含降级）。 */
async function onCopy(): Promise<void> {
  const text = logText.value
  if (!text) {
    toast.error(tt('images.copyEmpty', '暂无日志可复制'))
    return
  }
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      document.body.removeChild(ta)
    }
    toast.success(tt('images.logCopied', '日志已复制'))
  } catch {
    toast.error(tt('images.copyFailed', '复制失败'))
  }
}
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
      <div class="dialog" role="dialog" aria-modal="true">
        <header class="dialog__header">
          <h3 class="dialog__title">{{ tt('images.buildDetail', '构建详情') }} #{{ buildId }}</h3>
          <div class="dialog__actions">
            <button class="dialog__icon-btn" type="button" :title="tt('images.copyLog', '复制日志')"
              :aria-label="tt('images.copyLog', '复制日志')" @click="onCopy"><PhCopy :size="16" /></button>
            <button class="dialog__close" type="button" :title="tt('common.close', '关闭')"
              :aria-label="tt('common.close', '关闭')" @click="emit('close')"><PhX :size="16" weight="bold" /></button>
          </div>
        </header>
        <div class="dialog__body">
          <div v-if="task" class="meta">
            <StatusTag :status="task.status" type="image-build" />
            <span class="muted">{{ task.phase || '—' }}</span>
            <span class="muted">{{ task.progress }}%</span>
          </div>
          <ProgressBar v-if="task" :value="task.progress" :status="running ? 'running' : 'succeeded'" />
          <p v-if="task?.errorMessage" class="bad">{{ task.errorCode }}: {{ task.errorMessage }}</p>
          <p v-if="task?.imageRepository" class="ok">{{ task.imageRepository }}@{{ task.imageDigest }}</p>
          <div class="log-window">
            <p v-for="e in events" :key="e.id" class="log-line">
              <span class="log-line__time">{{ new Date(e.createdAt).toLocaleTimeString() }}</span>
              <span>{{ eventText(e) }}</span>
            </p>
          </div>
        </div>
        <footer class="dialog__footer">
          <button v-if="running" class="btn btn--danger" type="button" @click="onCancel">{{ tt('baseModel.cancel', '取消') }}</button>
          <button v-if="task?.status === 'failed'" class="btn btn--primary" type="button" @click="onRetry">{{ tt('images.retry', '重试') }}</button>
          <button class="btn" type="button" @click="emit('close')">{{ tt('common.close', '关闭') }}</button>
        </footer>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; background: rgba(0,0,0,0.4); display: flex; align-items: center; justify-content: center; z-index: 1000; }
.dialog { width: min(760px, 92vw); background: var(--bg-surface); border-radius: var(--radius-lg); border: 1px solid var(--border); }
.dialog__header { display: flex; justify-content: space-between; align-items: center; padding: var(--space-3) var(--space-4); border-bottom: 1px solid var(--border); }
.dialog__title { margin: 0; font-size: var(--fs-h4); }
.dialog__actions { display: flex; align-items: center; gap: var(--space-2); }
.dialog__icon-btn { border: none; background: none; cursor: pointer; color: var(--text-secondary); display: inline-flex; align-items: center; padding: 2px; }
.dialog__icon-btn:hover, .dialog__close:hover { color: var(--text-primary); }
.dialog__close { border: none; background: none; cursor: pointer; color: var(--text-secondary); }
.dialog__body { padding: var(--space-4); }
.meta { display: flex; gap: var(--space-2); align-items: center; margin-bottom: var(--space-2); }
.ok { color: var(--color-success); word-break: break-all; }
.bad { color: var(--color-danger); word-break: break-all; }
.log-window { margin-top: var(--space-3); max-height: 320px; overflow: auto; background: var(--bg-subtle, var(--bg-surface)); border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-2); font-family: var(--font-mono, monospace); font-size: var(--fs-small); }
.log-line { margin: 0; display: flex; gap: var(--space-2); }
.log-line__time { color: var(--text-secondary); }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-2); padding: var(--space-3) var(--space-4); border-top: 1px solid var(--border); }
</style>
