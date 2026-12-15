<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 悬浮面板：可拖动 / 缩放 / 最大化 / 最小化 / 关闭；几何可持久化。 */
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { tt } from '@/utils/i18nText'
import { PhArrowsOut, PhMinus, PhCornersIn, PhX } from '@phosphor-icons/vue'

const props = withDefaults(defineProps<{
  visible: boolean
  title?: string
  width?: number
  height?: number
  minimized?: boolean
  /** 非空时按此键持久化几何（localStorage）。 */
  storageKey?: string
}>(), {
  title: '', width: 640, height: 420, minimized: false, storageKey: ''
})
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'minimize'): void
  (e: 'update:minimized', value: boolean): void
  (e: 'restore'): void
  (e: 'resize', size: { width: number; height: number }): void
}>()

function loadGeom(): { x: number; y: number; w: number; h: number } | null {
  if (!props.storageKey) return null
  try {
    const raw = localStorage.getItem(`maas.fp.geom.${props.storageKey}`)
    if (!raw) return null
    const g = JSON.parse(raw)
    if (typeof g.w === 'number' && typeof g.h === 'number') return g
  } catch { /* ignore */ }
  return null
}
function clampGeom(g: { x: number; y: number; w: number; h: number }): { x: number; y: number; w: number; h: number } {
  const margin = 24
  const w = Math.min(Math.max(360, g.w), Math.max(360, window.innerWidth - margin * 2))
  const h = Math.min(Math.max(220, g.h), Math.max(220, window.innerHeight - margin * 2))
  return {
    x: Math.min(Math.max(margin, g.x), Math.max(margin, window.innerWidth - w - margin)),
    y: Math.min(Math.max(margin, g.y), Math.max(margin, window.innerHeight - h - margin)),
    w, h
  }
}

/** 首次打开默认居中，且不超过视口可用高度。 */
function defaultGeom(): { x: number; y: number; w: number; h: number } {
  const w = Math.min(props.width, Math.max(360, window.innerWidth - 96))
  const h = Math.min(props.height, Math.max(220, window.innerHeight - 120))
  return clampGeom({ x: Math.round((window.innerWidth - w) / 2), y: Math.round((window.innerHeight - h) / 2), w, h })
}

const saved = loadGeom()
const initial = saved ? clampGeom(saved) : defaultGeom()
const x = ref(initial.x)
const y = ref(initial.y)
const w = ref(initial.w)
const h = ref(initial.h)
const maximized = ref(false)

/** 窗口变化时把面板重新约束在视口内。 */
function clampCurrent(): void {
  const next = clampGeom({ x: x.value, y: y.value, w: w.value, h: h.value })
  x.value = next.x
  y.value = next.y
  w.value = next.w
  h.value = next.h
}
onMounted(() => window.addEventListener('resize', clampCurrent))
onBeforeUnmount(() => window.removeEventListener('resize', clampCurrent))

function persistGeom(): void {
  if (!props.storageKey || maximized.value) return
  try { localStorage.setItem(`maas.fp.geom.${props.storageKey}`, JSON.stringify({ x: x.value, y: y.value, w: w.value, h: h.value })) } catch { /* ignore */ }
}
function onHeaderDown(e: MouseEvent): void {
  if (maximized.value) return
  const sx = e.clientX, sy = e.clientY, ox = x.value, oy = y.value
  const move = (ev: MouseEvent): void => {
    x.value = Math.max(0, ox + ev.clientX - sx)
    y.value = Math.max(0, oy + ev.clientY - sy)
  }
  const up = (): void => { window.removeEventListener('mousemove', move); window.removeEventListener('mouseup', up); const c = clampGeom({ x: x.value, y: y.value, w: w.value, h: h.value }); x.value = c.x; y.value = c.y; persistGeom() }
  window.addEventListener('mousemove', move); window.addEventListener('mouseup', up)
}
function onResizeDown(e: MouseEvent, mode: 'both' | 'right' | 'bottom' = 'both'): void {
  if (maximized.value) return
  const sx = e.clientX, sy = e.clientY, ow = w.value, oh = h.value
  const move = (ev: MouseEvent): void => {
    if (mode !== 'bottom') {
      w.value = Math.min(Math.max(360, ow + ev.clientX - sx), window.innerWidth - x.value - 24)
    }
    if (mode !== 'right') {
      h.value = Math.min(Math.max(220, oh + ev.clientY - sy), window.innerHeight - y.value - 24)
    }
  }
  const up = (): void => { window.removeEventListener('mousemove', move); window.removeEventListener('mouseup', up); persistGeom(); emit('resize', { width: w.value, height: h.value }) }
  window.addEventListener('mousemove', move); window.addEventListener('mouseup', up)
}
function toggleMax(): void {
  maximized.value = !maximized.value
  emit('resize', maximized.value ? { width: window.innerWidth - 48, height: window.innerHeight - 48 } : { width: w.value, height: h.value })
}

/** 最小化：由父组件持有状态，面板只发出意图。 */
function minimize(): void {
  emit('minimize')
  emit('update:minimized', true)
}

