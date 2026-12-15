<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 音频播放器：多段顺序播放 + 波形拖拽。 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { PhDownloadSimple, PhPause, PhPlay } from '@phosphor-icons/vue'
import { fetchMediaBlob } from '@/api/chat'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  attachmentIds: string[]
  autoPlay?: boolean
  allowDownload?: boolean
}>()

const emit = defineEmits<{
  ended: []
  autoplayBlocked: []
  interacted: []
}>()

interface Source {
  id: string
  url: string
  duration: number
  peaks: number[]
}

const sources = ref<Source[]>([])
const current = ref(0)
const playing = ref(false)
const currentTime = ref(0)
const loading = ref(false)
const error = ref('')
const canvas = ref<HTMLCanvasElement | null>(null)
const autoTried = ref(false)

let audio: HTMLAudioElement | null = null
let audioContext: AudioContext | null = null
let dragging = false
let loadedKey = ''
let loadedIds: string[] = []

const duration = computed(() => sources.value[current.value]?.duration ?? 0)
const label = computed(() => {
  if (sources.value.length > 1) {
    return `${format(currentTime.value)} / ${format(duration.value)} · ${current.value + 1}/${sources.value.length}`
  }
  return `${format(currentTime.value)} / ${format(duration.value)}`
})

onMounted(() => {
  void load()
})

watch(() => props.attachmentIds, () => {
  void load()
}, { deep: true })

watch(() => props.autoPlay, (value) => {
  autoTried.value = false
  if (value && !playing.value) tryAutoPlay()
})

onBeforeUnmount(() => {
  audio?.pause()
  audio = null
  sources.value.forEach((source) => URL.revokeObjectURL(source.url))
  void audioContext?.close()
  audioContext = null
})

async function load(): Promise<void> {
  const ids = props.attachmentIds ?? []
  const key = ids.join(',')
  if (key === loadedKey) return
  const append = !!loadedKey
    && ids.length > loadedIds.length
    && loadedIds.every((id, index) => ids[index] === id)
  if (!append) {
    audio?.pause()
    audio = null
    sources.value.forEach((source) => URL.revokeObjectURL(source.url))
    sources.value = []
    current.value = 0
    playing.value = false
    currentTime.value = 0
    autoTried.value = false
    loadedIds = []
  }
  loadedKey = key
  const pending = append ? ids.slice(loadedIds.length) : ids
  if (!pending.length) return
  loading.value = !append
  error.value = ''
  try {
    const loaded: Source[] = []
    for (const id of pending) {
      const blob = await fetchMediaBlob(id)
      const url = URL.createObjectURL(blob)
      const decoded = await decode(blob)
      loaded.push({ id, url, duration: decoded.duration, peaks: decoded.peaks })
    }
    if (append) {
      sources.value = [...sources.value, ...loaded]
      loadedIds = ids
      if (props.autoPlay && !playing.value && current.value + 1 < sources.value.length) {
        current.value += 1
        bindAudio()
        draw()
        void audio?.play().catch(() => { playing.value = false })
      }
    } else {
      sources.value = loaded
      loadedIds = ids
      await nextTick()
      bindAudio()
      draw()
      if (props.autoPlay) tryAutoPlay()
    }
  } catch (err) {
    error.value = err instanceof Error ? err.message : tt('chatVoice.loadFailed', '音频加载失败')
  } finally {
    loading.value = false
  }
}

function bindAudio(): void {
  audio?.pause()
  const source = sources.value[current.value]
  if (!source) return
  audio = new Audio(source.url)
  audio.preload = 'auto'
  audio.onplay = () => { playing.value = true }
  audio.onpause = () => { playing.value = false }
  audio.onended = () => next()
  audio.ontimeupdate = () => {
    currentTime.value = audio?.currentTime ?? 0
    draw()
  }
  currentTime.value = 0
}

/** 外部队列控制：开始/继续播放。 */
function playAudio(): void {
  if (!audio) bindAudio()
  if (audio?.paused) void audio.play().catch(() => { playing.value = false })
}

/** 外部队列控制：暂停。 */
function pauseAudio(): void {
  audio?.pause()
}

