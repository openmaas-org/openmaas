<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/**
 * 通用折线图（纯 SVG，无第三方依赖）：多系列 + 双纵轴 + 图例开关 + 十字准星。
 *
 * 用法：series 定义系列（key/颜色/纵轴），points 为数据行，xField 指定横轴字段（等距展示，
 * xFormat 负责标签文本）。适合时间序列趋势展示。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { tt } from '@/utils/i18nText'

/** 系列定义。 */
export interface LineSeries {
  key: string
  label: string
  color: string
  axis?: 'left' | 'right'
  /** 数值单位（tooltip 展示）。 */
  unit?: string
  /** 数值格式化（tooltip/轴，优先于 yFormat）。 */
  format?: (v: number) => string
}

/** 阈值参考线。 */
export interface LineRefLine {
  axis?: 'left' | 'right'
  value: number
  label?: string
  color?: string
}

const props = withDefaults(defineProps<{
  series: LineSeries[]
  points: Array<Record<string, unknown>>
  xField?: string
  xFormat?: (v: unknown, index: number) => string
  yFormat?: (v: number) => string
  /** 左右轴独立格式化（优先于 yFormat）。 */
  leftFormat?: (v: number) => string
  rightFormat?: (v: number) => string
  /** 固定轴范围（严格），缺省按轴自适应。 */
  fixedRange?: { left?: [number, number]; right?: [number, number] }
  /** 默认轴范围：数据在范围内用默认，超出按超出侧扩展 padRatio（如 10%）。 */
  baseRange?: { left?: [number, number]; right?: [number, number] }
  /** baseRange 超出时的扩展比例（默认 0.1）。 */
  padRatio?: number
  /** 阈值参考线。 */
  refLines?: LineRefLine[]
  /** 最大渲染点数（超出按等间隔降采样）。 */
  maxPoints?: number
  height?: number
  /** 填充父容器高度；父级需给 LineChart 明确高度。 */
  fill?: boolean
}>(), { xField: 'time', height: 280, refLines: () => [], maxPoints: 600, padRatio: 0.1, fill: false })

/** 图例/图表容器引用，用于 fill 模式测量。 */
const legendEl = ref<HTMLElement | null>(null)
const chartHeight = ref(props.height)
let resizeObserver: ResizeObserver | null = null

/** 根据父容器和标题/图例高度计算实际绘图区高度。 */
function updateChartHeight(): void {
  const width = wrap.value?.clientWidth ?? 0
  if (width > 0) chartWidth.value = width
  if (!props.fill) {
    chartHeight.value = props.height
    return
  }
  const total = wrap.value?.clientHeight ?? 0
  const legend = legendEl.value?.offsetHeight ?? 0
  chartHeight.value = Math.max(120, Math.round(total - legend - 6))
}

onMounted(() => {
  updateChartHeight()
  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(updateChartHeight)
    if (wrap.value) resizeObserver.observe(wrap.value)
    if (legendEl.value) resizeObserver.observe(legendEl.value)
  }
})
onBeforeUnmount(() => resizeObserver?.disconnect())

/** 等间隔降采样（保留首尾，控制渲染点数）。 */
function downsample(rows: Array<Record<string, unknown>>, max: number): Array<Record<string, unknown>> {
  const n = rows.length
  if (max <= 0 || n <= max) return rows
  const stride = Math.ceil(n / max)
  const out: Array<Record<string, unknown>> = []
  for (let i = 0; i < n; i += stride) out.push(rows[i])
  if (out[out.length - 1] !== rows[n - 1]) out.push(rows[n - 1])
  return out
}

/** 实际渲染的数据行（降采样后）。 */
const ptsRef = computed(() => downsample(props.points, props.maxPoints))

/** 按轴共享的纵轴范围（同轴系列共用，避免各自归一化）。 */
const axisRange = computed<{ left: [number, number]; right: [number, number] }>(() => {
  const pick = (axis: 'left' | 'right'): [number, number] => {
    const fixed = props.fixedRange?.[axis]
    if (fixed) return fixed
    const vals = props.series.filter((s) => (s.axis ?? 'left') === axis)
      .flatMap((s) => props.points.map((pt) => num(pt[s.key])))
      .filter((v): v is number => v != null)
    const base = props.baseRange?.[axis]
    if (base && vals.length) {
      let [lo, hi] = base
      const dmin = Math.min(...vals)
      const dmax = Math.max(...vals)
      // 默认范围内用默认；超出则仅对超出的一侧按 |边界值|*padRatio 扩展
      if (dmin < lo) lo = dmin - Math.abs(dmin) * props.padRatio
      if (dmax > hi) hi = dmax + Math.abs(dmax) * props.padRatio
      return [lo, hi]
    }
    return rangeOf(vals)
  }
  return { left: pick('left'), right: pick('right') }
})