/** 从紧凑条恢复。 */
function restore(): void {
  emit('update:minimized', false)
  emit('restore')
}
</script>

<template>
  <Teleport to="body">
    <div v-if="visible && !minimized" class="fp" :class="{ 'fp--max': maximized }"
      :style="maximized ? {} : { left: x + 'px', top: y + 'px', width: w + 'px', height: h + 'px' }">
      <header class="fp__header" @mousedown="onHeaderDown">
        <span class="fp__title">{{ title }}</span>
        <span class="fp__actions" @mousedown.stop>
          <slot name="actions" />
          <button class="fp__btn" type="button" :title="tt('floatingPanel.minimize', '最小化')" @click="minimize"><PhMinus :size="14" weight="bold" /></button>
          <button class="fp__btn" type="button" :title="maximized ? tt('floatingPanel.restore', '还原') : tt('floatingPanel.maximize', '最大化')" @click="toggleMax">
            <component :is="maximized ? PhCornersIn : PhArrowsOut" :size="14" />
          </button>
          <button class="fp__btn" type="button" :title="tt('floatingPanel.close', '关闭')" @click="emit('close')"><PhX :size="14" weight="bold" /></button>
        </span>
      </header>
      <div class="fp__body"><slot /></div>
      <span v-if="!maximized" class="fp__resize fp__resize--right" :title="tt('floatingPanel.resizeWidth', '拖动调整宽度')" :aria-label="tt('floatingPanel.resizeWidth', '拖动调整宽度')" @mousedown="onResizeDown($event, 'right')" />
      <span v-if="!maximized" class="fp__resize fp__resize--bottom" :title="tt('floatingPanel.resizeHeight', '拖动调整高度')" :aria-label="tt('floatingPanel.resizeHeight', '拖动调整高度')" @mousedown="onResizeDown($event, 'bottom')" />
      <span v-if="!maximized" class="fp__resize fp__resize--corner" :title="tt('floatingPanel.resizeBoth', '拖动调整大小')" :aria-label="tt('floatingPanel.resizeBoth', '拖动调整大小')" @mousedown="onResizeDown($event, 'both')" />
    </div>
    <div v-else-if="visible && minimized" class="fp-mini" role="button" tabindex="0"
      @click="restore" @keydown.enter="restore">
      <span class="fp-mini__title">{{ title }}</span>
      <span class="fp-mini__hint">{{ tt('floatingPanel.minimized', '已最小化') }}</span>
      <button class="fp__btn" type="button" :title="tt('floatingPanel.restore', '恢复')" @click.stop="restore"><PhArrowsOut :size="14" /></button>
      <button class="fp__btn" type="button" :title="tt('floatingPanel.close', '关闭')" @click.stop="emit('close')"><PhX :size="14" weight="bold" /></button>
    </div>
  </Teleport>
</template>

<style scoped>
.fp { position: fixed; z-index: 1200; display: flex; flex-direction: column; background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); box-shadow: 0 12px 32px rgba(0,0,0,0.25); overflow: hidden; }
.fp--max { left: 24px; top: 24px; width: calc(100vw - 48px); height: calc(100vh - 48px); }
.fp__header { display: flex; align-items: center; justify-content: space-between; padding: var(--space-2) var(--space-3); background: var(--bg-elevated, var(--bg-surface)); border-bottom: 1px solid var(--border); cursor: move; user-select: none; }
.fp__title { font-size: var(--fs-small); font-weight: 600; }
.fp__actions { display: flex; gap: 4px; }
.fp__btn { border: none; background: none; color: var(--text-secondary); cursor: pointer; padding: 2px; border-radius: var(--radius-sm); }
.fp__btn:hover { background: var(--bg-subtle, var(--border)); }
.fp__body { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.fp__resize { position: absolute; z-index: 5; }
.fp__resize--right { top: 12px; right: 0; bottom: 20px; width: 7px; cursor: ew-resize; }
.fp__resize--bottom { right: 20px; bottom: 0; left: 12px; height: 7px; cursor: ns-resize; }
.fp__resize--corner { right: 0; bottom: 0; width: 20px; height: 20px; cursor: nwse-resize; opacity: 0.7; background-image: repeating-linear-gradient(135deg, transparent 0 3px, var(--text-tertiary) 3px 4px); }
.fp__resize--right:hover, .fp__resize--bottom:hover { background: color-mix(in srgb, var(--color-primary) 35%, transparent); }
.fp__resize--corner:hover { opacity: 1; }
.fp-mini { position: fixed; right: 24px; bottom: 24px; z-index: 1201; display: flex; align-items: center; gap: 8px; max-width: min(420px, calc(100vw - 32px)); padding: 8px 10px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); box-shadow: var(--shadow-lg); cursor: pointer; }
.fp-mini__title { overflow: hidden; color: var(--text-primary); font-size: var(--fs-small); font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.fp-mini__hint { flex: none; color: var(--text-tertiary); font-size: var(--fs-caption); }
</style>
