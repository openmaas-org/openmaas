/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 引擎作业（节点侧作业容器）只读详情。 */
import { api } from './client'

export interface EngineJobDetail {
  engineJobId: string
  trainingJobId?: string | number | null
  nodeId?: string | null
  image?: string | null
  containerId?: string | null
  status?: string | null
  exitCode?: number | null
  createdAt?: string | null
  startedAt?: string | null
  finishedAt?: string | null
}

/** 查询引擎作业详情。 */
export async function getEngineJob(id: string): Promise<EngineJobDetail> {
  return api.get<EngineJobDetail>(`/engine-jobs/${encodeURIComponent(id)}`)
}
