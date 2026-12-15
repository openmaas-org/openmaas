/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'

/**
 * 文件内容服务基址。
 *
 * - 默认走同源网关 `/api/v1/files`，兼容远程访问与生产反代；
 * - `VITE_FILE_SERVICE_URL` 可配置为 file-service 公网地址（如 `http://host:18094`）直连。
 */
const FILE_SERVICE = (import.meta.env.VITE_FILE_SERVICE_URL || '').replace(/\/$/, '')
const FILE_API = FILE_SERVICE ? `${FILE_SERVICE}/api/v1/files` : '/files'

/**
 * 通用文件预览 —— 分片读取（base64 传输）。
 *
 * 三域（基座模型/数据集/制品）接口同形：`GET {base}/files/content?name&offset&length`。
 */

/** 预览文件项。 */
export interface PreviewFile {
  name: string
  size?: number
}

/** 单次分片（解码后）。 */
export interface FileChunk {
  name: string
  path: string
  size: number
  offset: number
  length: number
  eof: boolean
  binary: boolean
  bytes: Uint8Array
}

/** 分片加载器签名。 */
export type FileChunkLoader = (file: PreviewFile, offset: number, length: number) => Promise<FileChunk>

/** 预签名直链响应。 */
export interface FileUrl {
  name: string
  url: string
  expiresInSeconds: number
}

/** 预签名直链加载器签名（图像/音视频/PDF 直读）。 */
export type FileUrlLoader = (file: PreviewFile) => Promise<FileUrl>

/** 默认分片大小（512KiB）：减少分片请求数（后端上限 1MiB）。 */
export const PREVIEW_CHUNK_SIZE = 512 * 1024

interface RawChunk {
  name: string
  path: string
  size: number
  offset: number
  length: number
  eof: boolean
  binary: boolean
  base64: string
}

/** base64 → Uint8Array。 */
function decodeBase64(base64: string): Uint8Array {
  const binary = atob(base64 || '')
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i)
  }
  return bytes
}

/** 由内容接口基址构造加载器。 */
export function objectFileLoader(contentBase: string): FileChunkLoader {
  return async (file, offset, length) => {
    const raw = await api.get<RawChunk>(`${contentBase}/files/content`, {
      params: { name: file.name, offset, length },
      timeout: 60000
    })
    return {
      name: raw.name,
      path: raw.path,
      size: raw.size,
      offset: raw.offset,
      length: raw.length,
      eof: raw.eof,
      binary: raw.binary,
      bytes: decodeBase64(raw.base64)
    }
  }
}

/** 由内容接口基址构造预签名直链加载器。 */
export function objectFileUrlLoader(contentBase: string): FileUrlLoader {
  return async (file) => api.get<FileUrl>(`${contentBase}/files/url`, { params: { name: file.name }, timeout: 30000 })
}

/** 解析 Content-Range 头中的总大小（`bytes start-end/total`）。 */
function parseContentRangeTotal(value: string | null): number | null {
  if (!value) return null
  const m = /\/(\d+)\s*$/.exec(value)
  return m ? Number(m[1]) : null
}

/** 粗略判断是否为二进制（前 8KiB 含 NUL）。 */
function looksBinary(bytes: Uint8Array): boolean {
  const n = Math.min(bytes.length, 8192)
  for (let i = 0; i < n; i++) {
    if (bytes[i] === 0) return true
  }
  return false
}

/**
 * 预签名直链分片加载器：浏览器携带 `Range` 头直接向 MinIO 取分片，
 * 绕过网关与后端 base64 传输（预签名 URL 按文件名缓存，减少换签请求）。
 */
export function presignedObjectFileLoader(urlBase: string): FileChunkLoader {
  const cache = new Map<string, { url: string; expiresAt: number }>()
  async function urlOf(name: string): Promise<string> {
    const now = Date.now()
    const hit = cache.get(name)
    if (hit && hit.expiresAt > now + 30_000) return hit.url
    const res = await api.get<FileUrl>(`${urlBase}/files/url`, { params: { name }, timeout: 30000 })
    cache.set(name, { url: res.url, expiresAt: now + (res.expiresInSeconds ?? 3600) * 1000 })
    return res.url
  }
  return async (file, offset, length) => {
    const url = await urlOf(file.name)
    const end = offset + length - 1
    const res = await fetch(url, { headers: { Range: `bytes=${offset}-${end}` } })
    if (!res.ok && res.status !== 206) {
      throw new Error(`read file failed: ${res.status}`)
    }
    const bytes = new Uint8Array(await res.arrayBuffer())
    const total = parseContentRangeTotal(res.headers.get('Content-Range'))
      ?? file.size ?? (offset + bytes.length)
    return {
      name: file.name,
      path: file.name,
      size: total,
      offset,
      length: bytes.length,
      eof: offset + bytes.length >= total,
      binary: looksBinary(bytes),
      bytes
    }
  }
}

/** 压缩包条目（只读）。 */
export interface ArchiveEntry {
  path: string
  size: number
  dir: boolean
}

/** 压缩包加载器（列目录 + 读取单条目）。 */
export interface ArchiveLoader {
  list: (file: PreviewFile) => Promise<ArchiveEntry[]>
  read: (file: PreviewFile, entry: string) => Promise<FileChunk>
}

