<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** UML 状态图（自研 SVG，纵向分层）：初始实心圆 → 状态圆角矩形 → 终态 bullseye；箭头标事件。 */
import { computed, ref } from 'vue'
import { FLOW_COLORS, flowColorOf } from '@/utils/flowColors'

export interface FlowState { wire: string; type: string }
export interface FlowTransition { from: string; event: string; to: string }

const props = defineProps<{ states: FlowState[]; transitions: FlowTransition[]; current?: string }>()

// 尺寸为原始 2/3（方框与文字同步缩小）
const NODE_W = 62
const NODE_H = 17
const COL_GAP = 12
const ROW_H = 56
const MARGIN_X = 18
const TOP = 22

const hover = ref<string | null>(null)


/** 状态行（层级）：按语义从初始到终态自上而下。 */
const ROW: Record<string, number> = {
  pending: 1, queued: 1, running: 2, paused: 2, cancelling: 2,
  succeeded: 3, failed: 3, cancelled: 3, abandoned: 3
}

const layout = computed(() => {
  const rows = new Map<number, FlowState[]>()
  for (const s of props.states) {
    const r = ROW[s.wire] ?? 2
    if (!rows.has(r)) rows.set(r, [])
    rows.get(r)!.push(s)
  }
  const maxCols = Math.max(1, ...[...rows.values()].map((a) => a.length))
  const width = MARGIN_X * 2 + maxCols * NODE_W + (maxCols - 1) * COL_GAP + 60
  const pos = new Map<string, { x: number; y: number; row: number; idx: number }>()
  for (const [r, list] of rows) {
    const total = list.length * NODE_W + (list.length - 1) * COL_GAP
    const startX = (width - total) / 2
    list.forEach((s, i) => pos.set(s.wire, { x: startX + i * (NODE_W + COL_GAP), y: TOP + r * ROW_H, row: r, idx: i }))
  }
  const pending = pos.get('pending')
  const start = { x: pending ? pending.x + NODE_W / 2 : width / 2, y: (pending ? pending.y : TOP + ROW_H) - ROW_H }
  const terminalY = TOP + 3 * ROW_H
  const finalY = terminalY + NODE_H + ROW_H
  const finalX = width / 2
  const height = finalY + 16
  return { pos, width, height, start, finalX, finalY }
})

const nodes = computed(() => props.states.map((s) => {
  const p = layout.value.pos.get(s.wire)!
  return { ...s, ...p }
}))

interface Edge { from: string; to: string; event: string; d: string; lx: number; ly: number }
const edges = computed<Edge[]>(() => {
  const out: Edge[] = []
  const { pos } = layout.value
  const groupCount = new Map<string, number>()
  const groupIndex = new Map<string, number>()
  for (const tr of props.transitions) {
    const b = pos.get(tr.to)
    if (!b) continue
    const gk = tr.from + '>' + b.row
    groupCount.set(gk, (groupCount.get(gk) || 0) + 1)
  }
  const bezMid = (p0: number[], p1: number[], p2: number[], p3: number[]) => [
    (p0[0] + 3 * p1[0] + 3 * p2[0] + p3[0]) / 8,
    (p0[1] + 3 * p1[1] + 3 * p2[1] + p3[1]) / 8
  ]
  const push = (from: string, to: string, event: string, p0: number[], p1: number[], p2: number[], p3: number[]) => {
    out.push({ from, to, event,
      d: `M ${p0[0]} ${p0[1]} C ${p1[0]} ${p1[1]} ${p2[0]} ${p2[1]} ${p3[0]} ${p3[1]}`,
      ...(() => { const m = bezMid(p0, p1, p2, p3); return { lx: m[0], ly: m[1], hbx: 0, hby: 0 } })() })
  }
  for (const tr of props.transitions) {
    const a = pos.get(tr.from)
    const b = pos.get(tr.to)
    if (!a || !b) continue
    const ax = a.x + NODE_W / 2
    const bx = b.x + NODE_W / 2
    const gk = tr.from + '>' + b.row
    const idx = groupIndex.get(gk) || 0
    groupIndex.set(gk, idx + 1)
    const cnt = groupCount.get(gk) || 1
    const fan = cnt > 1 ? (idx - (cnt - 1) / 2) * 22 : 0
    if (b.row > a.row) {
      const y1 = a.y + NODE_H
      const y2 = b.y
      const my = (y1 + y2) / 2
      const dir = bx >= ax ? 1 : -1
      const bow = (14 + Math.abs(bx - ax) * 0.16) * dir + fan
      push(tr.from, tr.to, tr.event, [ax, y1], [ax + bow, my], [bx + bow, my], [bx, y2])
    } else if (b.row === a.row) {
      const y = a.y + NODE_H / 2
      const left = a.x > b.x
      const x1 = left ? a.x : a.x + NODE_W
      const x2 = left ? b.x + NODE_W : b.x
      const lift = 14 + Math.abs(x2 - x1) * 0.18 + Math.abs(fan) * 0.5
      push(tr.from, tr.to, tr.event, [x1, y], [x1 + (left ? -lift : lift), y - lift], [x2 + (left ? lift : -lift), y - lift], [x2, y])
    } else {
      const xr = Math.min(layout.value.width - 4, Math.max(a.x, b.x) + NODE_W + 18 + idx * 12)
      const y1 = a.y + NODE_H / 2
      const y2 = b.y + NODE_H / 2
      push(tr.from, tr.to, tr.event, [a.x + NODE_W, y1], [xr, y1], [xr, y2], [b.x + NODE_W, y2])
    }
  }
  const p = pos.get('pending')
  if (p) {
    push('__start', 'pending', '', [layout.value.start.x, layout.value.start.y],
      [layout.value.start.x, (layout.value.start.y + p.y) / 2],
      [p.x + NODE_W / 2, (layout.value.start.y + p.y) / 2], [p.x + NODE_W / 2, p.y])
  }
  for (const w of ['succeeded', 'cancelled', 'abandoned']) {
    const t2 = pos.get(w)
    if (!t2) continue
    const sx = t2.x + NODE_W / 2
    const sy = t2.y + NODE_H
    push(w, '__final', '', [sx, sy], [sx, (sy + layout.value.finalY) / 2],
      [layout.value.finalX, (sy + layout.value.finalY) / 2], [layout.value.finalX, layout.value.finalY - 6])
  }
  return out
})

