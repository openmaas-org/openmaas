/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBeforeUnmount, ref } from 'vue'

/**
 * 智伴浮窗拖拽 + 边角吸附。
 *
 * 传入元素尺寸提供函数与位置回调；拖拽中实时更新 pos，松手后吸附到最近边角。
 */

interface Pos {
  left: number
  top: number
}

const MARGIN = 16

export function useAssistantDrag(
  getSize: () => { width: number; height: number },
  initial: Pos | null,
  onDrop: (pos: Pos) => void
) {
  const pos = ref<Pos>(
    initial ?? {
      left: Math.max(MARGIN, window.innerWidth - getSize().width - 24),
      top: Math.max(MARGIN, window.innerHeight - getSize().height - 24)
    }
  )
  const dragging = ref(false)
  const moved = ref(false)
  let start = { x: 0, y: 0, left: 0, top: 0 }

  function clamp(value: number, min: number, max: number): number {
    return Math.min(Math.max(value, min), max)
  }

  function onMove(e: PointerEvent): void {
    const size = getSize()
    if (Math.abs(e.clientX - start.x) > 4 || Math.abs(e.clientY - start.y) > 4) {
      moved.value = true
    }
    const left = clamp(start.left + (e.clientX - start.x), 0, window.innerWidth - size.width)
    const top = clamp(start.top + (e.clientY - start.y), 0, window.innerHeight - size.height)
    pos.value = { left, top }
  }

  function onUp(): void {
    dragging.value = false
    window.removeEventListener('pointermove', onMove)
    window.removeEventListener('pointerup', onUp)
    const size = getSize()
    const left = pos.value.left + size.width / 2 < window.innerWidth / 2
      ? MARGIN
      : window.innerWidth - size.width - MARGIN
    const top = pos.value.top + size.height / 2 < window.innerHeight / 2
      ? MARGIN
      : window.innerHeight - size.height - MARGIN
    pos.value = { left, top }
    onDrop(pos.value)
  }

  /** 将当前位置夹取到视口内（切换球/面板尺寸时调用）。 */
  function clampToViewport(size: { width: number; height: number }): void {
    pos.value = {
      left: clamp(pos.value.left, 0, Math.max(0, window.innerWidth - size.width)),
      top: clamp(pos.value.top, 0, Math.max(0, window.innerHeight - size.height))
    }
  }

  function onPointerDown(e: PointerEvent): void {
    dragging.value = true
    moved.value = false
    start = { x: e.clientX, y: e.clientY, left: pos.value.left, top: pos.value.top }
    window.addEventListener('pointermove', onMove)
    window.addEventListener('pointerup', onUp)
    e.preventDefault()
  }

  onBeforeUnmount(() => {
    window.removeEventListener('pointermove', onMove)
    window.removeEventListener('pointerup', onUp)
  })

  return { pos, dragging, moved, onPointerDown, clampToViewport }
}
