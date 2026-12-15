<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * TrainingChart 训练曲线图（多曲线 + 双纵轴 + 十字准星 + 缩放/全屏 + 表格联动）
 *
 * - 指标：Loss / Learning Rate / Grad Norm，默认全选，可图例/复选框控制显隐
 * - 双纵轴：左轴 Loss & Grad Norm，右轴 LR
 * - 横轴：步数 / 轮次 / 时间(序)
 * - 平滑（EMA）与原始点开关；滚轮缩放、双击复位、全屏（Esc 退出）
 * - 悬停十字准星显示各指标值；表格行悬停高亮对应点
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { PhArrowsHorizontal, PhArrowsIn, PhArrowsOut, PhArrowsOutSimple, PhClockCounterClockwise, PhCrosshair, PhDatabase, PhDownloadSimple, PhMinus, PhPause, PhTable, PhWaveSine, PhX, PhArrowCounterClockwise } from '@phosphor-icons/vue'
import type { TrainingMetricPoint } from '@/api/training'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; points: TrainingMetricPoint[]; live?: boolean; exportName?: string }>()
const emit = defineEmits<{ (e: 'update:visible', v: boolean): void; (e: 'select-point', point: TrainingMetricPoint): void }>()

type SeriesKey = 'loss' | 'learningRate' | 'gradNorm'
type Axis = 'step' | 'epoch' | 'time'
type YAxis = 'left' | 'right' | 'right2'

const W = 820
const H = 300
const PAD = { top: 16, right: 96, bottom: 28, left: 48 }
/** 单次渲染的最大点数，超过后按 LTTB 降采样。 */
const MAX_POINTS = 2000
/** 跟随最新时的滚动窗口点数。 */
const FOLLOW_POINTS = 500

const seriesMeta: Array<{
  key: SeriesKey; label: string; color: string; axis: YAxis
  width: number; dash?: string; opacity: number
}> = [
  { key: 'loss', label: 'Loss', color: 'var(--chart-loss)', axis: 'left', width: 0.5, opacity: 1 },
  { key: 'gradNorm', label: 'Grad Norm', color: 'var(--chart-grad)', axis: 'right2', width: 0.45, dash: '4 3', opacity: 0.8 },
  { key: 'learningRate', label: 'LR', color: 'var(--chart-lr)', axis: 'right', width: 0.5, opacity: 1 }
]

const enabled = ref<Record<SeriesKey, boolean>>({ loss: true, learningRate: true, gradNorm: true })
const axis = ref<Axis>('step')
const smooth = ref(false)
const showRaw = ref(false)
const fullscreen = ref(true)
const hoverIndex = ref<number | null>(null)
const zoom = ref(1) // 1=全览，>1 放大
const zoomCenter = ref(0.5)
const follow = ref(true)
/** 暂停跟随时冻结的可见区间（不随新点滑动）。 */
const pinnedRange = ref<{ from: number; to: number } | null>(null)
const showAll = computed(() => !follow.value && !pinnedRange.value && zoom.value === 1)
const tableOpen = ref(false)
const tooltipPos = ref({ x: 0, y: 0 })
const pointerY = ref(PAD.top)
const minimized = ref(false)
const dialogEl = ref<HTMLElement | null>(null)
const dragOffset = ref({ x: 0, y: 0 })
const dialogSize = ref({ w: 1120, h: 780 })
let minimizedFullscreen = true
let dragState: { sx: number; sy: number; ox: number; oy: number } | null = null
let resizeState: { sx: number; sy: number; w: number; h: number } | null = null

/** 窗口态尺寸：限制在视口内并保留最小可操作面积。 */
function initDialogSize(): void {
  const w = Math.min(1120, window.innerWidth * 0.92)
  const h = Math.min(780, window.innerHeight * 0.88)
  dialogSize.value = {
    w: Math.max(720, Math.round(w)),
    h: Math.max(420, Math.round(h))
  }
}
const dialogStyle = computed(() => {
  if (fullscreen.value || minimized.value) return undefined
  return {
    width: `${dialogSize.value.w}px`,
    height: `${dialogSize.value.h}px`,
    transform: `translate(${dragOffset.value.x}px, ${dragOffset.value.y}px)`
  }
})
const latestPoint = computed(() => props.points[props.points.length - 1])
watch(follow, (v) => {
  if (v) {
    pinnedRange.value = null
    zoom.value = 1
    zoomCenter.value = 0.5
  }
})

const axisOptions = computed(() => [
  { value: 'step' as Axis, label: tt('trainingDetail.axisStep', '步数') },
  { value: 'epoch' as Axis, label: tt('trainingDetail.axisEpoch', '轮次') },
  { value: 'time' as Axis, label: tt('trainingDetail.axisTime', '时间(序)') }
])

function metricOf(p: TrainingMetricPoint, key: SeriesKey): number | undefined {
  const v = (p as unknown as Record<string, number | undefined>)[key]
  return typeof v === 'number' ? v : undefined
}

/** x 轴原始值。 */
function xValue(p: TrainingMetricPoint, i: number): number {
  if (axis.value === 'step') return p.step ?? i
  if (axis.value === 'epoch') return p.epoch ?? i
  return i
}

/** 可见窗口内的索引范围（缩放）。 */
const windowRange = computed(() => {
  const n = props.points.length
  if (pinnedRange.value) {
    const from = Math.max(0, Math.min(pinnedRange.value.from, Math.max(0, n - 1)))
    const to = Math.max(from, Math.min(pinnedRange.value.to, Math.max(0, n - 1)))
    return { from, to }
  }
  if (follow.value && n > FOLLOW_POINTS) {
    return { from: n - FOLLOW_POINTS, to: n - 1 }
  }
  if (n <= 1 || zoom.value <= 1) return { from: 0, to: n - 1 }
  const span = Math.max(2, Math.round(n / zoom.value))
  let from = Math.round(zoomCenter.value * n - span / 2)
  from = Math.max(0, Math.min(from, n - span))
  return { from, to: from + span - 1 }
})

/** 缩放窗口内的原始点数（降采样前）。 */
const rawVisibleCount = computed(() => {
  const { from, to } = windowRange.value
  return Math.max(0, to - from + 1)
})

/** 显示点及其在原始序列中的索引（保证时间轴降采样后仍连续）。 */
interface PointEntry {
  point: TrainingMetricPoint
  index: number
}