/** 外部队列控制：停止当前音频（不触发 ended）。 */
function stopAudio(): void {
  audio?.pause()
}

defineExpose({ play: playAudio, pause: pauseAudio, stop: stopAudio })

function toggle(): void {
  if (!audio) bindAudio()
  if (!audio) return
  if (audio.paused) {
    emit('interacted')
    void audio.play().catch(() => { playing.value = false })
  } else {
    audio.pause()
  }
}

function next(): void {
  if (current.value + 1 >= sources.value.length) {
    playing.value = false
    currentTime.value = duration.value
    emit('ended')
    return
  }
  current.value += 1
  bindAudio()
  draw()
  void audio?.play().catch(() => { playing.value = false })
}

function tryAutoPlay(): void {
  if (autoTried.value) return
  autoTried.value = true
  window.setTimeout(() => {
    if (audio?.paused) {
      void audio?.play().catch(() => {
        playing.value = false
        emit('autoplayBlocked')
      })
    }
  }, 80)
}

async function decode(blob: Blob): Promise<{ duration: number; peaks: number[] }> {
  if (!audioContext) audioContext = new AudioContext()
  const buffer = await audioContext.decodeAudioData(await blob.arrayBuffer())
  const channel = buffer.getChannelData(0)
  const bars = 90
  const step = Math.max(1, Math.floor(channel.length / bars))
  const peaks: number[] = []
  for (let i = 0; i < bars; i++) {
    let max = 0
    const start = i * step
    const end = Math.min(start + step, channel.length)
    for (let j = start; j < end; j++) {
      max = Math.max(max, Math.abs(channel[j]))
    }
    peaks.push(max)
  }
  return { duration: buffer.duration, peaks }
}

function draw(): void {
  const element = canvas.value
  const source = sources.value[current.value]
  if (!element || !source) return
  const dpr = window.devicePixelRatio || 1
  const width = element.clientWidth || 360
  const height = 42
  element.width = width * dpr
  element.height = height * dpr
  const ctx = element.getContext('2d')
  if (!ctx) return
  ctx.scale(dpr, dpr)
  ctx.clearRect(0, 0, width, height)
  const styles = getComputedStyle(document.documentElement)
  const done = styles.getPropertyValue('--color-primary').trim() || '#2563eb'
  const rest = styles.getPropertyValue('--border-strong').trim() || '#d1d5db'
  const barWidth = Math.max(2, width / source.peaks.length - 1)
  const ratio = source.duration > 0 ? Math.min(1, currentTime.value / source.duration) : 0
  source.peaks.forEach((peak, index) => {
    const x = (index / source.peaks.length) * width
    const h = Math.max(3, peak * height * 0.9)
    ctx.fillStyle = index / source.peaks.length <= ratio ? done : rest
    ctx.fillRect(x, (height - h) / 2, barWidth, h)
  })
}

function seek(event: PointerEvent): void {
  const element = canvas.value
  if (!element || !audio) return
  const rect = element.getBoundingClientRect()
  const ratio = Math.min(1, Math.max(0, (event.clientX - rect.left) / rect.width))
  audio.currentTime = ratio * duration.value
  currentTime.value = audio.currentTime
  draw()
}

function onPointerDown(event: PointerEvent): void {
  dragging = true
  ;(event.target as HTMLElement).setPointerCapture(event.pointerId)
  seek(event)
}

function onPointerMove(event: PointerEvent): void {
  if (dragging) seek(event)
}

function onPointerUp(event: PointerEvent): void {
  dragging = false
  ;(event.target as HTMLElement).releasePointerCapture(event.pointerId)
}

