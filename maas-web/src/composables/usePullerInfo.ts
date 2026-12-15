/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 拉取器信息：拉取器 → 宿主节点/容器解析，及容器实时指标轮询。
 */
import { onBeforeUnmount, ref } from 'vue'
import { getComponentMetrics, type ComponentMetrics } from '@/api/components'
import type { Node, NodeComponent } from '@/api/nodes'
import type { ModelPuller } from '@/api/baseModels'

/** 解析结果。 */
export interface ResolvedPuller {
  puller?: ModelPuller
  /** 宿主机节点 */
  node?: Node
  /** 拉取器容器（组件） */
  component?: NodeComponent
  /** 展示名：宿主名 · 容器名（回退 nodeId） */
  label: string
}

/** 解析拉取器对应的宿主节点与容器（含预置组件回退）。 */
export function resolvePuller(
  puller: ModelPuller | undefined,
  nodes: Node[],
  components: NodeComponent[]
): ResolvedPuller {
  if (!puller) return { label: '' }
  const node = nodes.find((n) => n.nodeId === puller.nodeId)
  let component = components.find((c) => c.role === 'model-puller' && c.nodeId === puller.nodeId)
  let hostname = node?.hostname
  if (!component) {
    // 预置拉取器（nodeId 非节点，如 puller-1）：回退到 platform:model-puller
    const preset = components.find(
      (c) => c.role === 'model-puller' && String(c.componentId || '').startsWith('platform:')
    )
    if (preset) {
      component = preset
      hostname = hostname || nodes.find((n) => n.nodeId === preset.nodeId)?.hostname
    }
  }
  const nodeName = hostname || puller.nodeId
  return {
    puller,
    node,
    component,
    label: component?.name ? `${nodeName} · ${component.name}` : nodeName
  }
}

/** 容器实时指标轮询（默认 5s，页面隐藏时暂停）。 */
export function usePullerMetrics(intervalMs = 5000) {
  const metrics = ref<ComponentMetrics | null>(null)
  const loading = ref(false)
  let timer: ReturnType<typeof setInterval> | null = null
  let componentId: string | undefined

  async function refresh(): Promise<void> {
    if (!componentId) {
      metrics.value = null
      return
    }
    loading.value = true
    try {
      metrics.value = await getComponentMetrics(componentId)
    } catch {
      metrics.value = null
    } finally {
      loading.value = false
    }
  }

  function start(id?: string): void {
    componentId = id
    stop()
    void refresh()
    timer = setInterval(() => {
      // 页面隐藏或上一轮仍在途则跳过，避免慢接口下请求叠加
      if (!document.hidden && !loading.value) void refresh()
    }, intervalMs)
  }

  function stop(): void {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  }

  onBeforeUnmount(stop)
  return { metrics, loading, start, stop, refresh }
}
