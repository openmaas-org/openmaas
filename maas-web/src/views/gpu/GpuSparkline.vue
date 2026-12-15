<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 卡片迷你趋势线：hover 时间提示、缺口标记；完整曲线进详情。 */
import { computed, ref } from 'vue'
import { useLocale } from '@/composables/useLocale'

const props = withDefaults(defineProps<{
  values: (number | null)[]
  bytes?: (number | null)[]
  times?: string[]
  label: string
  unit?: string
  max?: number
  rangeMinutes?: number
  intervalMinutes?: number
}>(), { times: () => [], bytes: () => [], unit: '%', max: 100, rangeMinutes: 15, intervalMinutes: 5 })

const { formatBytes } = useLocale()

const hover = ref<{ x: number; index: number } | null>(null)

const cleanTimes = computed(() => props.times.map((value) => new Date(value).getTime()))
const timeRange = computed<[number, number]>(() => {
  const values = cleanTimes.value.filter((time) => Number.isFinite(time))
  if (values.length < 2) return [0, 0]
  return [Math.min(...values), Math.max(...values)]
})

/** 有效点坐标；null 断开折线。 */
const points = computed(() => props.values.map((value, index) => {
  if (value == null || !Number.isFinite(value)) return null
  const x = xOf(index)
  const y = 27 - (Math.min(props.max, Math.max(0, value)) / Math.max(1, props.max)) * 24
  return { x, y, index }
}))

/** X 坐标：优先时间轴，时间缺失时退化为等距。 */
function xOf(index: number): number {
  const time = cleanTimes.value[index]
  const [from, to] = timeRange.value
  if (Number.isFinite(time) && to > from) return ((time - from) / (to - from)) * 100
  return props.values.length <= 1 ? 0 : (index / (props.values.length - 1)) * 100
}

/** 折线段：遇到 null 断开；每段生成折线和淡色面积。 */
const segments = computed(() => {
  const out: Array<{ line: string; area: string }> = []
  let current: Array<{ x: number; y: number }> = []
  const flush = (): void => {
    if (current.length >= 2) {
      const line = current.map((point) => `${point.x.toFixed(2)},${point.y.toFixed(2)}`).join(' ')
      const first = current[0]
      const last = current[current.length - 1]
      out.push({ line, area: `${first.x.toFixed(2)},27 ${line} ${last.x.toFixed(2)},27` })
    }
    current = []
  }
  for (const point of points.value) {
    if (point) current.push(point)
    else flush()
  }
  flush()
  return out
})

/** 数据缺口：相邻样本间隔超过约 2 个采样周期。 */
const gaps = computed(() => {
  const out: number[] = []
  for (let i = 1; i < props.values.length; i += 1) {
    const prev = cleanTimes.value[i - 1]
    const next = cleanTimes.value[i]
    if (Number.isFinite(prev) && Number.isFinite(next) && next - prev > 120_000) {
      out.push(((prev + next) / 2 - timeRange.value[0]) / Math.max(1, timeRange.value[1] - timeRange.value[0]) * 100)
    }
  }
  return out
})

/** 按固定时间间隔生成纵向参考线。 */
const verticalLines = computed(() => {
  const range = Math.max(1, props.rangeMinutes)
  const interval = Math.max(1, props.intervalMinutes)
  const lines: number[] = []
  for (let minute = interval; minute < range; minute += interval) {
    lines.push((minute / range) * 100)
  }
  return lines
})

/** hover 最近样本。 */
function onMove(event: MouseEvent): void {
  const rect = (event.currentTarget as SVGSVGElement).getBoundingClientRect()
  if (!rect.width) return
  const ratio = Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width))
  let best = 0
  let distance = Number.POSITIVE_INFINITY
  for (let i = 0; i < props.values.length; i += 1) {
    const dx = Math.abs(xOf(i) / 100 - ratio)
    if (dx < distance) {
      distance = dx
      best = i
    }
  }
  hover.value = { x: xOf(best), index: best }
}

function hoverValue(): string {
  if (!hover.value) return ''
  const value = props.values[hover.value.index]
  if (value == null || !Number.isFinite(value)) return '无数据'
  const bytes = props.bytes[hover.value.index]
  return bytes == null || !Number.isFinite(bytes)
    ? `${value.toFixed(1)}${props.unit}`
    : `${value.toFixed(1)}${props.unit} · ${formatBytes(Number(bytes))}`
}

