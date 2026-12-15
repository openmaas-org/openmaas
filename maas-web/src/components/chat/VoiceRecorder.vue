<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 浏览器录音：MediaRecorder + 实时电平；输出 webm/ogg。 */
import { computed, onBeforeUnmount, ref } from 'vue'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{
  holdToSend?: boolean
}>(), {
  holdToSend: false
})

const emit = defineEmits<{
  recorded: [payload: { blob: Blob; filename: string; duration: number }]
  cancelled: []
}>()

const recording = ref(false)
const seconds = ref(0)
const levelBars = ref<number[]>(Array(24).fill(4))
const error = ref('')
const fileInput = ref<HTMLInputElement | null>(null)
const holding = ref(false)
let holdStartY = 0

let recorder: MediaRecorder | null = null
let stream: MediaStream | null = null
let audioContext: AudioContext | null = null
let analyser: AnalyserNode | null = null
let raf = 0
let timer: ReturnType<typeof setInterval> | null = null
let startedAt = 0
let discarded = false
let chunks: BlobPart[] = []

const durationLabel = computed(() => {
  const value = Math.min(seconds.value, 60)
  return `${String(Math.floor(value / 60)).padStart(2, '0')}:${String(value % 60).padStart(2, '0')}`
})

async function start(): Promise<void> {
  if (recording.value) return
  error.value = ''
  if (props.holdToSend && !holding.value) return
  if (!window.isSecureContext || !navigator.mediaDevices?.getUserMedia) {
    error.value = tt('chatRecorder.insecure', '当前页面不是安全上下文。浏览器只允许 HTTPS 或 localhost 使用麦克风；请改用 http://localhost:5173 或 HTTPS 访问。')
    holding.value = false
    return
  }
  try {
    stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    if (props.holdToSend && !holding.value) {
      cleanup()
      return
    }
    const mime = pickMime()
    recorder = mime ? new MediaRecorder(stream, { mimeType: mime }) : new MediaRecorder(stream)
    chunks = []
    recorder.ondataavailable = (event) => {
      if (event.data.size > 0) chunks.push(event.data)
    }
    recorder.onstop = finish
    recorder.start(250)
    recording.value = true
    discarded = false
    seconds.value = 0
    startedAt = Date.now()
    timer = setInterval(() => {
      seconds.value = Math.floor((Date.now() - startedAt) / 1000)
      if (seconds.value >= 60) stop()
    }, 200)
    startMeter()
  } catch (err) {
    error.value = microphoneError(err)
    cleanup()
  }
}

function microphoneError(err: unknown): string {
  const name = err instanceof DOMException ? err.name : ''
  if (name === 'NotAllowedError' || name === 'SecurityError') {
    return tt('chatRecorder.permissionDenied', '麦克风权限被拒绝：请点击地址栏的站点设置，允许麦克风后重试。')
  }
  if (name === 'NotFoundError' || name === 'DevicesNotFoundError') {
    return tt('chatRecorder.noDevice', '未检测到麦克风设备，请连接麦克风后重试。')
  }
  if (name === 'NotReadableError' || name === 'TrackStartError') {
    return tt('chatRecorder.busy', '麦克风被其他应用占用或系统未授权，请关闭占用程序后重试。')
  }
  if (name === 'OverconstrainedError' || name === 'ConstraintNotSatisfiedError') {
    return tt('chatRecorder.unsupported', '当前麦克风不支持所需录音参数，请更换设备后重试。')
  }
  if (name === 'AbortError') {
    return tt('chatRecorder.interrupted', '麦克风启动被中断，请重试。')
  }
  return err instanceof Error && err.message
    ? `无法访问麦克风：${err.message}`
    : '无法访问麦克风，请检查浏览器权限'
}

function onHoldStart(event: PointerEvent): void {
  if (props.holdToSend) {
    holding.value = true
    holdStartY = event.clientY
    ;(event.currentTarget as HTMLElement).setPointerCapture(event.pointerId)
    void start()
  }
}

function onHoldMove(event: PointerEvent): void {
  if (!holding.value || !recording.value) return
  if (event.clientY < holdStartY - 60) {
    holding.value = false
    cancel()
  }
}

function onHoldEnd(event: PointerEvent): void {
  if (!props.holdToSend) return
  holding.value = false
  if ((event.currentTarget as HTMLElement).hasPointerCapture(event.pointerId)) {
    ;(event.currentTarget as HTMLElement).releasePointerCapture(event.pointerId)
  }
  if (recording.value) stop()
}

function onHoldCancel(event: PointerEvent): void {
  if (!props.holdToSend) return
  holding.value = false
  if ((event.currentTarget as HTMLElement).hasPointerCapture(event.pointerId)) {
    ;(event.currentTarget as HTMLElement).releasePointerCapture(event.pointerId)
  }
  if (recording.value) cancel()
}

function pickFile(): void {
  fileInput.value?.click()
}

/** 选择本地音频作为录音兜底。 */
function onFileChange(event: Event): void {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  error.value = ''
  emit('recorded', { blob: file, filename: file.name, duration: 0 })
}

