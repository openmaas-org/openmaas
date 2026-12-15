/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 语音任务 API：文件式 ASR/TTS，异步轮询与鉴权下载。 */

import { api } from './client'
import { toPage, type PageParams, type PageResult } from './types'

/** 语音任务状态。 */
export type SpeechJobStatus =
  | 'queued' | 'running' | 'succeeded' | 'failed' | 'cancelled' | 'expired'

/** TTS 产物元数据。 */
export interface SpeechArtifact {
  artifactId: string
  format: string
  contentType: string
  sampleRate: number
  durationMs?: number
  bytes?: number
  synthetic: boolean
  expiresAt?: string
}

/** 语音任务。 */
export interface SpeechJob {
  jobId: string
  mode: 'asr' | 'tts'
  status: SpeechJobStatus
  voiceId?: string
  progress: number
  queuePosition: number
  input?: { bytes?: string; durationMs?: string }
  result?: {
    transcript?: string
    detectedLanguage?: string
    detectedLanguageProbability?: number
    text?: string
    audioSeconds?: number
  }
  artifact?: SpeechArtifact
  error?: { code: string; message: string }
  createdAt: string
  finishedAt?: string
  expiresAt?: string
}

/** 提交 ASR 文件。 */
export async function submitSpeechAsr(
  file: File,
  language: string,
  idempotencyKey: string,
  source: 'center' | 'chat' = 'center'
): Promise<SpeechJob> {
  const form = new FormData()
  form.append('file', file)
  form.append('language', language)
  form.append('idempotencyKey', idempotencyKey)
  form.append('source', source)
  return api.post<SpeechJob>('/speech/asr/jobs', form, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

/** 仅探测音频语言，不创建转写任务。 */
export async function detectSpeechLanguage(
  file: File
): Promise<{ language: string; probability?: number; audioSeconds?: number }> {
  const form = new FormData()
  form.append('file', file)
  return api.post<{ language: string; probability?: number; audioSeconds?: number }>(
    '/speech/asr/detect', form, { headers: { 'Content-Type': 'multipart/form-data' } }
  )
}

/** 提交 TTS 文本。 */
export async function submitSpeechTts(
  text: string,
  voiceId: string,
  speed: number,
  idempotencyKey: string,
  source: 'center' | 'chat' = 'center'
): Promise<SpeechJob> {
  return api.post<SpeechJob>('/speech/tts/jobs', {
    text, voiceId, speed, idempotencyKey, source
  })
}

/** 查询任务。 */
export async function getSpeechJob(jobId: string): Promise<SpeechJob> {
  return api.get<SpeechJob>(`/speech/jobs/${encodeURIComponent(jobId)}`)
}

/** 取消任务。 */
export async function cancelSpeechJob(jobId: string): Promise<SpeechJob> {
  return api.post<SpeechJob>(`/speech/jobs/${encodeURIComponent(jobId)}/cancel`)
}

/** 鉴权下载 TTS 音频（Blob）。 */
export async function downloadSpeechArtifact(artifactId: string): Promise<Blob> {
  return api.get<Blob>(`/speech/artifacts/${encodeURIComponent(artifactId)}`, {
    responseType: 'blob'
  })
}

/** 查询当前用户语音历史。 */
export async function listSpeechJobs(
  params: PageParams & { mode?: 'asr' | 'tts'; status?: SpeechJobStatus }
): Promise<PageResult<SpeechJob>> {
  const raw = await api.get<{
    page: number
    size: number
    total: number
    records: SpeechJob[]
  }>('/speech/jobs', { params })
  return toPage(raw)
}

/** 删除单条语音历史。 */
export async function deleteSpeechJob(jobId: string): Promise<void> {
  await api.delete<null>(`/speech/jobs/${encodeURIComponent(jobId)}`)
}

/** 清空当前用户语音历史。 */
export async function clearSpeechJobs(): Promise<number> {
  return api.delete<number>('/speech/jobs')
}

/** 等待语音任务进入终态。 */
export async function waitSpeechJob(
  jobId: string,
  timeoutMs = 60000,
  intervalMs = 600
): Promise<SpeechJob> {
  const deadline = Date.now() + timeoutMs
  while (Date.now() < deadline) {
    const job = await getSpeechJob(jobId)
    if (job.status === 'succeeded') return job
    if (job.status === 'failed' || job.status === 'cancelled' || job.status === 'expired') {
      throw new Error(job.error?.message || '语音任务失败')
    }
    await new Promise((resolve) => window.setTimeout(resolve, intervalMs))
  }
  throw new Error('语音任务超时')
}