/** 参考线在左/右轴的归一化位置。 */
const refs = computed(() => props.refLines.map((r) => {
  const axis = r.axis ?? 'left'
  const [min, max] = axisRange.value[axis]
  const span = max - min || 1
  const frac = (r.value - min) / span
  return { ...r, axis, y: frac >= 0 && frac <= 1 ? PAD.top + (1 - frac) * (chartHeight.value - PAD.top - PAD.bottom) : null }
}).filter((r) => r.y != null))

const chartWidth = ref(820)
const PAD = { top: 16, right: 56, bottom: 32, left: 52 }
const enabled = ref<Record<string, boolean>>(Object.fromEntries(props.series.map((s) => [s.key, true])))
const hoverIndex = ref<number | null>(null)
/** tooltip 跟随鼠标的位置（相对图表容器）。 */
const tip = ref<{ x: number; y: number; width: number } | null>(null)
const wrap = ref<HTMLElement | null>(null)

function num(v: unknown): number | undefined {
  return typeof v === 'number' && Number.isFinite(v) ? v : undefined
}

function rangeOf(values: Array<number | undefined>): [number, number] {
  const nums = values.filter((v): v is number => v != null)
  if (!nums.length) return [0, 1]
  const min = Math.min(...nums)
  const max = Math.max(...nums)
  const pad = (max - min || Math.abs(max) || 1) * 0.05
  return [min - pad, max + pad]
}

const plot = computed(() => {
  const pts = ptsRef.value
  const innerW = Math.max(1, chartWidth.value - PAD.left - PAD.right)
  const innerH = chartHeight.value - PAD.top - PAD.bottom
  const n = pts.length
  const xAt = (i: number): number => PAD.left + (n <= 1 ? 0 : (i / (n - 1)) * innerW)

  const series = props.series.map((meta) => {
    const raw = pts.map((p) => num(p[meta.key]))
    const [min, max] = axisRange.value[meta.axis ?? 'left']
    const span = max - min || 1
    const line = raw
      .map((v, i) => (v == null ? null : `${xAt(i).toFixed(1)},${(PAD.top + (1 - (v - min) / span) * innerH).toFixed(1)}`))
      .filter(Boolean)
      .join(' ')
    return { ...meta, axis: meta.axis ?? 'left', line, min, max, raw }
  })
  return { series, innerW, innerH, n, xAt }
})

function yTicks(kind: 'left' | 'right'): Array<{ y: number; label: string }> {
  const [min, max] = axisRange.value[kind]
  const fmt = kind === 'left' ? (props.leftFormat ?? props.yFormat) : (props.rightFormat ?? props.yFormat)
  const count = 4
  return Array.from({ length: count + 1 }, (_, i) => {
    const v = min + (i / count) * (max - min)
    return { y: PAD.top + (1 - i / count) * plot.value.innerH, label: fmt ? fmt(v) : String(Math.round(v * 100) / 100) }
  })
}

function xLabel(i: number): string {
  const p = ptsRef.value[i]
  return props.xFormat ? props.xFormat(p?.[props.xField], i) : String(p?.[props.xField] ?? i)
}

const xTicks = computed(() => {
  const n = plot.value.n
  if (n === 0) return []
  const count = Math.min(6, n)
  return Array.from({ length: count }, (_, k) => {
    const i = count <= 1 ? 0 : Math.round((k / (count - 1)) * (n - 1))
    return { x: plot.value.xAt(i), label: xLabel(i) }
  })
})

const crosshair = computed(() => {
  if (hoverIndex.value == null) return null
  const i = hoverIndex.value
  return {
    x: plot.value.xAt(i),
    label: xLabel(i),
    rows: plot.value.series.map((s) => ({ label: s.label, color: s.color, value: s.raw[i], unit: s.unit, format: s.format }))
  }
})

function onMove(e: MouseEvent): void {
  if (!plot.value.n) return
  const svg = e.currentTarget as SVGSVGElement
  const rect = svg.getBoundingClientRect()
  const hostRect = wrap.value?.getBoundingClientRect() ?? rect
  const px = ((e.clientX - rect.left) / rect.width) * chartWidth.value
  const frac = Math.max(0, Math.min(1, (px - PAD.left) / plot.value.innerW))
  hoverIndex.value = Math.round(frac * (plot.value.n - 1))
  tip.value = {
    x: e.clientX - hostRect.left,
    y: e.clientY - hostRect.top,
    width: hostRect.width
  }
}
function onLeave(): void {
  hoverIndex.value = null
  tip.value = null
}

/** tooltip 位置：跟随鼠标并限制在容器内；靠近顶部时放下方，避免遮挡时间。 */
const tipStyle = computed(() => {
  const t = tip.value
  if (!t) return {}
  const width = Math.min(240, Math.max(180, t.width * 0.32))
  const left = Math.min(Math.max(t.x + 12, 8), Math.max(8, t.width - width - 8))
  const above = t.y > 130
  return {
    left: `${left}px`,
    top: `${t.y + (above ? -12 : 14)}px`,
    width: `${width}px`,
    transform: above ? 'translateY(-100%)' : 'none'
  }
})
function toggle(key: string): void {
  enabled.value = { ...enabled.value, [key]: !enabled.value[key] }
}
</script>

