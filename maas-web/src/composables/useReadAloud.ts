/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 文本朗读队列：按句分段调用 TTS，顺序播放；供按钮和自动朗读复用。 */
import { onBeforeUnmount, ref } from 'vue'
import { downloadSpeechArtifact, getSpeechJob, submitSpeechTts } from '@/api/speech'
import { newIdempotencyKey } from '@/utils/id'
import { tt } from '@/utils/i18nText'

const MAX_CHARS = 8000
const CHUNK_CHARS = 180

export interface ReadAloudOptions {
  voiceId?: string
  speed?: number
  source?: 'center' | 'chat'
}

interface QueueItem {
  text: string
  voiceId: string
  speed: number
  source: 'center' | 'chat'
}

export function useReadAloud(onError?: (message: string) => void) {
  const state = ref<'idle' | 'loading' | 'playing' | 'paused'>('idle')
  const queue: QueueItem[] = []
  let token = 0
  let running = false
  let runSeq = 0
  let audio: HTMLAudioElement | null = null
  let audioUrl = ''
  let finishCurrent: (() => void) | null = null

  /** 追加朗读内容；空闲时立即开始。 */
  function enqueue(text: string, options: ReadAloudOptions = {}): void {
    const normalized = text.trim()
    if (!normalized || normalized.length > MAX_CHARS) {
      if (normalized.length > MAX_CHARS) onError?.(tt('readAloud.tooLong', '文本超过 {max} 字，暂不支持朗读', { max: MAX_CHARS }))
      return
    }
    queue.push({
      text: normalized,
      voiceId: options.voiceId ?? 'zf_001',
      speed: options.speed ?? 1,
      source: options.source ?? 'chat'
    })
    if (!running) void run()
  }

  /** 清空队列并立即朗读。 */
  function playNow(text: string, options: ReadAloudOptions = {}): void {
    stop()
    enqueue(text, options)
  }

  /** 暂停当前音频（保留队列和位置）。 */
  function pause(): void {
    if (audio && !audio.paused) {
      audio.pause()
      state.value = 'paused'
    }
  }

  /** 恢复暂停音频。 */
  function resume(): void {
    if (audio?.paused && state.value === 'paused') {
      void audio.play().then(() => { state.value = 'playing' }).catch(() => undefined)
    }
  }

  /** 停止当前播放并清空队列。 */
  function stop(): void {
    token += 1
    queue.splice(0, queue.length)
    cleanupAudio()
    state.value = 'idle'
  }

  async function run(): Promise<void> {
    if (running) return
    running = true
    const seq = ++runSeq
    const current = ++token
    try {
      while (queue.length && current === token) {
        const item = queue.shift()!
        for (const chunk of splitForTts(item.text)) {
          if (current !== token) return
          state.value = 'loading'
          const job = await submitSpeechTts(
            chunk, item.voiceId, item.speed, newIdempotencyKey('chat-read-'), item.source
          )
          const done = await waitForJob(job.jobId, current)
          if (!done.artifact?.artifactId) throw new Error(tt('readAloud.noArtifact', '语音产物缺失'))
          const blob = await downloadSpeechArtifact(done.artifact.artifactId)
          if (current !== token) return
          await playAndWait(blob, current)
        }
      }
      if (current === token) state.value = 'idle'
    } catch (error) {
      if (current === token) {
        cleanupAudio()
        state.value = 'idle'
        onError?.(error instanceof Error ? error.message : tt('readAloud.failed', '朗读失败'))
      }
    } finally {
      if (seq === runSeq) {
        running = false
        if (queue.length && state.value === 'idle') void run()
      }
    }
  }

  function splitForTts(text: string): string[] {
    const normalized = text.replace(/\s+/g, ' ').trim()
    const clauses = normalized.split(/(?<=[。！？；!?;，,、：:])/)
    const result: string[] = []
    let current = ''
    const flush = (): void => {
      if (current.trim()) result.push(current)
      current = ''
    }
    for (const clause of clauses) {
      if (!clause) continue
      if (clause.length > CHUNK_CHARS) {
        flush()
        let rest = clause
        while (rest.length > CHUNK_CHARS) {
          const cut = bestCut(rest)
          result.push(rest.slice(0, cut))
          rest = rest.slice(cut)
        }
        current = rest
        continue
      }
      if (current.length + clause.length > CHUNK_CHARS) flush()
      current += clause
    }
    flush()
    return result.filter((item) => item.trim().length > 0)
  }

  /** 超长无标点句优先在空白/词边界切，实在没有再限长。 */
  function bestCut(text: string): number {
    const window = text.slice(0, CHUNK_CHARS)
    const space = Math.max(window.lastIndexOf(' '), window.lastIndexOf('\u3000'))
    if (space > CHUNK_CHARS * 0.5) return space + 1
    try {
      const Segmenter = (Intl as unknown as {
        Segmenter?: new (locale: string, options: { granularity: string }) => {
          segment(input: string): Iterable<{ index: number; segment: string }>
        }
      }).Segmenter
      if (Segmenter) {
        const segmenter = new Segmenter('zh-CN', { granularity: 'word' })
        let cut = 0
        for (const part of segmenter.segment(window)) {
          if (part.index + part.segment.length > CHUNK_CHARS) break
          cut = part.index + part.segment.length
        }
        if (cut > CHUNK_CHARS * 0.5) return cut
      }
    } catch {
      // 浏览器不支持时回退
    }
    return CHUNK_CHARS
  }

  async function waitForJob(jobId: string, current: number) {
    const deadline = Date.now() + 60000
    while (Date.now() < deadline) {
      const job = await getSpeechJob(jobId)
      if (current !== token) throw new Error(tt('readAloud.stopped', '已停止'))
      if (job.status === 'succeeded') return job
      if (job.status === 'failed' || job.status === 'cancelled' || job.status === 'expired') {
        throw new Error(job.error?.message || tt('readAloud.ttsFailed', '语音合成失败'))
      }
      await sleep(500)
    }
    throw new Error(tt('readAloud.timeout', '语音合成超时'))
  }

  function playAndWait(blob: Blob, current: number): Promise<void> {
    return new Promise((resolve, reject) => {
      cleanupAudio()
      audioUrl = URL.createObjectURL(blob)
      audio = new Audio(audioUrl)
      state.value = 'playing'
      finishCurrent = resolve
      audio.onended = () => {
        finishCurrent = null
        cleanupAudio()
        resolve()
      }
      audio.onerror = () => {
        finishCurrent = null
        cleanupAudio()
        reject(new Error(tt('readAloud.playFailed', '音频播放失败')))
      }
      if (current !== token) {
        cleanupAudio()
        resolve()
        return
      }
      void audio.play().catch(() => {
        finishCurrent = null
        cleanupAudio()
        reject(new Error(tt('readAloud.autoplayBlocked', '浏览器阻止了自动播放，请重试')))
      })
    })
  }

  function cleanupAudio(): void {
    audio?.pause()
    audio = null
    if (audioUrl) {
      URL.revokeObjectURL(audioUrl)
      audioUrl = ''
    }
    if (finishCurrent) {
      const finish = finishCurrent
      finishCurrent = null
      finish()
    }
  }

  function sleep(ms: number): Promise<void> {
    return new Promise((resolve) => window.setTimeout(resolve, ms))
  }

  onBeforeUnmount(stop)

  return { state, enqueue, playNow, pause, resume, stop }
}