/** LTTB 降采样：保留首尾与曲线转折点，避免 >2k 点时渲染卡顿。 */
function downsample(points: TrainingMetricPoint[], startIndex: number): PointEntry[] {
  const n = points.length
  if (n <= MAX_POINTS) return points.map((point, i) => ({ point, index: startIndex + i }))
  const yOf = (p: TrainingMetricPoint): number =>
    metricOf(p, 'loss') ?? metricOf(p, 'learningRate') ?? metricOf(p, 'gradNorm') ?? 0
  const out: PointEntry[] = [{ point: points[0], index: startIndex }]
  const every = (n - 2) / (MAX_POINTS - 2)
  let anchor = 0
  for (let i = 0; i < MAX_POINTS - 2; i++) {
    const avgStart = Math.floor((i + 1) * every) + 1
    const avgEnd = Math.min(Math.floor((i + 2) * every) + 1, n - 1)
    const avgLen = Math.max(1, avgEnd - avgStart)
    let avgX = 0
    let avgY = 0
    for (let j = avgStart; j < avgEnd; j++) {
      avgX += j
      avgY += yOf(points[j])
    }
    avgX /= avgLen
    avgY /= avgLen
    const anchorX = anchor
    const anchorY = yOf(points[anchor])
    const start = Math.floor(i * every) + 1
    const end = Math.min(Math.floor((i + 1) * every) + 1, n - 1)
    let maxArea = -1
    let chosen = Math.min(anchor + 1, n - 2)
    for (let j = start; j < end; j++) {
      const area = Math.abs(
        (anchorX - avgX) * (yOf(points[j]) - anchorY) - (anchorX - j) * (avgY - anchorY)
      ) / 2
      if (area > maxArea) {
        maxArea = area
        chosen = j
      }
    }
    out.push({ point: points[chosen], index: startIndex + chosen })
    anchor = chosen
  }
  out.push({ point: points[n - 1], index: startIndex + n - 1 })
  return out
}

const visibleEntries = computed(() =>
  downsample(props.points.slice(windowRange.value.from, windowRange.value.to + 1), windowRange.value.from)
)
const visiblePoints = computed(() => visibleEntries.value.map((e) => e.point))
/** 当前窗口是否已触发降采样。 */
const downsampled = computed(() => visiblePoints.value.length < rawVisibleCount.value)

/** EMA 平滑。 */
function ema(values: Array<number | undefined>, alpha = 0.3): Array<number | undefined> {
  let prev: number | undefined
  return values.map((v) => {
    if (v == null) return undefined
    prev = prev == null ? v : alpha * v + (1 - alpha) * prev
    return prev
  })
}

/** nice 数值步长：1/2/5 × 10^n。 */
function niceStep(raw: number): number {
  const value = Math.abs(raw)
  if (!Number.isFinite(value) || value <= 0) return 1
  const exp = Math.floor(Math.log10(value))
  const base = 10 ** exp
  const fraction = value / base
  const factor = fraction <= 1 ? 1 : fraction <= 2 ? 2 : fraction <= 5 ? 5 : 10
  return factor * base
}

/** 纵轴：从 0 开始，按 nice 步长生成刻度。 */
function niceAxis(values: Array<number | undefined>, intervals = 4, minStep = 0): { max: number; step: number; ticks: number[] } {
  const nums = values.filter((v): v is number => v != null && Number.isFinite(v))
  const peak = Math.max(0, ...nums)
  if (peak <= 0) {
    const step = 0.2
    return { max: 1, step, ticks: [0, 0.2, 0.4, 0.6, 0.8, 1] }
  }
  const step = Math.max(minStep, niceStep(peak / intervals))
  const max = Math.ceil(peak / step) * step
  const ticks: number[] = []
  for (let v = 0; v <= max + step * 1e-9; v += step) ticks.push(v)
  return { max, step, ticks }
}

/** 横轴整数步长：1/2/2.5/5 × 10^n，最小 1，兼顾加密与可读性。 */
function niceIntegerStep(raw: number): number {
  const value = Math.abs(raw)
  if (!Number.isFinite(value) || value <= 0) return 1
  const exp = Math.floor(Math.log10(value))
  const base = 10 ** exp
  const fraction = value / base
  const factor = fraction <= 1 ? 1 : fraction <= 2 ? 2 : fraction <= 2.5 ? 2.5 : fraction <= 5 ? 5 : 10
  return Math.max(1, Math.round(factor * base))
}

/** 横轴标签：整数；科学计数时尾数最多 1 位小数，指数保持原样。 */
function fmtX(v: number): string {
  const n = Math.round(v)
  if (Math.abs(n) < 1e21) return String(n)
  return n.toExponential(1).replace(/\.0e/, 'e')
}

const plot = computed(() => {
  const entries = visibleEntries.value
  const pts = visiblePoints.value
  const from = windowRange.value.from
  const xs = entries.map((e) => xValue(e.point, e.index))
  const rawXMin = xs.length ? Math.min(...xs) : 0
  const rawXMax = xs.length ? Math.max(...xs) : 1
  const xMin = rawXMin
  const xMax = rawXMax
  const xMinorStep = xMin === xMax ? 1 : niceIntegerStep((xMax - xMin) / 24)
  const xStep = xMinorStep * 2
  const xSpan = xMax - xMin || 1
  const innerW = W - PAD.left - PAD.right
  const innerH = H - PAD.top - PAD.bottom

  const prepared = seriesMeta.map((meta) => {
    const rawVals = pts.map((p) => metricOf(p, meta.key))
    return { ...meta, rawVals, vals: smooth.value ? ema(rawVals) : rawVals }
  })
  // 双纵轴：同轴系列共享量程；左轴 Loss/Grad Norm，右轴 LR。
  const axes: Record<YAxis, ReturnType<typeof niceAxis>> = {
    left: niceAxis(prepared.filter((s) => s.axis === 'left' && enabled.value[s.key]).flatMap((s) => s.vals), 4, 0.1),
    right: niceAxis(prepared.filter((s) => s.axis === 'right' && enabled.value[s.key]).flatMap((s) => s.vals)),
    right2: niceAxis(prepared.filter((s) => s.axis === 'right2' && enabled.value[s.key]).flatMap((s) => s.vals), 4, 0.1)
  }
  const ranges: Record<YAxis, [number, number]> = {
    left: [0, axes.left.max],
    right: [0, axes.right.max],
    right2: [0, axes.right2.max]
  }
  const series = prepared.map((s) => {
    const [min, max] = ranges[s.axis]
    const span = max - min || 1
    const line = s.vals
      .map((v, i) => {
        if (v == null) return null
        const x = PAD.left + ((xs[i] - xMin) / xSpan) * innerW
        const y = PAD.top + (1 - (v - min) / span) * innerH
        return `${x.toFixed(1)},${y.toFixed(1)}`
      })
      .filter(Boolean)
      .join(' ')
    const dots = s.rawVals
      .map((v, i) => {
        if (v == null) return null
        const x = PAD.left + ((xs[i] - xMin) / xSpan) * innerW
        const y = PAD.top + (1 - (v - min) / span) * innerH
        return { x, y }
      })
      .filter((d): d is { x: number; y: number } => d != null)
    return { ...s, line, dots, min, max }
  })
  return { series, xMin, xMax, innerW, innerH, from, xs, ranges, axes, xStep, xMinorStep }
})

