/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { listBaseModels } from './baseModels'
import { listPullTasks } from './pullTasks'
import { listAllNodes } from './nodes'
import { listDatasets } from './datasets'
import { listTrainingJobs } from './training'
import { api } from './client'
import type { PullTask } from './types'

/**
 * 仪表盘聚合 —— 对照规划文档 §2.1（无聚合接口，前端组合）
 *
 * 存储用量后端缺口 → storageUsed 固定 null（页面显示“待接入”）。
 * 各请求独立容错，任一失败不影响整体。
 */

export interface DashboardStats {
  baseModelTotal: number
  baseModelAvailable: number
  pullTaskRunning: number
  pullTaskSuccess24h: number
  pullTaskFail24h: number
  onlineNodes: number
  nodeDistribution: Record<string, number>
  recentPulls: PullTask[]
  datasetTotal: number
  datasetReady: number
  datasetSyncing: number
  trainingTotal: number
  trainingRunning: number
  trainingQueued: number
  trainingSucceeded: number
}

/** 存储用量（独立加载）。 */
export interface StorageStats {
  usedBytes: number
  freeBytes: number | null
  totalBytes: number | null
}

interface RawStorage {
  usedBytes: string | number
  freeBytes?: string | number
  totalBytes?: string | number
  buckets?: Array<{ name: string; bytes: string | number; objects: number }>
}

const EMPTY_PAGE = { items: [], total: 0, page: 1, size: 1 }

/** 并行汇总仪表盘主数据（不含存储：存储接口独立加载，避免被慢接口拖累）。 */
export async function getDashboardStats(): Promise<DashboardStats> {
  const [total, available, pullTasks, nodes, datasets, trainings] = await Promise.all([
    listBaseModels({ page: 1, size: 1 }).catch(() => EMPTY_PAGE),
    listBaseModels({ page: 1, size: 1, status: 'available' }).catch(() => EMPTY_PAGE),
    listPullTasks({ page: 1, size: 100 }).catch(() => EMPTY_PAGE),
    listAllNodes().catch(() => []),
    listDatasets({ page: 1, size: 100 }).catch(() => EMPTY_PAGE),
    listTrainingJobs({ page: 1, size: 100 }).catch(() => EMPTY_PAGE)
  ])

  const dayAgo = Date.now() - 86_400_000
  const running = pullTasks.items.filter((t) => t.status === 'running')
  const recent = pullTasks.items.filter(
    (t) => t.createdAt && new Date(t.createdAt).getTime() >= dayAgo
  )

  const nodeDistribution: Record<string, number> = {}
  for (const node of nodes) {
    nodeDistribution[node.runtimeType] = (nodeDistribution[node.runtimeType] ?? 0) + 1
  }

  return {
    baseModelTotal: total.total,
    baseModelAvailable: available.total,
    pullTaskRunning: running.length,
    pullTaskSuccess24h: recent.filter((t) => t.status === 'succeeded').length,
    pullTaskFail24h: recent.filter((t) => t.status === 'failed').length,
    onlineNodes: nodes.filter((n) => n.online).length,
    nodeDistribution,
    recentPulls: pullTasks.items.slice(0, 5),
    datasetTotal: datasets.total,
    datasetReady: datasets.items.filter((d) => d.status === 'ready').length,
    datasetSyncing: datasets.items.filter((d) => d.status === 'syncing').length,
    trainingTotal: trainings.total,
    trainingRunning: trainings.items.filter((t) => t.status === 'running').length,
    trainingQueued: trainings.items.filter((t) => t.status === 'queued').length,
    trainingSucceeded: trainings.items.filter((t) => t.status === 'succeeded').length
  }
}

/** 存储用量（独立加载；后端聚合可能较慢，勿阻塞仪表盘主数据）。 */
export async function getStorageStats(): Promise<StorageStats | null> {
  const raw = await api.get<RawStorage>('/stats/storage').catch(() => null)
  if (!raw) return null
  return {
    usedBytes: Number(raw.usedBytes) || 0,
    freeBytes: raw.freeBytes != null ? Number(raw.freeBytes) : null,
    totalBytes: raw.totalBytes != null ? Number(raw.totalBytes) : null
  }
}
