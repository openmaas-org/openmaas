/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { reactive, ref } from 'vue'
import {
  abortDirectUpload,
  completeDirectUpload,
  finalizeDirectUpload,
  initDirectUpload,
  presignDirectPart
} from '@/api/datasets'

/** 单个上传项状态。 */
export interface UploadItem {
  path: string
  size: number
  uploaded: number
  status: 'pending' | 'uploading' | 'done' | 'failed' | 'cancelled'
  error?: string
}

interface ResumeState {
  key: string
  uploadId: string
  parts: Record<number, string>
  partSize: number
}

const PART_CONCURRENCY = 3

/**
 * 数据集浏览器直传：多文件/目录、分片、断点续传（localStorage 记忆分片 ETag）。
 *
 * - 小文件整对象 PUT；大文件分片预签名 PUT，仅对未完成分片重传；
 * - 全部完成后调用 finalize 写清单并置数据集可用。
 *
 * @param datasetId 数据集 ID
 * @param onDone    收尾完成回调
 * @param stripRoot 是否剥离所选顶层文件夹名（默认 true：v1/ 即数据集根）
 */
export function useDatasetUpload(datasetId: () => string, onDone?: () => void,
                                 stripRoot: boolean | (() => boolean) = true) {
  const items = reactive<UploadItem[]>([])
  const uploading = ref(false)
  const failed = ref(false)
  const strip = typeof stripRoot === 'function' ? stripRoot : () => stripRoot

  /** 目标相对路径：剥离所选顶层文件夹名，仅保留其内容与内部子目录。 */
  function relPath(file: File): string {
    const wp = (file as File & { webkitRelativePath?: string }).webkitRelativePath || ''
    if (wp && wp.includes('/')) {
      const segments = wp.split('/')
      if (strip()) {
        segments.shift()
      }
      return segments.join('/')
    }
    return file.name
  }

  function resumeKey(path: string, size: number, lastModified: number): string {
    return `maas.upload.${datasetId()}.${path}.${size}.${lastModified}`
  }

  function readResume(key: string): ResumeState | null {
    try {
      const raw = localStorage.getItem(key)
      return raw ? (JSON.parse(raw) as ResumeState) : null
    } catch {
      return null
    }
  }

  function writeResume(key: string, state: ResumeState): void {
    try {
      localStorage.setItem(key, JSON.stringify(state))
    } catch { /* ignore */ }
  }

  function clearResume(key: string): void {
    try {
      localStorage.removeItem(key)
    } catch { /* ignore */ }
  }

  /** PUT 一个分片（含断点续传），返回 etag。 */
  async function uploadPart(
    item: UploadItem,
    file: File,
    rkey: string,
    resume: ResumeState,
    uploadId: string,
    partSize: number,
    partNumber: number
  ): Promise<string> {
    const existing = resume.parts[partNumber]
    if (existing) {
      item.uploaded += Math.min(partSize, file.size - (partNumber - 1) * partSize)
      return existing
    }
    const start = (partNumber - 1) * partSize
    const blob = file.slice(start, Math.min(start + partSize, file.size))
    const url = await presignDirectPart(datasetId(), resume.key, uploadId, partNumber)
    const resp = await fetch(url, { method: 'PUT', body: blob })
    if (!resp.ok) {
      throw new Error(`分片 ${partNumber} 上传失败: HTTP ${resp.status}`)
    }
    const etag = (resp.headers.get('ETag') || resp.headers.get('etag') || '').replace(/"/g, '')
    if (!etag) {
      throw new Error('缺少 ETag（请配置 MinIO CORS 暴露 ETag）')
    }
    resume.parts[partNumber] = etag
    writeResume(rkey, resume)
    item.uploaded += blob.size
    return etag
  }

  /** 上传单个文件（小文件 PUT / 大文件分片）。 */
  async function uploadOne(item: UploadItem, file: File): Promise<void> {
    item.status = 'uploading'
    const rkey = resumeKey(item.path, file.size, file.lastModified)
    try {
      let resume = readResume(rkey)
      if (!resume) {
        const init = await initDirectUpload(datasetId(), item.path, file.size)
        if (init.mode === 'put') {
          const resp = await fetch(init.uploadUrl as string, { method: 'PUT', body: file })
          if (!resp.ok) throw new Error(`上传失败: HTTP ${resp.status}`)
          item.uploaded = file.size
          item.status = 'done'
          return
        }
        resume = { key: init.key, uploadId: init.uploadId as string, parts: {}, partSize: init.partSize }
        writeResume(rkey, resume)
        await uploadMultipart(item, file, rkey, resume, init.partSize, init.partCount ?? 0)
        return
      }
      // 续传：用既有 key/uploadId/partSize
      const partCount = Math.ceil(file.size / resume.partSize)
      await uploadMultipart(item, file, rkey, resume, resume.partSize, partCount)
    } catch (e) {
      item.status = 'failed'
      item.error = (e as Error).message
      failed.value = true
    }
  }

  async function uploadMultipart(
    item: UploadItem,
    file: File,
    rkey: string,
    resume: ResumeState,
    partSize: number,
    partCount: number
  ): Promise<void> {
    const numbers: number[] = []
    for (let i = 1; i <= partCount; i += 1) numbers.push(i)
    let cursor = 0
    async function worker(): Promise<void> {
      while (cursor < numbers.length) {
        const idx = cursor
        cursor += 1
        await uploadPart(item, file, rkey, resume, resume.uploadId, partSize, numbers[idx])
      }
    }
    await Promise.all(Array.from({ length: Math.min(PART_CONCURRENCY, numbers.length) }, worker))
    const parts = Object.entries(resume.parts).map(([n, etag]) => ({ partNumber: Number(n), etag }))
    await completeDirectUpload(datasetId(), resume.key, resume.uploadId, parts)
    clearResume(rkey)
    item.status = 'done'
  }

  /** 上传所选文件/目录（webkitRelativePath 保留目录结构）。 */
  async function upload(files: File[]): Promise<void> {
    uploading.value = true
    failed.value = false
    items.splice(0, items.length)
    for (const file of files) {
      items.push({
        path: relPath(file),
        size: file.size,
        uploaded: 0,
        status: 'pending'
      })
    }
    for (let i = 0; i < files.length; i += 1) {
      await uploadOne(items[i], files[i])
    }
    uploading.value = false
    if (!failed.value) {
      await finalizeDirectUpload(datasetId(),
        items.map((it) => ({ path: it.path, size: it.size })))
      onDone?.()
    }
  }

  /** 中止进行中的分片上传（按已保存的续传状态）。 */
  async function cancelAll(): Promise<void> {
    for (const it of items) {
      if (it.status !== 'uploading') continue
      try {
        const rkey = resumeKey(it.path, it.size, 0)
        const state = readResume(rkey)
        if (state) {
          await abortDirectUpload(datasetId(), state.key, state.uploadId)
          clearResume(rkey)
        }
      } catch { /* ignore */ }
      it.status = 'cancelled'
    }
    uploading.value = false
  }

  return { items, uploading, failed, upload, cancelAll, relPath }
}