/** 横轴主刻度：起止点取当前视口数据范围，内部按整数步长加密。 */
const xMajorTicks = computed(() => {
  const { xMin, xMax, innerW, xStep } = plot.value
  const span = xMax - xMin || 1
  const values = new Set<number>([xMin, xMax])
  const minGap = xStep * 0.2
  for (let v = Math.ceil(xMin / xStep) * xStep; v <= xMax; v += xStep) {
    if (v - xMin > minGap && xMax - v > minGap) values.add(v)
  }
  const sorted = [...values].sort((a, b) => a - b)
  return sorted.map((value, i) => ({
    x: PAD.left + ((value - xMin) / span) * innerW,
    label: fmtX(value),
    value,
    anchor: sorted.length === 1 ? 'middle' : i === 0 ? 'start' : i === sorted.length - 1 ? 'end' : 'middle'
  }))
})

/** 横轴次刻度：主刻度之间的小刻度短划线。 */
const xMinorTicks = computed(() => {
  const { xMin, xMax, innerW, xMinorStep } = plot.value
  const span = xMax - xMin || 1
  const majorValues = new Set(xMajorTicks.value.map((t) => t.value))
  const ticks: number[] = []
  for (let v = Math.ceil(xMin / xMinorStep) * xMinorStep; v < xMax; v += xMinorStep) {
    if (v <= xMin || majorValues.has(v)) continue
    ticks.push(PAD.left + ((v - xMin) / span) * innerW)
  }
  return ticks
})

/** 指标固定格式：避免数字宽度忽长忽短。 */
function fmtMetric(key: SeriesKey | 'epoch', v?: number): string {
  if (v == null || Number.isNaN(v)) return '—'
  if (key === 'learningRate') return v.toExponential(2)
  if (key === 'loss') return v.toFixed(4)
  if (key === 'gradNorm') return v.toFixed(3)
  return v.toFixed(2)
}

/** 完整值（tooltip/气泡），科学计数法同时给出小数形式。 */
function fmtFull(key: SeriesKey | 'epoch', v?: number): string {
  if (v == null || Number.isNaN(v)) return '—'
  if (key === 'learningRate') return `${v.toExponential(6)} / ${v.toFixed(8)}`
  if (key === 'loss') return v.toFixed(8)
  if (key === 'gradNorm') return v.toFixed(6)
  return v.toFixed(4)
}

/** 轴刻度：整数或 0.1 的整数倍；LR 使用科学计数。 */
function fmtAxis(v: number, key: YAxis, step: number): string {
  if (!Number.isFinite(v)) return '—'
  if (v === 0) return '0'
  if (key === 'right') return v.toExponential(1)
  if (step >= 1) return v.toFixed(0)
  if (step >= 0.1) return v.toFixed(1)
  if (step >= 0.01) return v.toFixed(2)
  return v.toExponential(1)
}

function trendTone(key: SeriesKey, trend: 'up' | 'down' | 'flat' | ''): string {
  if (!trend || trend === 'flat') return 'is-neutral'
  if (key !== 'loss') return 'is-neutral'
  return trend === 'down' ? 'is-good' : 'is-bad'
}

const yTicks = computed(() => {
  const { innerH, ranges, axes } = plot.value
  const make = (axis: YAxis) =>
    axes[axis].ticks.map((value) => ({
      y: PAD.top + (1 - value / (ranges[axis][1] || 1)) * innerH,
      value,
      label: fmtAxis(value, axis, axes[axis].step)
    }))
  return { left: make('left'), right: make('right'), right2: make('right2') }
})

/** 最新值与趋势（基于全量指标，降采样不影响）。 */
const summaries = computed(() =>
  seriesMeta.map((meta) => {
    const nums = props.points
      .map((p) => metricOf(p, meta.key))
      .filter((v): v is number => v != null)
    const latest = nums[nums.length - 1]
    const prev = nums[nums.length - 2]
    let trend: 'up' | 'down' | 'flat' | '' = ''
    if (latest != null && prev != null) trend = latest > prev ? 'up' : latest < prev ? 'down' : 'flat'
    const deltaPct = latest != null && prev != null && prev !== 0
      ? ((latest - prev) / Math.abs(prev)) * 100
      : undefined
    return { ...meta, latest, trend, deltaPct }
  })
)

function trendArrow(trend: 'up' | 'down' | 'flat' | ''): string {
  return trend === 'up' ? '↑' : trend === 'down' ? '↓' : trend === 'flat' ? '→' : ''
}

function trendTitle(trend: 'up' | 'down' | 'flat' | ''): string {
  if (trend === 'up') return tt('trainingDetail.trendUp', '上升')
  if (trend === 'down') return tt('trainingDetail.trendDown', '下降')
  if (trend === 'flat') return tt('trainingDetail.trendFlat', '持平')
  return ''
}

/** 十字准星位置（索引为当前显示点序号）。 */
const crosshair = computed(() => {
  if (hoverIndex.value == null) return null
  const idx = hoverIndex.value
  if (idx < 0 || idx >= visiblePoints.value.length) return null
  const { xs, innerW, xMin, xMax } = plot.value
  const xSpan = xMax - xMin || 1
  const x = PAD.left + ((xs[idx] - xMin) / xSpan) * innerW
  return { x, xLabel: fmtX(xs[idx]), point: visiblePoints.value[idx], index: idx }
})

/** 十字线当前点：按显示曲线（EMA/原始）计算三条曲线对应的纵坐标。 */
const crosshairSeries = computed(() => {
  const c = crosshair.value
  if (!c) return []
  return plot.value.series
    .filter((s) => enabled.value[s.key])
    .map((s) => {
      const value = smooth.value ? s.vals[c.index] : s.rawVals[c.index]
      if (value == null) return null
      const span = s.max - s.min || 1
      return {
        key: s.key,
        label: s.label,
        color: s.color,
        value,
        y: PAD.top + (1 - (value - s.min) / span) * (H - PAD.top - PAD.bottom)
      }
    })
    .filter((s): s is { key: SeriesKey; label: string; color: string; value: number; y: number } => s != null)
})

