<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 最小 SpeechClient：文件式 ASR 与文本 TTS，异步轮询，无历史。 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhDownloadSimple, PhMicrophone, PhSpeakerHigh, PhUploadSimple, PhXCircle } from '@phosphor-icons/vue'
import { ErrorState, PageHeader, StatusTag } from '@/components/common'
import { listModelServices, type ModelService } from '@/api/modelServices'
import {
  cancelSpeechJob,
  downloadSpeechArtifact,
  getSpeechJob,
  submitSpeechAsr,
  submitSpeechTts,
  type SpeechJob
} from '@/api/speech'
import { tt } from '@/utils/i18nText'
import { serviceDisplayName } from '@/utils/modelServiceMeta'

const route = useRoute()
const router = useRouter()
const serviceId = computed(() => String(route.params.serviceId))
const service = ref<ModelService | null>(null)
const loading = ref(true)
const failed = ref(false)
const busy = ref(false)
const error = ref('')
const job = ref<SpeechJob | null>(null)
const audioUrl = ref('')
let pollTimer: ReturnType<typeof setInterval> | null = null

const asrFile = ref<File | null>(null)
const asrLanguage = ref('zh-CN')
const ttsText = ref('')
const voiceId = ref('zf_001')
const speed = ref(1)

const mode = computed<'asr' | 'tts'>(() => {
  if (service.value?.metadata.speechMode) return service.value.metadata.speechMode
  return serviceId.value.includes('tts') ? 'tts' : 'asr'
})
const voiceOptions = computed(() =>
  service.value?.controls.find((control) => control.key === 'voiceId')?.options ?? []
)
const ttsChars = computed(() => ttsText.value.trim().length)
const terminal = computed(() => ['succeeded', 'failed', 'cancelled', 'expired'].includes(job.value?.status ?? ''))
const statusLabel = computed(() => {
  const value = job.value?.status
  if (value === 'queued') return tt('speech.status.queued', '排队中')
  if (value === 'running') return tt('speech.status.running', '处理中')
  if (value === 'succeeded') return tt('speech.status.succeeded', '已完成')
  if (value === 'failed') return tt('speech.status.failed', '失败')
  if (value === 'cancelled') return tt('speech.status.cancelled', '已取消')
  return value || '—'
})

