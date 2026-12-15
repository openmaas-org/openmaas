<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 双滑块范围选择（自研，无第三方）：单轨道 + 左右两个滑块（下界/上界），滑块处显示当前刻度值。
 *
 * <p>离散对数刻度；支持刻度吸附、拖动实时数值、键盘操作（←/→/Home/End）；拖动后可点「重置」复位。</p>
 */
import { computed, ref } from 'vue'
import { PhArrowCounterClockwise } from '@phosphor-icons/vue'

const props = withDefaults(defineProps<{
  modelValue: [number, number]
  labels: string[]
  min?: number
  max?: number
  disabled?: boolean
  /** 默认范围（用于「重置」按钮显隐与复位）。 */
  defaultValue?: [number, number]
}>(), { min: 0, max: 11, disabled: false })

const emit = defineEmits<{
  (e: 'update:modelValue', v: [number, number]): void
  (e: 'change', v: [number, number]): void
}>()

const track = ref<HTMLElement | null>(null)
const drag = ref<'lo' | 'hi' | null>(null)

const span = computed(() => Math.max(1, props.max - props.min))
const pct = (i: number): number => ((i - props.min) / span.value) * 100
const loPct = computed(() => pct(props.modelValue[0]))
const hiPct = computed(() => pct(props.modelValue[1]))
const fillStyle = computed(() => ({ left: `${loPct.value}%`, width: `${Math.max(0, hiPct.value - loPct.value)}%` }))
const ticks = computed(() => Array.from({ length: props.max - props.min + 1 }, (_, i) => props.min + i))
const def = computed<[number, number]>(() => props.defaultValue ?? [props.min, props.max])
const moved = computed(() => props.modelValue[0] !== def.value[0] || props.modelValue[1] !== def.value[1])

function idxFromX(clientX: number): number {
  const el = track.value
  if (!el) return props.min
  const rect = el.getBoundingClientRect()
  const ratio = Math.min(1, Math.max(0, (clientX - rect.left) / rect.width))
  const snapped = Math.round(props.min + ratio * span.value)
  return Math.min(props.max, Math.max(props.min, snapped))
}

function setValue(lo: number, hi: number, commit: boolean): void {
  const a = Math.min(lo, hi)
  const b = Math.max(lo, hi)
  emit('update:modelValue', [a, b])
  if (commit) emit('change', [a, b])
}

function onMove(e: PointerEvent): void {
  if (drag.value === null) return
  const idx = idxFromX(e.clientX)
  const [lo, hi] = props.modelValue
  if (drag.value === 'lo') setValue(Math.min(idx, hi), hi, false)
  else setValue(lo, Math.max(idx, lo), false)
}

function onUp(): void {
  if (drag.value !== null) emit('change', props.modelValue)
  drag.value = null
  window.removeEventListener('pointermove', onMove)
  window.removeEventListener('pointerup', onUp)
}

function startDrag(which: 'lo' | 'hi', e: PointerEvent): void {
  if (props.disabled) return
  e.preventDefault()
  drag.value = which
  window.addEventListener('pointermove', onMove)
  window.addEventListener('pointerup', onUp)
}

/** 点击轨道：移动最近滑块。 */
function onTrackDown(e: PointerEvent): void {
  if (props.disabled) return
  const idx = idxFromX(e.clientX)
  const [lo, hi] = props.modelValue
  const which = Math.abs(idx - lo) <= Math.abs(idx - hi) ? 'lo' : 'hi'
  const next: [number, number] = which === 'lo' ? [Math.min(idx, hi), hi] : [lo, Math.max(idx, lo)]
  setValue(next[0], next[1], true)
}