/** 提示框头部：随横轴类型展示定位信息。 */
const tooltipTitle = computed(() => {
  const p = crosshair.value?.point
  const idx = crosshair.value?.index
  if (!p || idx == null) return ''
  if (axis.value === 'epoch') return `Epoch ${p.epoch ?? '—'} · Step ${p.step}`
  if (axis.value === 'step') return `Step ${p.step}`
  return `#${(visibleEntries.value[idx]?.index ?? idx) + 1} · Step ${p.step}`
})

function seriesValueAt(key: SeriesKey, idxInWindow: number): number | undefined {
  const s = plot.value.series.find((x) => x.key === key)
  return s?.rawVals[idxInWindow]
}

function seriesSmoothAt(key: SeriesKey, idxInWindow: number): number | undefined {
  const s = plot.value.series.find((x) => x.key === key)
  return s?.vals[idxInWindow]
}

function onMove(e: MouseEvent): void {
  const svg = e.currentTarget as SVGSVGElement
  const rect = svg.getBoundingClientRect()
  const ctm = svg.getScreenCTM()
  const point = svg.createSVGPoint()
  point.x = e.clientX
  point.y = e.clientY
  const local = ctm ? point.matrixTransform(ctm.inverse()) : { x: 0, y: 0 }
  const { innerW } = plot.value
  const frac = Math.max(0, Math.min(1, (local.x - PAD.left) / innerW))
  hoverIndex.value = Math.round(frac * (visiblePoints.value.length - 1))
  const localX = e.clientX - rect.left
  const localY = e.clientY - rect.top
  pointerY.value = Math.max(PAD.top, Math.min(H - PAD.bottom, local.y))
  const cardW = 230
  let tx = localX + 14
  if (tx + cardW > rect.width - 8) tx = localX - cardW - 14
  tooltipPos.value = {
    x: Math.max(8, Math.min(tx, rect.width - cardW - 8)),
    y: Math.min(localY + 14, Math.max(8, rect.height - 160))
  }
}

function onWheel(e: WheelEvent): void {
  e.preventDefault()
  const n = props.points.length
  if (pinnedRange.value && n > 1) {
    const span = Math.max(2, pinnedRange.value.to - pinnedRange.value.from + 1)
    zoom.value = Math.max(1, n / span)
    zoomCenter.value = (pinnedRange.value.from + pinnedRange.value.to) / 2 / (n - 1)
  }
  pinnedRange.value = null
  follow.value = false
  zoom.value = Math.max(1, Math.min(20, zoom.value * (e.deltaY < 0 ? 1.2 : 1 / 1.2)))
  if (zoom.value === 1) zoomCenter.value = 0.5
}
function resetZoom(): void {
  pinnedRange.value = null
  follow.value = true
  zoom.value = 1
  zoomCenter.value = 0.5
}

/** 暂停跟随：冻结当前可见窗口，新点不再推动窗口。 */
function pauseFollow(): void {
  if (!follow.value) return
  pinnedRange.value = { ...windowRange.value }
  follow.value = false
}

/** 跟随最新 / 暂停跟随切换。 */
function toggleFollow(): void {
  if (follow.value) pauseFollow()
  else resetZoom()
}

/** 切换到全量视图（暂停跟随）。 */
function showFull(): void {
  pinnedRange.value = null
  follow.value = false
  zoom.value = 1
  zoomCenter.value = 0.5
}

/** 全屏/窗口切换。 */
function toggleFullscreen(): void {
  minimized.value = false
  fullscreen.value = !fullscreen.value
  if (!fullscreen.value) initDialogSize()
  dragOffset.value = { x: 0, y: 0 }
}

/** 最小化/还原。 */
function toggleMinimize(): void {
  if (minimized.value) {
    minimized.value = false
    fullscreen.value = minimizedFullscreen
    return
  }
  minimizedFullscreen = fullscreen.value
  minimized.value = true
  fullscreen.value = false
}

/** 页头拖动（窗口态）。 */
function onDragStart(e: PointerEvent): void {
  if (fullscreen.value || minimized.value) return
  const target = e.target as HTMLElement
  if (target.closest('button, input, select, label, a, .range-switch')) return
  dragState = {
    sx: e.clientX, sy: e.clientY,
    ox: dragOffset.value.x, oy: dragOffset.value.y
  }
  window.addEventListener('pointermove', onDragMove)
  window.addEventListener('pointerup', onDragEnd, { once: true })
}
function onDragMove(e: PointerEvent): void {
  if (!dragState) return
  dragOffset.value = {
    x: dragState.ox + e.clientX - dragState.sx,
    y: dragState.oy + e.clientY - dragState.sy
  }
}
function onDragEnd(): void {
  dragState = null
  window.removeEventListener('pointermove', onDragMove)
}

/** 右下角自由缩放（窗口态）。 */
function onResizeStart(e: PointerEvent): void {
  if (fullscreen.value || minimized.value || !dialogEl.value) return
  e.preventDefault()
  const rect = dialogEl.value.getBoundingClientRect()
  resizeState = { sx: e.clientX, sy: e.clientY, w: rect.width, h: rect.height }
  window.addEventListener('pointermove', onResizeMove)
  window.addEventListener('pointerup', onResizeEnd, { once: true })
}
function onResizeMove(e: PointerEvent): void {
  if (!resizeState) return
  dialogSize.value = {
    w: Math.max(720, Math.min(window.innerWidth - 24, resizeState.w + e.clientX - resizeState.sx)),
    h: Math.max(420, Math.min(window.innerHeight - 24, resizeState.h + e.clientY - resizeState.sy))
  }
}
function onResizeEnd(): void {
  resizeState = null
  window.removeEventListener('pointermove', onResizeMove)
}

function onKey(e: KeyboardEvent): void {
  if (e.key !== 'Escape') return
  if (minimized.value) {
    minimized.value = false
    fullscreen.value = minimizedFullscreen
  } else if (fullscreen.value) {
    fullscreen.value = false
    initDialogSize()
  } else {
    emit('update:visible', false)
  }
}
watch(
  () => props.visible,
  (v) => {
    if (v) {
      fullscreen.value = true
      minimized.value = false
      dragOffset.value = { x: 0, y: 0 }
      initDialogSize()
      window.addEventListener('keydown', onKey)
    } else {
      window.removeEventListener('keydown', onKey)
      minimized.value = false
    }
  }
)
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKey)
  window.removeEventListener('pointermove', onDragMove)
  window.removeEventListener('pointermove', onResizeMove)
})