/** 由内容接口基址构造压缩包加载器。 */
export function objectArchiveLoader(contentBase: string): ArchiveLoader {
  return {
    list: async (file) =>
      (await api.get<ArchiveEntry[]>(`${contentBase}/files/archive`, { params: { name: file.name }, timeout: 60000 })) ?? [],
    read: async (file, entry) => {
      const raw = await api.get<RawChunk>(`${contentBase}/files/archive/content`, {
        params: { name: file.name, entry },
        timeout: 60000
      })
      return {
        name: raw.name, path: raw.path, size: raw.size, offset: raw.offset,
        length: raw.length, eof: raw.eof, binary: raw.binary, bytes: decodeBase64(raw.base64)
      }
    }
  }
}

/** Parquet 列预览。 */
export interface ParquetColumn {
  name: string
  type: string
}

/** Parquet 预览结果。 */
export interface ParquetPreview {
  columns: ParquetColumn[]
  rowCount: number
  rows: string[][]
}

/** Parquet 预览加载器。 */
export type ParquetLoader = (file: PreviewFile, rows?: number) => Promise<ParquetPreview>

/** 由内容接口基址构造 Parquet 加载器。 */
export function objectParquetLoader(contentBase: string): ParquetLoader {
  return async (file, rows = 100) =>
    api.get<ParquetPreview>(`${contentBase}/files/parquet`, { params: { name: file.name, rows }, timeout: 60000 })
}

/** 基座模型 Parquet 加载器。 */
export function baseModelParquetLoader(id: string): ParquetLoader {
  return FILE_API ? fileServiceParquetLoader('base-model', id) : objectParquetLoader(`/base-models/${id}`)
}

/** 数据集 Parquet 加载器。 */
export function datasetParquetLoader(id: string): ParquetLoader {
  return FILE_API ? fileServiceParquetLoader('dataset', id) : objectParquetLoader(`/datasets/${id}`)
}

/** 制品 Parquet 加载器。 */
export function artifactParquetLoader(id: string): ParquetLoader {
  return FILE_API ? fileServiceParquetLoader('artifact', id) : objectParquetLoader(`/artifacts/${id}`)
}

/** file-service 压缩包加载器（前端直连）。 */
export function fileServiceArchiveLoader(domain: string, id: string): ArchiveLoader {
  return {
    list: async (file) => (await api.get<ArchiveEntry>(`${FILE_API}/archive`, { params: { domain, id, name: file.name }, timeout: 60000 })) as unknown as ArchiveEntry[] ?? [],
    read: async (file, entry) => {
      const raw = await api.get<RawChunk>(`${FILE_API}/archive/content`, { params: { domain, id, name: file.name, entry }, timeout: 60000 })
      return { name: raw.name, path: raw.path, size: raw.size, offset: raw.offset, length: raw.length, eof: raw.eof, binary: raw.binary, bytes: decodeBase64(raw.base64) }
    }
  }
}

/** file-service Parquet 加载器（前端直连）。 */
export function fileServiceParquetLoader(domain: string, id: string): ParquetLoader {
  return async (file, rows = 100) =>
    api.get<ParquetPreview>(`${FILE_API}/parquet`, { params: { domain, id, name: file.name, rows }, timeout: 60000 })
}

/** 基座模型压缩包加载器。 */
export function baseModelArchiveLoader(id: string): ArchiveLoader {
  return FILE_API ? fileServiceArchiveLoader('base-model', id) : objectArchiveLoader(`/base-models/${id}`)
}

/** 数据集压缩包加载器。 */
export function datasetArchiveLoader(id: string): ArchiveLoader {
  return FILE_API ? fileServiceArchiveLoader('dataset', id) : objectArchiveLoader(`/datasets/${id}`)
}

/** 制品压缩包加载器。 */
export function artifactArchiveLoader(id: string): ArchiveLoader {
  return FILE_API ? fileServiceArchiveLoader('artifact', id) : objectArchiveLoader(`/artifacts/${id}`)
}

/** 基座模型文件加载器（预签名直链 + Range，绕过网关）。 */
export function baseModelFileLoader(id: string): FileChunkLoader {
  return presignedObjectFileLoader(`/base-models/${id}`)
}

/** 数据集（版本行）文件加载器（预签名直链 + Range，绕过网关）。 */
export function datasetFileLoader(id: string): FileChunkLoader {
  return presignedObjectFileLoader(`/datasets/${id}`)
}

/** 制品文件加载器（预签名直链 + Range，绕过网关）。 */
export function artifactFileLoader(id: string): FileChunkLoader {
  return presignedObjectFileLoader(`/artifacts/${id}`)
}

/** 基座模型预签名直链加载器。 */
export function baseModelFileUrlLoader(id: string): FileUrlLoader {
  return objectFileUrlLoader(`/base-models/${id}`)
}

/** 数据集预签名直链加载器。 */
export function datasetFileUrlLoader(id: string): FileUrlLoader {
  return objectFileUrlLoader(`/datasets/${id}`)
}

/** 制品预签名直链加载器。 */
export function artifactFileUrlLoader(id: string): FileUrlLoader {
  return objectFileUrlLoader(`/artifacts/${id}`)
}