function stop(): void {
  if (!recording.value) return
  recorder?.stop()
}

function cancel(): void {
  discarded = true
  recorder?.stop()
}

function finish(): void {
  const duration = Math.max(1, Math.round((Date.now() - startedAt) / 1000))
  const type = recorder?.mimeType || 'audio/webm'
  const blob = new Blob(chunks, { type })
  const filename = type.includes('ogg') ? 'voice.ogg' : 'voice.webm'
  const shouldEmit = !discarded && blob.size > 0
  recording.value = false
  cleanup()
  if (shouldEmit) {
    emit('recorded', { blob, filename, duration })
  } else {
    emit('cancelled')
  }
}

function startMeter(): void {
  if (!stream) return
  audioContext = new AudioContext()
  analyser = audioContext.createAnalyser()
  analyser.fftSize = 64
  audioContext.createMediaStreamSource(stream).connect(analyser)
  const data = new Uint8Array(analyser.frequencyBinCount)
  const draw = () => {
    if (!analyser) return
    analyser.getByteFrequencyData(data)
    const bars: number[] = []
    for (let i = 0; i < 24; i++) {
      const value = data[Math.floor((i / 24) * data.length)] ?? 0
      bars.push(Math.max(4, Math.round((value / 255) * 28)))
    }
    levelBars.value = bars
    raf = requestAnimationFrame(draw)
  }
  draw()
}

function pickMime(): string {
  const candidates = ['audio/webm;codecs=opus', 'audio/webm', 'audio/ogg;codecs=opus', 'audio/ogg']
  for (const candidate of candidates) {
    if (typeof MediaRecorder !== 'undefined' && MediaRecorder.isTypeSupported(candidate)) {
      return candidate
    }
  }
  return ''
}

function cleanup(): void {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
  cancelAnimationFrame(raf)
  raf = 0
  stream?.getTracks().forEach((track) => track.stop())
  stream = null
  analyser = null
  void audioContext?.close()
  audioContext = null
  recorder = null
  seconds.value = 0
  levelBars.value = Array(24).fill(4)
}

onBeforeUnmount(() => {
  discarded = true
  recorder?.stop()
  cleanup()
})
</script>

<template>
  <div class="voice-recorder">
    <div v-if="!recording" class="voice-idle">
      <template v-if="holdToSend">
        <button
          class="record-btn hold-btn"
          type="button"
          @pointerdown.prevent="onHoldStart"
          @pointermove="onHoldMove"
          @pointerup="onHoldEnd"
          @pointercancel="onHoldCancel"
          @contextmenu.prevent
        >按住说话</button>
        <span class="hint">松开发送 · 上滑取消</span>
      </template>
      <template v-else>
        <button class="record-btn" type="button" @click="start">开始录音</button>
        <span class="hint">最长 60 秒；Chrome 默认 webm</span>
      </template>
      <button class="upload-btn" type="button" @click="pickFile">上传音频</button>
      <input ref="fileInput" type="file" accept="audio/*" hidden @change="onFileChange" />
    </div>
    <div v-else class="voice-live">
      <span class="dot" />
      <span class="time">{{ durationLabel }}</span>
      <span class="bars">
        <i v-for="(bar, index) in levelBars" :key="index" :style="{ height: `${bar}px` }" />
      </span>
      <button v-if="!holdToSend" class="send-mini" type="button" @click="stop">发送</button>
      <button v-if="!holdToSend" class="cancel-mini" type="button" @click="cancel">取消</button>
      <span v-else class="hint">松开发送</span>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
  </div>
</template>

<style scoped>
.voice-recorder { width: 100%; }
.voice-idle { display: flex; align-items: center; gap: var(--space-3); }
.record-btn, .upload-btn, .send-mini, .cancel-mini {
  height: 36px;
  padding: 0 var(--space-3);
  border-radius: var(--radius-md);
  border: 1px solid var(--border);
  background: var(--bg-surface);
  color: var(--text-primary);
  cursor: pointer;
}
.record-btn { border-color: var(--color-primary); color: var(--color-primary); }
.upload-btn { color: var(--text-secondary); }
.hold-btn { touch-action: none; user-select: none; }
.voice-live { display: flex; align-items: center; gap: var(--space-2); width: 100%; }
.dot { width: 8px; height: 8px; border-radius: 50%; background: var(--color-danger); animation: pulse 1s infinite; }
.time { font-variant-numeric: tabular-nums; font-size: var(--fs-small); color: var(--text-secondary); }
.bars { display: flex; align-items: center; gap: 2px; flex: 1; height: 32px; overflow: hidden; }
.bars i { display: block; width: 3px; border-radius: 2px; background: var(--color-primary); opacity: 0.65; transition: height 80ms linear; }
.send-mini { background: var(--color-primary); color: var(--color-text-inverse); border-color: transparent; }
.cancel-mini { color: var(--text-secondary); }
.hint { font-size: var(--fs-small); color: var(--text-tertiary); }
.error { margin: var(--space-2) 0 0; color: var(--color-danger); font-size: var(--fs-small); }
@keyframes pulse { 50% { opacity: 0.35; } }
</style>