function onFocus(): void {
  if (!hover.value && props.values.length) {
    hover.value = { x: xOf(props.values.length - 1), index: props.values.length - 1 }
  }
}

function onKey(event: KeyboardEvent): void {
  if (!props.values.length) return
  const current = hover.value?.index ?? props.values.length - 1
  let next = current
  if (event.key === 'ArrowLeft') next = Math.max(0, current - 1)
  else if (event.key === 'ArrowRight') next = Math.min(props.values.length - 1, current + 1)
  else if (event.key === 'Home') next = 0
  else if (event.key === 'End') next = props.values.length - 1
  else if (event.key === 'Escape') { hover.value = null; return }
  else return
  event.preventDefault()
  hover.value = { x: xOf(next), index: next }
}

function hoverTime(): string {
  if (!hover.value) return ''
  const raw = props.times[hover.value.index]
  if (!raw) return ''
  const date = new Date(raw)
  return Number.isNaN(date.getTime()) ? raw : date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
}
</script>

<template>
  <div class="sparkline-wrap">
    <svg class="sparkline" viewBox="0 0 100 28" preserveAspectRatio="none" role="img"
      :aria-label="`${label}。使用左右方向键查看时间点`" tabindex="0"
      @mousemove="onMove" @mouseleave="hover = null" @focus="onFocus" @blur="hover = null"
      @keydown="onKey">
      <rect x="0.5" y="0.5" width="99" height="27" class="sparkline__frame" />
      <line x1="0.5" y1="14" x2="99.5" y2="14" class="sparkline__grid" />
      <line v-for="x in verticalLines" :key="x" :x1="x" y1="0.5" :x2="x" y2="27.5" class="sparkline__grid sparkline__grid--vertical" />
      <polygon v-for="(segment, index) in segments" :key="`a${index}`" :points="segment.area" class="sparkline__area" />
      <line v-for="gap in gaps" :key="gap" :x1="gap" y1="1" :x2="gap" y2="27" class="sparkline__gap" />
      <polyline v-for="(segment, index) in segments" :key="`l${index}`" :points="segment.line" class="sparkline__line" />
      <line v-if="!segments.length" x1="1" y1="14" x2="99" y2="14" class="sparkline__empty" />
      <circle v-if="hover" :cx="hover.x" :cy="points[hover.index]?.y ?? 20" r="1.3" class="sparkline__dot" />
    </svg>
    <div v-if="hover" class="sparkline__tip" :style="{ left: `${hover.x}%` }" aria-live="polite">
      <strong>{{ hoverValue() }}</strong>
      <span>{{ hoverTime() }}</span>
    </div>
  </div>
</template>

<style scoped>
.sparkline-wrap { position: relative; min-width: 0; width: 100%; height: 28px; }
.sparkline { display: block; width: 100%; height: 28px; overflow: visible; outline: none; }
.sparkline:focus-visible { box-shadow: 0 0 0 2px var(--focus-ring); border-radius: var(--radius-sm); }
.sparkline__frame { fill: none; stroke: var(--border); stroke-width: 1; vector-effect: non-scaling-stroke; }
.sparkline__grid { stroke: var(--border); stroke-width: 0.6; opacity: 0.55; vector-effect: non-scaling-stroke; }
.sparkline__grid--vertical { stroke-dasharray: 1 3; }
.sparkline__area { fill: var(--color-primary); opacity: 0.08; stroke: none; }
.sparkline__gap { stroke: var(--color-warning); stroke-width: 1; stroke-dasharray: 2 2; opacity: 0.65; vector-effect: non-scaling-stroke; }
.sparkline__line { fill: none; stroke: var(--color-primary); stroke-width: 1.0; stroke-linejoin: round; stroke-linecap: round; vector-effect: non-scaling-stroke; }
.sparkline__empty { stroke: var(--border); stroke-dasharray: 3 3; stroke-width: 1; vector-effect: non-scaling-stroke; }
.sparkline__dot { fill: var(--color-primary); stroke: var(--bg-surface); stroke-width: 0.8; vector-effect: non-scaling-stroke; }
.sparkline__tip { position: absolute; bottom: calc(100% + 5px); z-index: 5; display: flex; flex-direction: column; gap: 1px; padding: 4px 7px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); box-shadow: var(--shadow-sm); color: var(--text-primary); font-size: 11px; white-space: nowrap; transform: translateX(-50%); pointer-events: none; }
.sparkline__tip span { color: var(--text-tertiary); }

@media (max-width: 900px) {
  .sparkline__tip { display: none; }
}
</style>