/** 事件标签防重叠：按近似包围盒，贪心上下微调。 */
const labels = computed(() => {
  const my = edges.value.filter((e) => e.event).map((e) => ({
    text: e.event, x: e.lx, y: e.ly, w: e.event.length * 3.4 + 4, h: 7
  }))
  const overlaps = (a: { x: number; y: number; w: number; h: number }, b: typeof a) =>
    Math.abs(a.x - b.x) < (a.w + b.w) / 2 && Math.abs(a.y - b.y) < (a.h + b.h) / 2
  for (let pass = 0; pass < 6; pass++) {
    for (let i = 0; i < my.length; i++) {
      for (let j = i + 1; j < my.length; j++) {
        if (!overlaps(my[i], my[j])) continue
        const dy = (my[j].y >= my[i].y ? 1 : -1) * (my[i].h + my[j].h) / 2 + 1
        my[j].y += dy
      }
    }
  }
  return my
})
</script>

<template>
  <div class="flow">
    <svg :viewBox="`0 0 ${layout.width} ${layout.height}`" class="flow__svg" preserveAspectRatio="xMidYMid meet">
      <defs>
        <marker id="sf-arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="4.5" markerHeight="4.5" orient="auto-start-reverse">
          <path d="M 0 0 L 10 5 L 0 10 z" fill="var(--text-secondary)" />
        </marker>
      </defs>
      <!-- 初始态 -->
      <circle :cx="layout.start.x" :cy="layout.start.y" r="4" class="flow__start" />
      <!-- 边 -->
      <g>
        <path v-for="(e, i) in edges" :key="'e' + i" :d="e.d" class="flow__edge"
          :class="{ 'is-active': current && e.from === current, 'is-hover': hover === e.from + e.event + e.to }"
          marker-end="url(#sf-arrow)"
          @mouseenter="hover = e.from + e.event + e.to" @mouseleave="hover = null" />
        <text v-for="(l, i) in labels" :key="'l' + i" :x="l.x" :y="l.y" class="flow__edge-label" text-anchor="middle">{{ l.text }}</text>
      </g>
      <!-- 状态节点 -->
      <g v-for="n in nodes" :key="n.wire">
        <rect :x="n.x" :y="n.y" :width="NODE_W" :height="NODE_H" rx="7" class="flow__node"
          :style="{ stroke: flowColorOf(n.wire) || FLOW_COLORS.working, fill: current === n.wire ? (flowColorOf(n.wire) || FLOW_COLORS.working) : 'var(--bg-surface)' }" />
        <text :x="n.x + NODE_W / 2" :y="n.y + NODE_H / 2 + 2.4" text-anchor="middle" class="flow__node-label"
          :style="{ fill: current === n.wire ? '#fff' : (flowColorOf(n.wire) || FLOW_COLORS.working) }">{{ n.wire }}</text>
      </g>
      <!-- 终态 bullseye -->
      <g class="flow__final">
        <circle :cx="layout.finalX" :cy="layout.finalY" r="6" class="flow__final-outer" />
        <circle :cx="layout.finalX" :cy="layout.finalY" r="3.4" class="flow__final-inner" />
      </g>
    </svg>
    <div class="flow__legend">
      <span><i class="dot" :style="{ background: FLOW_COLORS.initial }" />初始</span>
      <span><i class="dot" :style="{ background: FLOW_COLORS.working }" />进行</span>
      <span><i class="dot" :style="{ background: FLOW_COLORS.success }" />成功</span>
      <span><i class="dot" :style="{ background: FLOW_COLORS.error }" />失败</span>
      <span><i class="dot" :style="{ background: FLOW_COLORS.terminal }" />终止</span>
    </div>
  </div>
</template>

<style scoped>
.flow { width: 100%; overflow: auto; }
.flow__svg { width: 100%; height: auto; }
.flow__start { fill: var(--text-primary); }
.flow__edge { fill: none; stroke: var(--text-secondary); stroke-width: 1; opacity: 0.5; cursor: pointer; }
.flow__edge.is-active { stroke: var(--color-primary); opacity: 0.95; stroke-width: 1.3; }
.flow__edge.is-hover { stroke: var(--color-primary); opacity: 1; stroke-width: 1.5; }
.flow__edge-label { fill: var(--text-secondary); font-size: 6px; }
.flow__node { stroke-width: 1.2; }
.flow__node-label { font-size: 7px; font-family: var(--font-mono, monospace); }
.flow__final-outer { fill: none; stroke: var(--text-primary); stroke-width: 1.4; }
.flow__final-inner { fill: var(--text-primary); }
.flow__legend { display: flex; flex-wrap: wrap; gap: var(--space-3); font-size: var(--fs-small); color: var(--text-secondary); margin-top: var(--space-1); }
.flow__legend .dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 4px; }
</style>