/** 导出 CSV 的单元格值，保留原始精度。 */
function csvValue(v: number | undefined, key?: SeriesKey): string {
  if (v == null || !Number.isFinite(v)) return ''
  if (key === 'learningRate') return v.toExponential(8)
  return String(v)
}

/** 导出当前全部指标数据为 CSV。 */
function exportCsv(): void {
  if (!props.points.length) return
  const header = ['step', 'epoch', 'loss', 'learning_rate', 'grad_norm']
  const rows = props.points.map((p) => [
    p.step,
    p.epoch ?? '',
    csvValue(metricOf(p, 'loss'), 'loss'),
    csvValue(metricOf(p, 'learningRate'), 'learningRate'),
    csvValue(metricOf(p, 'gradNorm'), 'gradNorm')
  ].join(','))
  const csv = `\ufeff${[header.join(','), ...rows].join('\n')}`
  const now = new Date()
  const pad = (n: number): string => String(n).padStart(2, '0')
  const stamp = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
  const base = (props.exportName || 'training').replace(/[\\/:*?"<>|\s]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 60)
  const a = document.createElement('a')
  a.href = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }))
  a.download = `training-metrics-${base || 'training'}-${stamp}.csv`
  a.click()
  setTimeout(() => URL.revokeObjectURL(a.href), 0)
}

