/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'

const FILE_SERVICE = (import.meta.env.VITE_FILE_SERVICE_URL || '').replace(/\/$/, '')
const FILE_API = `${FILE_SERVICE}/api/v1/files`

/** 异步打包任务。 */
export interface FileBundleJob {
  id: string
  status: 'queued' | 'running' | 'succeeded' | 'failed'
  message?: string
  fileCount?: number
  sizeBytes?: number
  downloadUrl?: string
  expiresInSeconds?: number
  expiresAt?: string
}

/** 是否支持 file-service 异步打包。 */
export const fileBundleAvailable = Boolean(FILE_SERVICE)

/** 提交异步打包。 */
export async function createFileBundle(domain: string, id: string | number): Promise<FileBundleJob> {
  return api.post<FileBundleJob>(`${FILE_API}/export-bundles`, { domain, id })
}

/** 查询异步打包任务。 */
export async function getFileBundle(id: string): Promise<FileBundleJob> {
  return api.get<FileBundleJob>(`${FILE_API}/export-bundles/${id}`)
}
