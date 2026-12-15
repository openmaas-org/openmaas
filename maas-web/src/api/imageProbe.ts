/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 镜像产物可用性探测（后台异步，避免阻塞列表首屏）。 */
import { api } from './client'

/** 批量探测产物是否在本地仓库可用：返回 id → available。 */
export async function probeImageArtifacts(ids: Array<string | number>): Promise<Record<string, boolean>> {
  if (!ids.length) return {}
  return api.get<Record<string, boolean>>('/images/artifacts/probe', {
    params: { ids: ids.join(',') },
    timeout: 30000
  })
}