function toggle(key: SeriesKey): void {
  enabled.value[key] = !enabled.value[key]
}
function close(): void {
  emit('update:visible', false)
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" :class="{ 'is-minimized': minimized }" @mousedown.self="close">
        <div
          ref="dialogEl"
          class="dialog"
          :class="{ 'is-fullscreen': fullscreen, 'is-minimized': minimized }"
          :style="dialogStyle"
          role="dialog"
          :aria-modal="!minimized"
        >
          <header class="dialog__header" @pointerdown="onDragStart">
            <div class="dialog__heading">
              <h3 class="dialog__title">{{ tt('trainingDetail.metricsTitle', '训练曲线') }}</h3>
              <span v-if="latestPoint" class="dialog__meta">
                <span v-if="live" class="live-dot" aria-hidden="true"></span>
                <span v-if="live">{{ tt('trainingDetail.chartLive', '实时') }}</span>
                <span>Step {{ latestPoint.step }}</span>
                <span v-if="latestPoint.epoch != null">· Epoch {{ fmtMetric('epoch', latestPoint.epoch) }}</span>
              </span>
            </div>
            <button
              v-if="!minimized"
              class="dialog__action"
              type="button"
              :class="{ 'is-active': tableOpen }"
              :aria-pressed="tableOpen"
              :title="tt('trainingDetail.chartData', '数据')"
              @click="tableOpen = !tableOpen"
            >
              <PhTable :size="14" />
              <span>{{ tableOpen ? tt('trainingDetail.chartHideData', '收起数据') : tt('trainingDetail.chartData', '数据') }}</span>
            </button>
            <button
              v-if="!minimized"
              class="dialog__action"
              type="button"
              :disabled="!points.length"
              :title="tt('trainingDetail.chartExportHint', '导出指标 CSV')"
              @click="exportCsv"
            >
              <PhDownloadSimple :size="14" />
              <span>{{ tt('trainingDetail.chartExport', '导出') }}</span>
            </button>
            <button
              v-if="!minimized"
              class="dialog__icon"
              type="button"
              :aria-label="tt('trainingDetail.fullscreen', '全屏')"
              :title="tt('trainingDetail.fullscreen', '全屏')"
              @click="toggleFullscreen"
            >
              <PhArrowsIn v-if="fullscreen" :size="16" />
              <PhArrowsOut v-else :size="16" />
            </button>
            <button
              class="dialog__icon"
              type="button"
              :aria-label="minimized ? tt('trainingDetail.restore', '还原') : tt('trainingDetail.minimize', '最小化')"
              :title="minimized ? tt('trainingDetail.restore', '还原') : tt('trainingDetail.minimize', '最小化')"
              @click="toggleMinimize"
            >
              <PhArrowsOutSimple v-if="minimized" :size="16" />
              <PhMinus v-else :size="16" />
            </button>
            <button class="dialog__close" type="button" aria-label="close" @click="close">
              <PhX :size="16" weight="bold" />
            </button>
          </header>

          <div class="dialog__body">
            <div class="chart-toolbar">
              <label v-for="s in seriesMeta" :key="s.key" class="legend" :class="{ 'is-off': !enabled[s.key] }">
                <input type="checkbox" :checked="enabled[s.key]" @change="toggle(s.key)" />
                <span class="legend__dot" :style="{ background: s.color }" />
                <span>{{ s.label }}</span>
              </label>
              <div class="chart-toolbar__right">
                <label class="axis-select">
                  <PhArrowsHorizontal :size="14" />
                  <span>{{ tt('trainingDetail.axisLabel', '横轴') }}</span>
                  <select v-model="axis">
                    <option v-for="o in axisOptions" :key="o.value" :value="o.value">{{ o.label }}</option>
                  </select>
                </label>
                <div class="range-switch" role="group" :aria-label="tt('trainingDetail.chartRange', '数据范围')">
                  <button
                    type="button"
                    :class="{ 'is-active': follow }"
                    :aria-pressed="follow"
                    @click="resetZoom"
                  >
                    <PhClockCounterClockwise :size="12" />
                    {{ tt('trainingDetail.chartRangeRecent', '最近 {count}', { count: FOLLOW_POINTS }) }}
                  </button>
                  <button
                    type="button"
                    :class="{ 'is-active': showAll }"
                    :aria-pressed="showAll"
                    @click="showFull"
                  >
                    <PhDatabase :size="12" />
                    {{ tt('trainingDetail.chartRangeAll', '全量数据') }}
                  </button>
                </div>
                <button
                  class="link link--icon follow-btn"
                  :class="{ 'is-paused': !follow }"
                  type="button"
                  :aria-pressed="!follow"
                  :title="follow ? tt('trainingDetail.pauseFollowHint', '暂停自动跟随，冻结当前窗口') : tt('trainingDetail.followLatestHint', '恢复自动跟随最新指标')"
                  @click="toggleFollow"
                >
                  <PhPause v-if="follow" :size="14" />
                  <PhCrosshair v-else :size="14" />
                  {{ follow ? tt('trainingDetail.pauseFollow', '暂停跟随') : tt('trainingDetail.followLatest', '跟随最新') }}
                </button>
                <label class="toggle" :title="tt('trainingDetail.emaHint', '指数移动平均（EMA），默认开启，可关闭查看原始曲线')">
                  <input v-model="smooth" type="checkbox" />
                  <PhWaveSine :size="14" />
                  {{ tt('trainingDetail.smooth', 'EMA 平滑') }}
                </label>
                <label class="toggle"><input v-model="showRaw" type="checkbox" /> {{ tt('trainingDetail.rawPoints', '原始点') }}</label>
                <button class="link link--icon" type="button" @click="resetZoom">
                  <PhArrowCounterClockwise :size="14" />{{ tt('trainingDetail.resetZoom', '复位') }}
                </button>
              </div>
            </div>

            <div class="chart-summary">
              <span class="chart-summary__title">{{ tt('trainingDetail.metricLatest', '最新') }}</span>
              <div
                v-for="s in summaries"
                v-show="enabled[s.key]"
                :key="`sum-${s.key}`"
                class="summary-item"
              >
                <span class="legend__dot" :style="{ background: s.color }" />
                <span class="summary-item__label">{{ s.label }}</span>
                <strong class="summary-item__value" tabindex="0" :data-full="fmtFull(s.key, s.latest)"
                  :title="fmtFull(s.key, s.latest)">
                  {{ fmtMetric(s.key, s.latest) }}
                </strong>
                <span
                  v-if="s.trend"
                  class="summary-item__trend"
                  :class="trendTone(s.key, s.trend)"
                  :title="trendTitle(s.trend)"
                >
                  {{ trendArrow(s.trend) }}
                  <span v-if="s.deltaPct != null">{{ Math.abs(s.deltaPct).toFixed(1) }}%</span>
                </span>
              </div>
              <span v-if="!follow" class="chart-summary__note">
                <button class="link link--icon" type="button" @click="resetZoom">
                  <PhCrosshair :size="13" />{{ tt('trainingDetail.chartBackLatest', '回到最新') }}
                </button>
              </span>
              <span v-if="follow && points.length > FOLLOW_POINTS" class="chart-summary__note">
                {{ tt('trainingDetail.chartRolling', '显示最近 {count} 点', { count: FOLLOW_POINTS }) }}
              </span>
              <span v-else-if="downsampled" class="chart-summary__note">
                {{ tt('trainingDetail.downsampled', '已降采样 {shown}/{total} 点', { shown: visiblePoints.length, total: rawVisibleCount }) }}
              </span>
            </div>

            <div class="chart">
              <div v-if="!points.length" class="chart-empty">
                <strong>{{ tt('trainingDetail.chartWaiting', '等待训练指标…') }}</strong>
                <span>{{ tt('trainingDetail.chartWaitingHint', '训练开始后将实时追加指标点') }}</span>
              </div>
              <svg
                v-else
                class="chart__svg"
                :viewBox="`0 0 ${W} ${H}`"
                preserveAspectRatio="xMidYMid meet"
                @mousemove="onMove"
                @mouseleave="hoverIndex = null"
                @click="crosshair && emit('select-point', crosshair.point)"
                @wheel="onWheel"
                @dblclick="resetZoom"
              >
                <line
                  v-for="t in xMajorTicks"
                  :key="`gx-${t.x}`"
                  :x1="t.x" :y1="PAD.top" :x2="t.x" :y2="H - PAD.bottom"
                  class="grid"
                />
                <line :x1="PAD.left" :y1="PAD.top" :x2="PAD.left" :y2="H - PAD.bottom" class="axis" />
                <line v-if="enabled.learningRate" :x1="W - PAD.right" :y1="PAD.top" :x2="W - PAD.right" :y2="H - PAD.bottom" class="axis" />
                <line v-if="enabled.gradNorm" :x1="W - PAD.right + 44" :y1="PAD.top" :x2="W - PAD.right + 44" :y2="H - PAD.bottom" class="axis axis--tertiary" />
                <line
                  v-for="(x, i) in xMinorTicks"
                  :key="`mx-${i}`"
                  :x1="x" :y1="H - PAD.bottom" :x2="x" :y2="H - PAD.bottom - 3"
                  class="tick-mark tick-mark--minor"
                />
                <line
                  v-for="t in xMajorTicks"
                  :key="`tm-${t.x}`"
                  :x1="t.x" :y1="H - PAD.bottom" :x2="t.x" :y2="H - PAD.bottom - 6"
                  class="tick-mark"
                />
                <text
                  v-for="t in xMajorTicks"
                  :key="`tx-${t.x}`"
                  :x="t.x" :y="H - PAD.bottom + 16"
                  :text-anchor="t.anchor"
                  class="tick tick--x"
                >{{ t.label }}</text>
                <line
                  v-for="(t, i) in yTicks.left"
                  :key="`gy-${i}`"
                  :x1="PAD.left" :y1="t.y" :x2="W - PAD.right" :y2="t.y"
                  class="grid grid--h"
                />
                <text
                  v-for="(t, i) in yTicks.left"
                  :key="`ly-${i}`"
                  :x="PAD.left - 6"
                  :y="t.y + 3"
                  class="tick tick--end tick--loss"
                  text-anchor="end"
                >{{ t.label }}</text>
                <template v-if="enabled.learningRate">
                  <text
                    v-for="(t, i) in yTicks.right"
                    :key="`ry-${i}`"
                    :x="W - PAD.right + 6"
                    :y="t.y + 3"
                    class="tick tick--start tick--lr"
                    text-anchor="start"
                  >{{ t.label }}</text>
                  <text :x="W - PAD.right + 6" :y="PAD.top - 7" class="tick tick--start tick--lr" text-anchor="start">LR</text>
                </template>
                <template v-if="enabled.gradNorm">
                  <text
                    v-for="(t, i) in yTicks.right2"
                    :key="`gy2-${i}`"
                    :x="W - PAD.right + 50"
                    :y="t.y + 3"
                    class="tick tick--start tick--grad"
                    text-anchor="start"
                  >{{ t.label }}</text>
                  <text :x="W - PAD.right + 50" :y="PAD.top - 7" class="tick tick--start tick--grad" text-anchor="start">Grad</text>
                </template>
                <text :x="PAD.left - 6" :y="PAD.top - 7" class="tick tick--end tick--loss" text-anchor="end">Loss</text>

                <template v-for="s in plot.series" :key="s.key">
                  <polyline
                    v-if="enabled[s.key] && s.line"
                    :points="s.line"
                    fill="none"
                    :stroke="s.color"
                    :stroke-width="s.width"
                    :stroke-dasharray="s.dash"
                    :opacity="s.opacity"
                    vector-effect="non-scaling-stroke"
                  />
                  <template v-if="enabled[s.key] && showRaw">
                    <circle v-for="(d, i) in s.dots" :key="`${s.key}-${i}`" :cx="d.x" :cy="d.y" r="1.6" :fill="s.color" />
                  </template>
                </template>

                <g v-if="crosshair" class="crosshair-layer" aria-hidden="true">
                  <line :x1="crosshair.x" :y1="PAD.top" :x2="crosshair.x" :y2="H - PAD.bottom" class="crosshair" />
                  <line :x1="PAD.left" :y1="pointerY" :x2="W - PAD.right" :y2="pointerY" class="crosshair" />
                  <circle
                    v-for="c in crosshairSeries"
                    :key="`ch-${c.key}`"
                    :cx="crosshair.x" :cy="c.y" r="2.2"
                    :fill="c.color" class="crosshair__dot"
                  />
                  <text
                    :x="crosshair.x" :y="H - 3"
                    class="crosshair-label crosshair-label--x"
                    text-anchor="middle"
                  >{{ crosshair.xLabel }}</text>
                  <text
                    v-for="c in crosshairSeries"
                    :key="`cl-${c.key}`"
                    :x="c.key === 'loss' ? PAD.left - 7 : W - PAD.right + (c.key === 'gradNorm' ? 50 : 7)"
                    :y="c.y + 2"
                    :text-anchor="c.key === 'loss' ? 'end' : 'start'"
                    :fill="c.color"
                    class="crosshair-label"
                  >{{ fmtMetric(c.key, c.value) }}</text>
                </g>
              </svg>

              <div v-if="crosshair" class="chart__tooltip"
                :style="{ left: tooltipPos.x + 'px', top: tooltipPos.y + 'px' }">
                <div class="tooltip__head">{{ tooltipTitle }}</div>
                <div v-for="s in seriesMeta" :key="s.key" v-show="enabled[s.key]" class="tooltip__row">
                  <span class="tooltip__dot" :style="{ background: s.color }" />
                  <span>{{ s.label }}</span>
                  <span class="tooltip__values" :title="fmtFull(s.key, seriesValueAt(s.key, crosshair.index))">
                    <strong>{{ fmtMetric(s.key, seriesValueAt(s.key, crosshair.index)) }}</strong>
                    <small v-if="smooth" class="tooltip__ema">
                      EMA {{ fmtMetric(s.key, seriesSmoothAt(s.key, crosshair.index)) }}
                    </small>
                  </span>
                </div>
              </div>
            </div>

            <div v-if="tableOpen" class="table-wrap">
              <table class="metrics-table">
                <thead>
                  <tr>
                    <th>{{ tt('trainingDetail.colStep', '步') }}</th>
                    <th>{{ tt('trainingDetail.colEpoch', '轮次') }}</th>
                    <th>Loss</th>
                    <th>LR</th>
                    <th>{{ tt('trainingDetail.colGradNorm', '梯度范数') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr
                    v-for="(p, i) in visiblePoints"
                    @click="emit('select-point', p)"
                    :key="`${p.step}-${i}`"
                    :class="{ 'is-hover': hoverIndex === i }"
                    @mouseenter="hoverIndex = i"
                    @mouseleave="hoverIndex = null"
                  >
                    <td>{{ p.step }}</td>
                    <td>{{ fmtMetric('epoch', p.epoch) }}</td>
                    <td :title="fmtFull('loss', metricOf(p, 'loss'))">{{ fmtMetric('loss', metricOf(p, 'loss')) }}</td>
                    <td :title="fmtFull('learningRate', metricOf(p, 'learningRate'))">{{ fmtMetric('learningRate', metricOf(p, 'learningRate')) }}</td>
                    <td :title="fmtFull('gradNorm', metricOf(p, 'gradNorm'))">{{ fmtMetric('gradNorm', metricOf(p, 'gradNorm')) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
          <div
            v-if="!fullscreen && !minimized"
            class="resize-handle"
            :title="tt('trainingDetail.dragResize', '拖动页头移动，拖动右下角缩放')"
            @pointerdown="onResizeStart"
          />
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay {
  position: fixed;
  inset: 0;
  z-index: 2100;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--overlay);
}
.dialog-overlay.is-minimized {
  background: transparent;
  pointer-events: none;
}
.dialog-overlay.is-minimized .dialog {
  pointer-events: auto;
}
.dialog {
  position: relative;
  width: min(1120px, 92vw);
  height: min(780px, 88vh);
  max-width: calc(100vw - var(--space-8));
  max-height: calc(100vh - var(--space-8));
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.dialog.is-fullscreen {
  width: 100vw;
  height: 100vh;
  max-width: none;
  max-height: none;
  border-radius: 0;
}
.dialog.is-minimized {
  position: fixed;
  left: 24px;
  bottom: 24px;
  width: min(460px, calc(100vw - 48px));
  height: auto;
  max-height: none;
  border-radius: var(--radius-lg);
}
.dialog.is-minimized .dialog__body,
.dialog.is-minimized .resize-handle {
  display: none;
}
.resize-handle {
  position: absolute;
  right: 2px;
  bottom: 2px;
  width: 16px;
  height: 16px;
  cursor: nwse-resize;
  z-index: 6;
}
.resize-handle::after {
  content: '';
  position: absolute;
  right: 3px;
  bottom: 3px;
  width: 8px;
  height: 8px;
  border-right: 2px solid var(--text-tertiary);
  border-bottom: 2px solid var(--text-tertiary);
  opacity: 0.7;
}
.dialog__header {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--border);
  user-select: none;
  touch-action: none;
}
.dialog:not(.is-fullscreen):not(.is-minimized) .dialog__header {
  cursor: move;
}
.dialog__heading {
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  flex: 1;
  min-width: 0;
}
.dialog__title {
  margin: 0;
  font-size: var(--fs-h3);
  font-weight: var(--fw-semibold);
}
.dialog__meta {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--text-tertiary);
  font-size: var(--fs-caption);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.live-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--color-success);
  box-shadow: 0 0 0 3px var(--color-success-soft);
  animation: live-pulse 1.8s ease-in-out infinite;
}
@keyframes live-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.45; }
}
@media (prefers-reduced-motion: reduce) {
  .live-dot { animation: none; }
}
.dialog__icon,
.dialog__close {
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
}
.dialog__action {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 28px;
  padding: 0 8px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--fs-caption);
  cursor: pointer;
}
.dialog__action:hover:not(:disabled) {
  border-color: var(--color-primary);
  color: var(--color-primary);
}
.dialog__action.is-active {
  border-color: var(--color-primary);
  background: var(--color-primary-soft);
  color: var(--color-primary);
}
.dialog__action:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}
.dialog__body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
}
.chart-toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  flex-wrap: wrap;
}
.chart-toolbar__right {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: var(--space-3);
  font-size: var(--fs-small);
}
.legend,
.toggle,
.axis-select {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  font-size: var(--fs-small);
}
.legend {
  height: 26px;
  padding: 0 9px;
  border: 1px solid var(--border);
  border-radius: var(--radius-full);
  background: var(--bg-surface);
}
.legend input {
  width: 12px;
  height: 12px;
  margin: 0;
  accent-color: var(--color-primary);
}
.legend:has(input:checked) {
  border-color: color-mix(in srgb, var(--color-primary) 35%, var(--border));
  background: var(--color-primary-soft);
}
.legend.is-off {
  opacity: 0.45;
}
.toggle {
  gap: 5px;
  color: var(--text-secondary);
}
.axis-select select {
  height: 26px;
}
.range-switch {
  display: inline-flex;
  padding: 2px;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-muted);
}
.range-switch button {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 24px;
  padding: 0 8px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: var(--fs-caption);
  cursor: pointer;
}
.range-switch button.is-active {
  background: var(--bg-surface);
  color: var(--text-primary);
  box-shadow: var(--shadow-sm);
}
.follow-btn.is-paused {
  color: var(--color-primary);
}
.chart-summary {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-wrap: wrap;
  min-height: 48px;
  font-size: var(--fs-small);
}
.chart-summary__title {
  color: var(--text-tertiary);
  font-size: var(--fs-caption);
  margin-right: 2px;
}
.summary-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 34px;
  padding: 4px 10px;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-muted);
}
.summary-item__label {
  color: var(--text-tertiary);
}
.summary-item__value {
  position: relative;
  font-variant-numeric: tabular-nums;
  min-width: 76px;
  text-align: right;
  cursor: help;
}
.summary-item__value:hover::after,
.summary-item__value:focus-visible::after {
  content: attr(data-full);
  position: absolute;
  left: 50%;
  bottom: calc(100% + 6px);
  transform: translateX(-50%);
  padding: 4px 7px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--bg-elevated);
  color: var(--text-primary);
  box-shadow: var(--shadow-md);
  font-size: var(--fs-caption);
  white-space: nowrap;
  z-index: 20;
  pointer-events: none;
}
.summary-item__trend {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  font-size: var(--fs-caption);
  font-variant-numeric: tabular-nums;
}
.summary-item__trend.is-good { color: var(--color-success); }
.summary-item__trend.is-bad { color: var(--color-danger); }
.summary-item__trend.is-neutral { color: var(--text-tertiary); }
.chart-summary__note {
  margin-left: auto;
  color: var(--text-tertiary);
  font-size: var(--fs-caption);
}
.legend__dot,
.tooltip__dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
}
.axis-select select {
  height: 26px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
}
.chart {
  position: relative;
  flex: 1 1 60%;
  min-height: 180px;
}
.chart-empty {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  color: var(--text-tertiary);
  font-size: var(--fs-small);
  text-align: center;
}
.chart-empty strong { color: var(--text-secondary); }
.chart__svg {
  width: 100%;
  height: 100%;
  cursor: crosshair;
}
.grid {
  stroke: var(--border);
  stroke-width: 1;
  opacity: 0.35;
}
.grid--h {
  opacity: 0.22;
}
.axis {
  stroke: var(--border);
  stroke-width: 1;
}
.axis--tertiary {
  stroke-dasharray: 3 3;
  opacity: 0.7;
}
.tick {
  font-size: 6px;
  fill: var(--text-tertiary);
  text-anchor: middle;
  font-variant-numeric: tabular-nums;
}
.tick-mark {
  stroke: var(--text-tertiary);
  stroke-width: 0.5;
  opacity: 0.55;
  vector-effect: non-scaling-stroke;
}
.tick-mark--minor {
  opacity: 0.3;
}
.tick--loss { fill: var(--chart-loss); }
.tick--lr { fill: var(--chart-lr); }
.tick--grad { fill: var(--chart-grad); }
.tick--end {
  text-anchor: end;
}
.tick--start {
  text-anchor: start;
}
.crosshair-layer {
  pointer-events: none;
}
.crosshair {
  stroke: var(--color-primary);
  stroke-width: 0.65;
  stroke-dasharray: 4 4;
  vector-effect: non-scaling-stroke;
}
.crosshair__dot {
  stroke: var(--bg-elevated);
  stroke-width: 0.8;
}
.crosshair-label {
  font-size: 7px;
  font-weight: var(--fw-semibold);
  font-variant-numeric: tabular-nums;
  paint-order: stroke;
  stroke: var(--bg-elevated);
  stroke-width: 2.5px;
  stroke-linejoin: round;
}
.crosshair-label--x {
  fill: var(--text-primary);
}
.chart__tooltip {
  position: absolute;
  min-width: 190px;
  max-width: 260px;
  pointer-events: none;
  z-index: 5;
  padding: var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-elevated);
  box-shadow: var(--shadow-lg);
  font-size: var(--fs-small);
}
.tooltip__head {
  font-weight: var(--fw-semibold);
  margin-bottom: 4px;
}
.tooltip__row {
  display: flex;
  align-items: center;
  gap: 6px;
}
.tooltip__values {
  margin-left: auto;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  font-variant-numeric: tabular-nums;
}
.tooltip__ema {
  color: var(--text-tertiary);
  font-size: var(--fs-caption);
}
.table-wrap {
  flex: 0 0 auto;
  max-height: 30%;
  overflow: auto;
  border-top: 1px solid var(--border);
}
.metrics-table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--fs-small);
}
.metrics-table th,
.metrics-table td {
  padding: 4px 8px;
  border-bottom: 1px solid var(--border);
  text-align: right;
  font-variant-numeric: tabular-nums;
}
.metrics-table thead th {
  position: sticky;
  top: 0;
  background: var(--bg-surface);
  z-index: 1;
}
.metrics-table th:first-child,
.metrics-table td:first-child {
  text-align: left;
}
.metrics-table tbody tr.is-hover {
  background: var(--color-primary-soft, var(--bg-muted, rgba(0, 0, 0, 0.04)));
}
.dialog-enter-active,
.dialog-leave-active {
  transition: opacity var(--transition-normal);
}
.dialog-enter-from,
.dialog-leave-to {
  opacity: 0;
}
</style>