<template>
  <div ref="wrap" class="line-chart" :class="{ 'line-chart--fill': fill }">
    <div ref="legendEl" class="line-chart__legend">
      <label v-for="s in series" :key="s.key" class="legend" :class="{ 'is-off': !enabled[s.key] }">
        <input type="checkbox" :checked="enabled[s.key]" @change="toggle(s.key)">
        <span class="legend__dot" :style="{ background: s.color }" />
        <span>{{ s.label }}</span>
      </label>
    </div>
    <svg class="line-chart__svg" :viewBox="`0 0 ${chartWidth} ${chartHeight}`" preserveAspectRatio="none"
      :style="fill ? { height: chartHeight + 'px' } : undefined"
      @mousemove="onMove" @mouseleave="onLeave">
      <!-- 网格 + 左右轴刻度 -->
      <template v-for="t in yTicks('left')" :key="'l' + t.y">
        <line :x1="PAD.left" :y1="t.y" :x2="chartWidth - PAD.right" :y2="t.y" class="grid" />
        <text :x="PAD.left - 6" :y="t.y + 4" class="axis-label" text-anchor="end">{{ t.label }}</text>
      </template>
      <template v-for="t in yTicks('right')" :key="'r' + t.y">
        <text :x="chartWidth - PAD.right + 6" :y="t.y + 4" class="axis-label" text-anchor="start">{{ t.label }}</text>
      </template>
      <!-- x 轴刻度 -->
      <text v-for="t in xTicks" :key="'x' + t.x" :x="t.x" :y="chartHeight - 8" class="axis-label" text-anchor="middle">
        {{ t.label }}
      </text>
      <!-- 阈值参考线 -->
      <template v-for="(r, i) in refs" :key="'ref' + i">
        <line :x1="PAD.left" :y1="r.y!" :x2="chartWidth - PAD.right" :y2="r.y!" class="refline" :style="{ stroke: r.color || 'var(--color-warning)' }" />
        <text v-if="r.label" :x="chartWidth - PAD.right - 4" :y="r.y! - 3" class="axis-label refline-label" text-anchor="end">{{ r.label }}</text>
      </template>
      <!-- 曲线 -->
      <polyline v-for="s in plot.series" v-show="enabled[s.key]" :key="s.key" :points="s.line"
        class="line" :style="{ stroke: s.color }" />
      <!-- 十字准星 -->
      <template v-if="crosshair">
        <line :x1="crosshair.x" :y1="PAD.top" :x2="crosshair.x" :y2="chartHeight - PAD.bottom" class="crosshair" />
        <text :x="crosshair.x" :y="PAD.top - 4" class="axis-label" text-anchor="middle">{{ crosshair.label }}</text>
      </template>
    </svg>
    <div v-if="crosshair" class="line-chart__tip" :style="tipStyle">
      <div class="tip__time">{{ crosshair.label }}</div>
      <div v-for="r in crosshair.rows" :key="r.label" class="tip__row">
        <span class="legend__dot" :style="{ background: r.color }" />
        <span>{{ r.label }}</span>
        <strong>{{ r.value == null ? '—' : (r.format ? r.format(r.value) : (yFormat ? yFormat(r.value) : r.value) + (r.unit || '')) }}</strong>
      </div>
    </div>
    <p v-if="!points.length" class="muted line-chart__empty">{{ tt('gpu.noData', '暂无数据') }}</p>
  </div>
</template>

<style scoped>
.line-chart { position: relative; }
.line-chart--fill { display: flex; flex-direction: column; height: 100%; min-height: 0; }
.line-chart--fill .line-chart__legend { flex: none; }
.line-chart--fill .line-chart__svg { flex: 1; min-height: 0; }
.line-chart__legend { display: flex; flex-wrap: wrap; gap: var(--space-3); margin-bottom: var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.legend { display: inline-flex; align-items: center; gap: 4px; cursor: pointer; }
.legend.is-off { opacity: 0.45; }
.legend__dot { width: 10px; height: 3px; border-radius: 2px; display: inline-block; }
.line-chart__svg { width: 100%; height: auto; background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-md); }
.grid { stroke: var(--border); stroke-width: 0.5; }
.axis-label { fill: var(--text-tertiary); font-size: 10px; }
.line { fill: none; stroke-width: 0.75; }
.crosshair { stroke: var(--text-tertiary); stroke-width: 0.6; stroke-dasharray: 3 3; }
.line-chart__tip { position: absolute; z-index: 2; max-width: calc(100% - 16px); padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-elevated, var(--bg-surface)); box-shadow: var(--shadow-sm); font-size: var(--fs-small); pointer-events: none; }
.tip__time { margin-bottom: 4px; padding-bottom: 4px; border-bottom: 1px solid var(--border); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.tip__row { display: flex; align-items: center; gap: 6px; }
.tip__row strong { margin-inline-start: auto; }
.muted { color: var(--text-secondary); }
.line-chart__empty { margin: var(--space-2) 0 0; }
</style>