onMounted(async () => {
  try {
    const list = await listModelServices()
    service.value = list.find((item) => item.serviceId === serviceId.value) ?? null
    if (!service.value) {
      failed.value = true
      return
    }
    const defaultVoice = service.value.controls.find((control) => control.key === 'voiceId')?.default
    if (typeof defaultVoice === 'string') voiceId.value = defaultVoice
    if (mode.value === 'asr') {
      asrLanguage.value = service.value.metadata.speechLanguage || 'zh-CN'
    }
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
})

onBeforeUnmount(() => {
  stopPolling()
  revokeAudio()
})

/** 提交 ASR 文件。 */
async function submitAsr(): Promise<void> {
  const file = asrFile.value
  error.value = ''
  if (!file) {
    error.value = tt('speech.fileRequired', '请选择音频文件')
    return
  }
  const ext = file.name.split('.').pop()?.toLowerCase() ?? ''
  if (!['wav', 'mp3', 'm4a', 'flac', 'ogg'].includes(ext)) {
    error.value = tt('speech.fileFormat', '仅支持 wav/mp3/m4a/flac/ogg')
    return
  }
  if (file.size > 50 * 1024 * 1024) {
    error.value = tt('speech.fileTooLarge', '音频文件不能超过 50MB')
    return
  }
  busy.value = true
  resetResult()
  try {
    job.value = await submitSpeechAsr(file, asrLanguage.value, newKey())
    startPolling()
  } catch (ex) {
    error.value = (ex as Error).message
  } finally {
    busy.value = false
  }
}

/** 提交 TTS。 */
async function submitTts(): Promise<void> {
  error.value = ''
  const text = ttsText.value.trim()
  if (!text) {
    error.value = tt('speech.textRequired', '请输入要合成的文本')
    return
  }
  if (text.length > 200) {
    error.value = tt('speech.textTooLong', '文本不能超过 200 字')
    return
  }
  busy.value = true
  resetResult()
  try {
    job.value = await submitSpeechTts(text, voiceId.value, speed.value, newKey())
    startPolling()
  } catch (ex) {
    error.value = (ex as Error).message
  } finally {
    busy.value = false
  }
}

/** 取消当前任务。 */
async function cancel(): Promise<void> {
  if (!job.value || terminal.value) return
  try {
    job.value = await cancelSpeechJob(job.value.jobId)
    stopPolling()
  } catch (ex) {
    error.value = (ex as Error).message
  }
}

/** 开始轮询。 */
function startPolling(): void {
  stopPolling()
  pollTimer = setInterval(() => void poll(), 1000)
}

/** 轮询一次。 */
async function poll(): Promise<void> {
  if (!job.value) return
  try {
    const next = await getSpeechJob(job.value.jobId)
    job.value = next
    if (['succeeded', 'failed', 'cancelled', 'expired'].includes(next.status)) {
      stopPolling()
      if (next.status === 'succeeded' && next.mode === 'tts' && next.artifact) {
        await loadAudio(next.artifact.artifactId)
      }
    }
  } catch (ex) {
    stopPolling()
    error.value = (ex as Error).message
  }
}

/** 停止轮询。 */
function stopPolling(): void {
  if (pollTimer) clearInterval(pollTimer)
  pollTimer = null
}

/** 拉取音频 Blob，避免公开 URL。 */
async function loadAudio(artifactId: string): Promise<void> {
  try {
    revokeAudio()
    const blob = await downloadSpeechArtifact(artifactId)
    audioUrl.value = URL.createObjectURL(blob)
  } catch (ex) {
    error.value = (ex as Error).message
  }
}

/** 下载 TTS 音频。 */
function downloadAudio(): void {
  if (!audioUrl.value) return
  const link = document.createElement('a')
  link.href = audioUrl.value
  link.download = `speech-${job.value?.jobId ?? 'audio'}.wav`
  link.click()
}

/** 下载 ASR 文本。 */
function downloadTranscript(): void {
  const text = job.value?.result?.transcript
  if (!text) return
  const blob = new Blob([text], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `speech-${job.value?.jobId ?? 'transcript'}.txt`
  link.click()
  URL.revokeObjectURL(url)
}

/** 文件选择。 */
function onFileChange(event: Event): void {
  const input = event.target as HTMLInputElement
  asrFile.value = input.files?.[0] ?? null
}

/** 文件大小展示。 */
function formatSize(bytes?: string | number): string {
  const value = Number(bytes ?? 0)
  if (!value) return '—'
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(0)} KB`
  return `${(value / 1024 / 1024).toFixed(1)} MB`
}

/** 清空结果。 */
function resetResult(): void {
  stopPolling()
  revokeAudio()
  job.value = null
  error.value = ''
}

/** 释放对象 URL。 */
function revokeAudio(): void {
  if (audioUrl.value) URL.revokeObjectURL(audioUrl.value)
  audioUrl.value = ''
}

/** 生成幂等键。 */
function newKey(): string {
  return `web-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}
</script>

<template>
  <div>
    <PageHeader :title="service ? serviceDisplayName(service) : tt('speech.title', '语音应用')"
      :subtitle="service ? `${mode === 'tts' ? tt('playground.capability.tts', '语音合成') : tt('playground.capability.asr', '语音转写')} ${mode === 'tts' ? 'TTS' : 'ASR'} · ${service.serviceId}` : ''">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/playground')">
          <PhArrowLeft :size="15" />{{ tt('playground.backToCatalog', '返回模型体验') }}
        </button>
        <button v-if="job && !terminal" class="btn" type="button" @click="cancel">
          <PhXCircle :size="15" />{{ tt('common.cancel', '取消') }}
        </button>
      </template>
    </PageHeader>

    <ErrorState v-if="failed" :message="tt('playground.serviceNotFound', '服务不存在或当前不可用')" @retry="() => router.push('/playground')" />
    <p v-else-if="loading" class="muted">{{ tt('common.loading', '加载中...') }}</p>

    <div v-else-if="service" class="speech-grid">
      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">
            <component :is="mode === 'tts' ? PhSpeakerHigh : PhMicrophone" :size="18" />
            {{ mode === 'tts' ? tt('speech.ttsTitle', '文本合成') : tt('speech.asrTitle', '文件转写') }}
          </h3>
          <StatusTag v-if="job" :status="job.status" type="inference" />
        </div>

        <template v-if="mode === 'asr'">
          <label class="dropzone">
            <PhUploadSimple :size="28" />
            <strong>{{ asrFile ? asrFile.name : tt('speech.chooseFile', '选择音频文件') }}</strong>
            <span>{{ tt('speech.asrHint', 'wav/mp3/m4a/flac/ogg · ≤5 分钟 · ≤50MB') }}</span>
            <span v-if="asrFile" class="mono">{{ formatSize(asrFile.size) }}</span>
            <input type="file" accept=".wav,.mp3,.m4a,.flac,.ogg,audio/*" hidden @change="onFileChange" />
          </label>
          <div class="row">
            <label>{{ tt('speech.language', '语言') }}</label>
            <select v-model="asrLanguage" class="input">
              <option :value="asrLanguage">{{ service ? serviceDisplayName(service) : asrLanguage }}</option>
            </select>
            <button class="btn btn--primary" type="button" :disabled="busy" @click="submitAsr">
              <PhMicrophone :size="15" />{{ tt('speech.submitAsr', '开始转写') }}
            </button>
          </div>
        </template>

        <template v-else>
          <textarea v-model="ttsText" class="textarea" rows="6" maxlength="200"
            :placeholder="tt('speech.ttsPlaceholder', '输入要播报的中文文本，最多 200 字')" />
          <div class="row">
            <span class="muted">{{ ttsChars }}/200</span>
            <label>{{ tt('speech.voice', '音色') }}</label>
            <select v-model="voiceId" class="input">
              <option v-for="option in voiceOptions" :key="String(option.value)" :value="option.value">
                {{ option.label }}
              </option>
            </select>
            <label>{{ tt('speech.speed', '语速') }}</label>
            <input v-model.number="speed" type="range" min="0.7" max="1.3" step="0.1" />
            <span class="mono">{{ speed.toFixed(1) }}x</span>
            <button class="btn btn--primary" type="button" :disabled="busy" @click="submitTts">
              <PhSpeakerHigh :size="15" />{{ tt('speech.submitTts', '开始合成') }}
            </button>
          </div>
        </template>

        <p v-if="error" class="error">{{ error }}</p>

        <div v-if="job" class="job">
          <div class="job__bar"><span :style="{ width: `${job.progress}%` }" /></div>
          <div class="job__meta">
            <span>{{ statusLabel }}</span>
            <span class="mono">{{ job.jobId }}</span>
            <span v-if="job.error" class="error">{{ job.error.code }} · {{ job.error.message }}</span>
          </div>
          <p v-if="job.status === 'failed' || job.status === 'cancelled'" class="muted">
            {{ tt('speech.finishedHint', '任务已结束，可重新提交。') }}
          </p>

          <template v-if="job.mode === 'asr' && job.result?.transcript">
            <div class="panel__head">
              <h4>{{ tt('speech.transcript', '转写结果') }}</h4>
              <button class="link" type="button" @click="downloadTranscript">
                <PhDownloadSimple :size="14" />{{ tt('speech.downloadTxt', '下载 TXT') }}
              </button>
            </div>
            <p v-if="job.result.detectedLanguage" class="hint">
              {{ tt('speech.detectedLanguage', '检测语言') }}：{{ job.result.detectedLanguage }}
            </p>
            <pre class="transcript">{{ job.result.transcript }}</pre>
          </template>

          <template v-if="job.mode === 'tts' && audioUrl">
            <div class="audio-box">
              <audio :src="audioUrl" controls />
              <button class="btn" type="button" @click="downloadAudio">
                <PhDownloadSimple :size="15" />{{ tt('speech.downloadWav', '下载 WAV') }}
              </button>
            </div>
            <p class="hint">{{ tt('speech.synthetic', 'AI 合成音频 · 24 小时内有效 · 默认不保存原文') }}</p>
          </template>
        </div>
      </section>

      <aside class="panel aside">
        <h3 class="panel__title">{{ tt('speech.about', '说明') }}</h3>
        <p>{{ tt('speech.privacy', '默认不保存原始音频；ASR 转写与 TTS 音频 24 小时后过期。') }}</p>
        <p>{{ tt('speech.limitAsr', 'ASR：单文件 ≤5 分钟、≤50MB。') }}</p>
        <p>{{ tt('speech.limitTts', 'TTS：≤200 字，支持中文预置音色。') }}</p>
        <p class="muted">{{ tt('speech.noStreaming', '当前为文件式异步任务，不支持实时流式。') }}</p>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.speech-grid { display: grid; grid-template-columns: minmax(0, 1.6fr) minmax(260px, 0.8fr); gap: var(--space-4); align-items: start; }
.panel { padding: var(--space-4); background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); }
.panel__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-3); }
.panel__title { display: flex; align-items: center; gap: var(--space-2); margin: 0; font-size: var(--fs-body); }
.dropzone { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: var(--space-1); min-height: 150px; padding: var(--space-4); border: 1px dashed var(--border-strong, var(--border)); border-radius: var(--radius-md); color: var(--text-secondary); cursor: pointer; text-align: center; }
.dropzone strong { color: var(--text-primary); }
.dropzone span { font-size: var(--fs-small); color: var(--text-tertiary); }
.row { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); margin-top: var(--space-3); }
.row label { color: var(--text-secondary); font-size: var(--fs-small); }
.input, .textarea { padding: 7px 9px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-input, var(--bg-surface)); color: var(--text-primary); }
.textarea { width: 100%; resize: vertical; font: inherit; line-height: 1.5; }
.btn { display: inline-flex; align-items: center; gap: 6px; }
.btn--primary { margin-left: auto; }
.job { margin-top: var(--space-4); padding-top: var(--space-3); border-top: 1px solid var(--border); }
.job__bar { height: 6px; overflow: hidden; border-radius: 999px; background: var(--bg-subtle); }
.job__bar span { display: block; height: 100%; background: var(--color-primary); transition: width .3s; }
.job__meta { display: flex; flex-wrap: wrap; gap: var(--space-2); margin-top: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.transcript { max-height: 320px; overflow: auto; padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-subtle); white-space: pre-wrap; line-height: 1.7; }
.audio-box { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); margin-top: var(--space-3); }
.audio-box audio { max-width: 100%; }
.error { color: var(--color-danger); font-size: var(--fs-small); }
.hint, .aside p { color: var(--text-secondary); font-size: var(--fs-small); line-height: 1.6; }
.aside { position: sticky; top: var(--space-4); }
.aside .panel__title { margin-bottom: var(--space-3); }
.link { display: inline-flex; align-items: center; gap: 4px; border: 0; background: transparent; color: var(--color-primary); cursor: pointer; }
@media (max-width: 900px) { .speech-grid { grid-template-columns: 1fr; } .aside { position: static; } }
</style>