/** 键盘：←/→ 单步，Home/End 到端点。 */
function onKey(which: 'lo' | 'hi', e: KeyboardEvent): void {
  if (props.disabled) return
  const [lo, hi] = props.modelValue
  const cur = which === 'lo' ? lo : hi
  let next = cur
  if (e.key === 'ArrowLeft') next = cur - 1
  else if (e.key === 'ArrowRight') next = cur + 1
  else if (e.key === 'Home') next = which === 'lo' ? props.min : lo
  else if (e.key === 'End') next = which === 'hi' ? props.max : hi
  else return
  e.preventDefault()
  next = Math.min(props.max, Math.max(props.min, next))
  if (which === 'lo') setValue(Math.min(next, hi), hi, true)
  else setValue(lo, Math.max(next, lo), true)
}

function reset(): void {
  if (props.disabled) return
  setValue(def.value[0], def.value[1], true)
}

const labelAt = (i: number): string => props.labels[Math.min(props.labels.length - 1, Math.max(0, i))] ?? String(i)
</script>

<template>
  <div class="rs" :class="{ 'rs--disabled': disabled }">
    <button v-if="moved" type="button" class="rs__reset" :disabled="disabled" @click="reset">
      <PhArrowCounterClockwise :size="12" weight="bold" />
      <span>{{ labels[def[0]] }}~{{ labels[def[1]] }}</span>
    </button>
    <div ref="track" class="rs__track" @pointerdown="onTrackDown">
      <div class="rs__fill" :style="fillStyle" />
      <span v-for="t in ticks" :key="t" class="rs__tick" :style="{ left: pct(t) + '%' }" />
      <button type="button" class="rs__thumb" :class="{ 'rs__thumb--active': drag === 'lo' }"
        :style="{ left: loPct + '%' }" :disabled="disabled" tabindex="0"
        @pointerdown="startDrag('lo', $event)" @keydown="onKey('lo', $event)">
        <span class="rs__value">{{ labelAt(modelValue[0]) }}</span>
      </button>
      <button type="button" class="rs__thumb" :class="{ 'rs__thumb--active': drag === 'hi' }"
        :style="{ left: hiPct + '%' }" :disabled="disabled" tabindex="0"
        @pointerdown="startDrag('hi', $event)" @keydown="onKey('hi', $event)">
        <span class="rs__value">{{ labelAt(modelValue[1]) }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.rs { position: relative; padding: 26px 10px 8px; }
.rs--disabled { opacity: 0.55; }
.rs__reset {
  position: absolute; top: -4px; right: 0; display: inline-flex; align-items: center; gap: 4px;
  padding: 2px 8px; border-radius: 999px; border: 1px solid var(--border); background: var(--bg-surface, #fff);
  color: var(--text-secondary); font-size: 11px; cursor: pointer;
}
.rs__reset:hover { color: var(--color-primary, #3b82f6); border-color: var(--color-primary, #3b82f6); }
.rs__track { position: relative; height: 4px; border-radius: 999px; background: var(--surface-2, rgba(148, 163, 184, 0.25)); }
.rs__fill { position: absolute; top: 0; height: 100%; border-radius: 999px; background: var(--color-primary, #3b82f6); }
.rs__tick { position: absolute; top: 50%; width: 2px; height: 6px; margin-left: -1px; transform: translateY(-50%); background: var(--border); opacity: 0.6; }
.rs__thumb {
  position: absolute; top: 50%; width: 16px; height: 16px; margin-left: -8px; transform: translateY(-50%);
  border-radius: 50%; border: 2px solid var(--color-primary, #3b82f6); background: var(--bg-surface, #fff);
  cursor: grab; padding: 0; touch-action: none;
}
.rs__thumb:active, .rs__thumb--active { cursor: grabbing; box-shadow: 0 0 0 4px rgba(59, 130, 246, 0.18); }
.rs__value {
  position: absolute; bottom: 150%; left: 50%; transform: translateX(-50%);
  font-size: 11px; white-space: nowrap; color: var(--text-secondary);
  background: var(--surface-2, rgba(148, 163, 184, 0.14)); padding: 0 4px; border-radius: 4px;
}
.rs__thumb--active .rs__value { color: #fff; background: var(--color-primary, #3b82f6); }
</style>