/** 下载全部音频；多段合并为单个 WAV。 */
async function download(): Promise<void> {
  if (!sources.value.length) return
  try {
    if (sources.value.length === 1) {
      downloadUrl(sources.value[0].url, `voice-${sources.value[0].id}.wav`)
      return
    }
    if (!audioContext) audioContext = new AudioContext()
    const buffers: AudioBuffer[] = []
    for (const source of sources.value) {
      const response = await fetch(source.url)
      buffers.push(await audioContext.decodeAudioData(await response.arrayBuffer()))
    }
    const sampleRate = buffers[0].sampleRate
    const gap = Math.round(sampleRate * 0.12)
    const length = buffers.reduce((sum, buffer) => sum + buffer.length + gap, 0)
    const merged = new Float32Array(length)
    let offset = 0
    for (const buffer of buffers) {
      merged.set(buffer.getChannelData(0), offset)
      offset += buffer.length + gap
    }
    const blob = encodeWav(merged, sampleRate)
    const url = URL.createObjectURL(blob)
    downloadUrl(url, `voice-${sources.value[0].id}-merged.wav`)
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch {
    error.value = tt('chatVoice.downloadFailed', '音频下载失败')
  }
}

function downloadUrl(url: string, filename: string): void {
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
}

/** Float32 PCM → 16-bit WAV。 */
function encodeWav(samples: Float32Array, sampleRate: number): Blob {
  const buffer = new ArrayBuffer(44 + samples.length * 2)
  const view = new DataView(buffer)
  const write = (offset: number, text: string): void => {
    for (let i = 0; i < text.length; i += 1) view.setUint8(offset + i, text.charCodeAt(i))
  }
  write(0, 'RIFF')
  view.setUint32(4, 36 + samples.length * 2, true)
  write(8, 'WAVE')
  write(12, 'fmt ')
  view.setUint32(16, 16, true)
  view.setUint16(20, 1, true)
  view.setUint16(22, 1, true)
  view.setUint32(24, sampleRate, true)
  view.setUint32(28, sampleRate * 2, true)
  view.setUint16(32, 2, true)
  view.setUint16(34, 16, true)
  write(36, 'data')
  view.setUint32(40, samples.length * 2, true)
  let offset = 44
  for (let i = 0; i < samples.length; i += 1) {
    const value = Math.max(-1, Math.min(1, samples[i]))
    view.setInt16(offset, value < 0 ? value * 0x8000 : value * 0x7fff, true)
    offset += 2
  }
  return new Blob([buffer], { type: 'audio/wav' })
}

function format(value: number): string {
  if (!Number.isFinite(value)) return '00:00'
  const seconds = Math.max(0, Math.floor(value))
  return `${String(Math.floor(seconds / 60)).padStart(2, '0')}:${String(seconds % 60).padStart(2, '0')}`
}
</script>

<template>
  <div class="voice-player">
    <button class="play" type="button" :disabled="loading || !sources.length" @click="toggle">
      <PhPause v-if="playing" :size="16" weight="fill" />
      <PhPlay v-else :size="16" weight="fill" />
    </button>
    <canvas
      ref="canvas"
      class="wave"
      @pointerdown="onPointerDown"
      @pointermove="onPointerMove"
      @pointerup="onPointerUp"
      @pointercancel="onPointerUp"
    />
    <span class="time">{{ loading ? tt('chatVoice.loading', '加载中…') : label }}</span>
    <button v-if="allowDownload" class="download" type="button" :title="tt('chatVoice.download', '下载语音')" :aria-label="tt('chatVoice.download', '下载语音')" @click.stop="download">
      <PhDownloadSimple :size="15" />
    </button>
    <span v-if="error" class="error">{{ error }}</span>
  </div>
</template>

<style scoped>
.voice-player { display: flex; align-items: center; gap: var(--space-2); width: 100%; min-width: 0; max-width: 100%; overflow: hidden; }
.play {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  flex: 0 0 32px;
  border: none;
  border-radius: 50%;
  background: var(--color-primary);
  color: var(--color-text-inverse);
  cursor: pointer;
}
.play:disabled { opacity: 0.5; cursor: not-allowed; }
.wave { flex: 1 1 0; width: 100%; min-width: 0; max-width: 100%; display: block; height: 42px; cursor: pointer; touch-action: none; }
.time { font-size: 11px; color: var(--text-tertiary); font-variant-numeric: tabular-nums; white-space: nowrap; }
.download { display: inline-flex; align-items: center; justify-content: center; width: 26px; height: 26px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: transparent; color: var(--text-tertiary); cursor: pointer; }
.download:hover { color: var(--color-primary); border-color: var(--color-primary); }
.error { font-size: 11px; color: var(--color-danger); white-space: nowrap; }
</style>
