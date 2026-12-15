<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 语音中心：录音/上传 ASR、文本 TTS、30 天历史与常用操作。 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  PhArrowCounterClockwise,
  PhArrowsClockwise,
  PhCheckCircle,
  PhClockCounterClockwise,
  PhCopy,
  PhDownloadSimple,
  PhGlobe,
  PhInfo,
  PhMicrophone,
  PhPlay,
  PhSpeakerHigh,
  PhSpeedometer,
  PhTranslate,
  PhSpinnerGap,
  PhStop,
  PhTrash,
  PhUserSound,
  PhWarningCircle,
  PhWaveform,
  PhX,
  PhXCircle
} from '@phosphor-icons/vue'
import { ConfirmDialog, EmptyState, PageHeader, StatusChip, StatusHint, StatusTag } from '@/components/common'
import VoiceRecorder from '@/components/chat/VoiceRecorder.vue'
import { listModelServices, type ModelService } from '@/api/modelServices'
import {
  cancelSpeechJob,
  clearSpeechJobs,
  deleteSpeechJob,
  detectSpeechLanguage,
  downloadSpeechArtifact,
  getSpeechJob,
  listSpeechJobs,
  submitSpeechAsr,
  submitSpeechTts,
  waitSpeechJob,
  type SpeechJob
} from '@/api/speech'
import { detectTranslationLanguage, type TranslationDetection } from '@/api/translation'
import { newIdempotencyKey } from '@/utils/id'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

type Tab = 'asr' | 'tts' | 'history'
type JobStatus = 'queued' | 'running' | 'succeeded' | 'failed' | 'cancelled' | 'expired'

type TtsLanguageGroup = 'common' | 'asian' | 'southeast_asian' | 'south_asian' | 'european' | 'middle_east' | 'other'

const LANGUAGE_GROUPS: Array<{ key: TtsLanguageGroup; label: string }> = [
  { key: 'common', label: tt('speechCenter.group.common', '常用') },
  { key: 'asian', label: tt('speechCenter.group.asian', '亚洲') },
  { key: 'southeast_asian', label: tt('speechCenter.group.southeastAsian', '东南亚') },
  { key: 'south_asian', label: tt('speechCenter.group.southAsian', '南亚') },
  { key: 'european', label: tt('speechCenter.group.european', '欧洲') },
  { key: 'middle_east', label: tt('speechCenter.group.middleEast', '中东') },
  { key: 'other', label: tt('speechCenter.group.other', '其他') }
]

const LANGUAGE_LABELS: Record<string, string> = {
  'zh-CN': '简体中文',
  auto: '自动识别',
  en: 'English（英语）',
  ja: '日本語（日语）',
  ko: '한국어（韩语）',
  fr: 'Français（法语）',
  de: 'Deutsch（德语）',
  es: 'Español（西班牙语）',
  ru: 'Русский（俄语）',
  'pt-BR': 'Português（葡萄牙语）',
  ar: 'العربية（阿拉伯语）',
  it: 'Italiano（意大利语）',
  nl: 'Nederlands（荷兰语）',
  pl: 'Polski（波兰语）',
  tr: 'Türkçe（土耳其语）',
  vi: 'Tiếng Việt（越南语）',
  fa: 'فارسی（波斯语）',
  id: 'Bahasa Indonesia（印尼语）',
  ms: 'Bahasa Melayu（马来语）',
  cs: 'Čeština（捷克语）',
  sv: 'Svenska（瑞典语）',
  da: 'Dansk（丹麦语）',
  nb: 'Norsk Bokmål（挪威语）',
  uk: 'Українська（乌克兰语）',
  hi: 'हिन्दी（印地语）',
  he: 'עברית（希伯来语）',
  th: 'ไทย（泰语）',
  el: 'Ελληνικά（希腊语）',
  bg: 'Български（保加利亚语）',
  bn: 'বাংলা（孟加拉语）',
  ca: 'Català（加泰罗尼亚语）',
  fi: 'Suomi（芬兰语）',
  hu: 'Magyar（匈牙利语）',
  ro: 'Română（罗马尼亚语）',
  sk: 'Slovenčina（斯洛伐克语）',
  sl: 'Slovenščina（斯洛文尼亚语）',
  sq: 'Shqip（阿尔巴尼亚语）',
  ur: 'اردو（乌尔都语）',
  ne: 'नेपाली（尼泊尔语）',
  mr: 'मराठी（马拉地语）',
  te: 'తెలుగు（泰卢固语）',
  ku: 'Kurdî（库尔德语）',
  lb: 'Lëtzebuergesch（卢森堡语）',
  sr: 'Српски（塞尔维亚语）',
  cy: 'Cymraeg（威尔士语）',
  et: 'Eesti（爱沙尼亚语）',
  eu: 'Euskara（巴斯克语）',
  kk: 'Қазақша（哈萨克语）',
  lv: 'Latviešu（拉脱维亚语）'
}

const VOICE_LABELS: Record<string, string> = {
  'zf_001': '中文女声 001', 'zm_010': '中文男声 010',
  'en_US-lessac-medium': 'English · Lessac', 'en_US-amy-medium': 'English · Amy',
  'en_GB-alba-medium': 'English · Alba', 'en_US-ryan-medium': 'English · Ryan',
  'fr_FR-siwis-medium': 'Français · Siwis', 'ru_RU-irina-medium': 'Русский · Irina',
  'pt_BR-faber-medium': 'Português · Faber', 'ar_JO-kareem-medium': 'العربية · Kareem',
  'de_DE-thorsten-medium': 'Deutsch · Thorsten', 'es_ES-sharvard-medium': 'Español · Sharvard',
  'ja_JP-hi_fi_captain-medium': '日本語 · Hi-Fi Captain', 'ko_KR-kss-medium': '한국어 · KSS',
  'it_IT-serena-medium': 'Italiano · Serena', 'nl_NL-alex-medium': 'Nederlands · Alex',
  'pl_PL-gosia-medium': 'Polski · Gosia', 'tr_TR-dfki-medium': 'Türkçe · DFKI',
  'vi_VN-vais1000-medium': 'Tiếng Việt · VAIS 1000', 'cs_CZ-jirka-medium': 'Čeština · Jirka',
  'sv_SE-alma-medium': 'Svenska · Alma', 'da_DK-talesyntese-medium': 'Dansk · Talesyntese',
  'no_NO-talesyntese-medium': 'Norsk · Talesyntese',
  'fa_IR-amir-medium': 'فارسی · Amir',
  'uk_UA-tetiana-high': 'Українська · Tetiana',
  'el_GR-rapunzelina-medium': 'Ελληνικά · Rapunzelina',
  'bg_BG-dimitar-medium': 'Български · Dimitar',
  'bn_BD-google-medium': 'বাংলা · Google',
  'ca_ES-upc_ona-medium': 'Català · Ona',
  'fi_FI-harri-medium': 'Suomi · Harri',
  'hu_HU-anna-medium': 'Magyar · Anna',
  'ro_RO-mihai-medium': 'Română · Mihai',
  'sk_SK-lili-medium': 'Slovenčina · Lili',
  'sl_SI-artur-medium': 'Slovenščina · Artur',
  'sq_AL-edon-medium': 'Shqip · Edon',
  'ur_PK-aegis_female-medium': 'اردو · Aegis',
  'ne_NP-chitwan-medium': 'नेपाली · Chitwan',
  'mr_IN-google-medium': 'मराठी · Google',
  'te_IN-padmavathi-medium': 'తెలుగు · Padmavathi',
  'he_IL-saspeech-medium': 'עברית · SaSpeech',
  'hi_IN-priyamvada-medium': 'हिन्दी · Priyamvada',
  'th_TH-tsync2-medium': 'ไทย · TSync2',
  'ku_TR-berfin_renas-medium': 'Kurdî · Berfin',
  'lb_LU-marylux-medium': 'Lëtzebuergesch · Marylux',
  'sr_RS-serbski_institut-medium': 'Српски · Institut',
  'cy_GB-bu_tts-medium': 'Cymraeg · Bu TTS',
  'et_EE-news-medium': 'Eesti · News',
  'eu_ES-maider-medium': 'Euskara · Maider',
  'kk_KZ-issai-high': 'Қазақша · ISSAI',
  'lv_LV-aivars-medium': 'Latviešu · Aivars'
}

const RECENT_KEY = 'maas.speech.recentLanguages.v1'
const ASR_RECENT_KEY = 'maas.speech.asrRecentLanguages.v1'
const ASR_AUTO_KEY = 'maas.speech.asrAutoDetect'
const VOICE_MEMORY_KEY = 'maas.speech.voiceByLanguage.v1'
const AUTO_DETECT_KEY = 'maas.speech.autoDetect'

const toast = useToast()
const router = useRouter()
const tab = ref<Tab>('asr')
const services = ref<ModelService[]>([])
const serviceLoading = ref(true)
const error = ref('')
const notice = ref('')

const asrFile = ref<File | null>(null)
const asrLanguageSelect = ref<HTMLSelectElement | null>(null)
const asrAudioUrl = ref('')
const asrAudioDuration = ref(0)
const asrDetectedLanguage = ref('')
const asrDetectProbability = ref<number | null>(null)
const asrDetectLoading = ref(false)
const asrDetectError = ref('')
const asrDetectSeq = ref(0)
const asrLanguage = ref(localStorage.getItem('maas.speech.asrLanguage') || 'zh-CN')
const asrAutoDetect = ref(localStorage.getItem(ASR_AUTO_KEY) !== 'false')
const asrRecentLanguages = ref<string[]>(readJson<string[]>(ASR_RECENT_KEY, []))
const asrJob = ref<SpeechJob | null>(null)
const asrBusy = ref(false)
const transcript = ref('')

const ttsText = ref('')
const ttsLanguage = ref(localStorage.getItem('maas.speech.language') || 'zh-CN')
const ttsVoice = ref(localStorage.getItem('maas.speech.voice') || 'zf_001')
const ttsSpeed = ref(Number(localStorage.getItem('maas.speech.speed')) || 1)
const ttsJob = ref<SpeechJob | null>(null)
const ttsBusy = ref(false)
const audioUrl = ref('')
const recentLanguages = ref<string[]>(readJson<string[]>(RECENT_KEY, []))
const voiceMemory = ref<Record<string, string>>(readJson<Record<string, string>>(VOICE_MEMORY_KEY, {}))
const ttsAutoDetect = ref(localStorage.getItem(AUTO_DETECT_KEY) !== 'false')
const ttsDetection = ref<TranslationDetection | null>(null)
const ttsDetecting = ref(false)
const ttsDetectionError = ref(false)
const ttsDetectTimer = ref<ReturnType<typeof setTimeout> | null>(null)
const ttsDetectSeq = ref(0)
const confirmVisible = ref(false)
const confirmKind = ref<'delete' | 'clear'>('delete')
const confirmJob = ref<SpeechJob | null>(null)

const historyPage = ref(1)
const historySize = 20
const historyTotal = ref(0)
const historyItems = ref<SpeechJob[]>([])
const historyLoading = ref(false)
const historyMode = ref<'all' | 'asr' | 'tts'>('all')
const historyStatus = ref<'all' | JobStatus>('all')
const historyAudioUrl = ref('')
const historyPlayingId = ref<string | null>(null)

const asrServices = computed(() => services.value
  .filter((item) => item.metadata.speechMode === 'asr'
    || item.serviceId.startsWith('speech:asr-'))
  .sort((a, b) => groupOrder(a.metadata.speechGroup) - groupOrder(b.metadata.speechGroup)
    || (a.metadata.speechOrder ?? 0) - (b.metadata.speechOrder ?? 0)))
const asrRequestLanguage = computed(() => asrAutoDetect.value ? 'auto' : asrLanguage.value)
const asrService = computed(() => asrServices.value.find(
  (item) => serviceLanguage(item) === asrRequestLanguage.value) ?? asrServices.value[0])
/** 把 Whisper 的短语言码映射回平台 canonical 语言码。 */
function canonicalAsrLanguage(code: string): string {
  if (code === 'pt') return 'pt-BR'
  if (code === 'no') return 'nb'
  if (code === 'zh') return 'zh-CN'
  return code
}
const asrDetectedService = computed(() => asrDetectedLanguage.value
  ? asrServices.value.find(
      (item) => serviceLanguage(item) === canonicalAsrLanguage(asrDetectedLanguage.value))
  : undefined)
const asrResultLanguage = computed(() => asrJob.value?.result?.detectedLanguage
  || asrRequestLanguage.value)
const asrSuggestionLanguage = computed(() => canonicalAsrLanguage(asrResultLanguage.value))
const asrResultService = computed(() => asrServices.value.find(
  (item) => serviceLanguage(item) === asrSuggestionLanguage.value))
const asrResultProbability = computed(() =>
  asrJob.value?.result?.detectedLanguageProbability ?? asrDetectProbability.value)
const asrResultOutside = computed(() => Boolean(transcript.value
  && asrResultLanguage.value && !asrResultService.value))
const asrResultTrial = computed(() => asrResultService.value?.status === 'degraded'
  || asrResultOutside.value)
const asrTranslationTarget = computed(() =>
  asrSuggestionLanguage.value === 'zh-CN' ? 'en' : 'zh-CN')
const asrSuggestedTts = computed(() => ttsServices.value.find(
  (item) => serviceLanguage(item) === asrSuggestionLanguage.value))
const asrSuggestedVoice = computed(() => {
  const controls = asrSuggestedTts.value?.controls || []
  const voice = controls.find((item) => item.key === 'voiceId')
  return String(voice?.default || voice?.options?.[0]?.value || '')
})
const asrStatusTone = computed<'success' | 'warning' | 'danger' | 'neutral'>(() => {
  const status = asrService.value?.status
  if (status === 'ready') return 'success'
  if (status === 'degraded') return 'warning'
  return asrService.value ? 'danger' : 'neutral'
})
const asrStatusLabel = computed(() => {
  if (serviceLoading.value) return tt('speechCenter.asr.loading', 'ASR 加载中')
  if (!asrService.value) return tt('speechCenter.asr.unavailable', 'ASR 不可用')
  if (asrService.value.status === 'degraded') return tt('speechCenter.asr.evaluating', 'ASR 评测中')
  return asrService.value.status === 'ready' ? tt('speechCenter.asr.ready', 'ASR 可用') : tt('speechCenter.asr.unavailable', 'ASR 不可用')
})
const asrStatusIcon = computed(() => {
  if (asrStatusTone.value === 'success') return PhCheckCircle
  if (asrStatusTone.value === 'warning') return PhWarningCircle
  return PhXCircle
})
const asrDurationLabel = computed(() => {
  if (!asrAudioDuration.value) return ''
  const total = Math.round(asrAudioDuration.value)
  return `${String(Math.floor(total / 60)).padStart(2, '0')}:${String(total % 60).padStart(2, '0')}`
})
watch(asrServices, (list) => {
  if (list.length && !list.some((item) => serviceLanguage(item) === asrLanguage.value)) {
    asrLanguage.value = serviceLanguage(list[0])
  }
}, { immediate: true })
watch(asrLanguage, (language) => {
  if (!language) return
  localStorage.setItem('maas.speech.asrLanguage', language)
  if (asrServices.value.some((item) => serviceLanguage(item) === language)) {
    const next = [language, ...asrRecentLanguages.value.filter((item) => item !== language)].slice(0, 3)
    asrRecentLanguages.value = next
    localStorage.setItem(ASR_RECENT_KEY, JSON.stringify(next))
  }
})
watch(asrAutoDetect, (enabled) => {
  localStorage.setItem(ASR_AUTO_KEY, enabled ? 'true' : 'false')
})
const ttsServices = computed(() => services.value
  .filter((item) => item.metadata.source === 'speech' && item.metadata.speechMode === 'tts')
  .sort((a, b) => groupOrder(a.metadata.speechGroup) - groupOrder(b.metadata.speechGroup)
    || (a.metadata.speechOrder ?? 0) - (b.metadata.speechOrder ?? 0)))
const ttsLanguageGroups = computed(() => LANGUAGE_GROUPS.map((group) => ({
  ...group,
  items: ttsServices.value.filter((item) => serviceGroup(item) === group.key)
})).filter((group) => group.items.length))
const ttsRecentItems = computed(() => recentLanguages.value
  .map((code) => ttsServices.value.find((item) => serviceLanguage(item) === code))
  .filter((item): item is ModelService => Boolean(item)))
const ttsService = computed(() => ttsServices.value.find((item) => serviceLanguage(item) === ttsLanguage.value))
const ttsVoiceOptions = computed(() => ttsService.value?.controls.find((item) => item.key === 'voiceId')?.options ?? [])
const asrReady = computed(() => !serviceLoading.value && !!asrService.value
  && ['ready', 'degraded'].includes(asrService.value.status))
const ttsReady = computed(() => !serviceLoading.value && !!ttsService.value
  && ['ready', 'degraded'].includes(ttsService.value.status))
const ttsLanguageName = computed(() => languageName(ttsLanguage.value))
const ttsServiceStatus = computed(() => ttsService.value?.status ?? 'disabled')
const ttsStatusTone = computed<'success' | 'warning' | 'danger' | 'neutral'>(() => {
  if (ttsServiceStatus.value === 'ready') return 'success'
  if (ttsServiceStatus.value === 'degraded') return 'warning'
  return ttsService.value ? 'danger' : 'neutral'
})
const ttsStatusLabel = computed(() => {
  if (serviceLoading.value) return tt('speechCenter.tts.loading', 'TTS 加载中')
  if (!ttsService.value) return tt('speechCenter.tts.unavailable', 'TTS 不可用')
  return ttsServiceStatus.value === 'degraded' ? tt('speechCenter.tts.evaluating', 'TTS 评测中') : tt('speechCenter.tts.ready', 'TTS 可用')
})
const ttsStatusIcon = computed(() => {
  if (serviceLoading.value) return PhClockCounterClockwise
  if (ttsServiceStatus.value === 'ready') return PhCheckCircle
  if (ttsServiceStatus.value === 'degraded') return PhWarningCircle
  return PhXCircle
})
const ttsQualityHint = computed(() => ttsServiceStatus.value === 'degraded'
  ? tt('speechCenter.tts.qualityHint', '该语言音色处于评测阶段，建议试听或校对后再用于正式内容。')
  : '')
const ttsCommercialHint = computed(() => ttsService.value?.metadata.speechCommercialUse === false
  ? tt('speechCenter.tts.commercialHint', '该音色为非商用许可，仅限评测或取得授权后使用。')
  : '')
const ttsDetectedService = computed(() => {
  const language = ttsDetection.value?.language
  return language ? ttsServices.value.find((item) => serviceLanguage(item) === language) : undefined
})
const ttsDetectionBlocked = computed(() => Boolean(
  ttsAutoDetect.value
  && ttsDetection.value?.reliable
  && ttsDetection.value.language
  && !ttsDetectedService.value
))
const ttsDetectionHint = computed(() => {
  if (!ttsAutoDetect.value) return ''
  if (ttsDetecting.value) return tt('speechCenter.detect.detecting', '正在识别文本语言…')
  if (ttsDetectionError.value) return tt('speechCenter.detect.unavailable', '自动识别暂不可用，请手动选择语言。')
  const detected = ttsDetection.value
  if (detected?.reliable && detected.language) {
    const name = languageName(detected.language)
    return ttsDetectedService.value
      ? tt('speechCenter.detect.detected', '已识别为 {lang}', { lang: name })
      : tt('speechCenter.detect.detectedUnsupported', '识别为 {lang}，但语音合成暂不支持该语言。', { lang: name })
  }
  if (detected && ttsText.value.trim()) return tt('speechCenter.detect.unreliable', '无法可靠识别，请手动选择语言。')
  return ''
})
const ttsDetectionTone = computed<'info' | 'success' | 'warning' | 'danger'>(() => {
  if (ttsDetectionError.value || ttsDetectionBlocked.value) return 'warning'
  if (ttsDetection.value?.reliable && ttsDetectedService.value) return 'success'
  return 'info'
})
const ttsDetectionIcon = computed(() => {
  if (ttsDetecting.value) return PhSpinnerGap
  if (ttsDetectionError.value || ttsDetectionBlocked.value) return PhWarningCircle
  if (ttsDetection.value?.reliable && ttsDetectedService.value) return PhCheckCircle
  return PhInfo
})
const ttsResultMeta = computed(() => {
  const job = ttsJob.value
  if (!job) return ''
  const duration = job.artifact?.durationMs ? tt('speechCenter.seconds', '{n} 秒', { n: (job.artifact.durationMs / 1000).toFixed(1) }) : ''
  const size = formatSize(job.artifact?.bytes)
  return [ttsLanguageName.value, voiceName(job.voiceId), duration, size]
    .filter(Boolean).join(' · ')
})
const pageCount = computed(() => Math.max(1, Math.ceil(historyTotal.value / historySize)))
const ttsChars = computed(() => ttsText.value.trim().length)

onMounted(async () => {
  await loadServices()
  ensureTtsSelection()
  await loadHistory()
})

onBeforeUnmount(() => {
  if (ttsDetectTimer.value) clearTimeout(ttsDetectTimer.value)
  ttsDetectSeq.value += 1
  revokeAudio()
  revokeHistoryAudio()
  if (asrAudioUrl.value) URL.revokeObjectURL(asrAudioUrl.value)
})

/** 加载语音服务状态。 */
async function loadServices(): Promise<void> {
  serviceLoading.value = true
  try {
    services.value = (await listModelServices()).filter((item) => item.metadata.source === 'speech')
  } catch (ex) {
    error.value = messageOf(ex)
  } finally {
    serviceLoading.value = false
  }
}

/** 确保 TTS 语言与音色属于当前目录。 */
function ensureTtsSelection(): void {
  if (!ttsServices.value.length) return
  if (!ttsServices.value.some((item) => serviceLanguage(item) === ttsLanguage.value)) {
    ttsLanguage.value = serviceLanguage(ttsServices.value.find((item) => serviceLanguage(item) === 'zh-CN')
      || ttsServices.value[0])
  }
  ensureVoice()
  addRecent(ttsLanguage.value)
}

/** 切换语言后优先恢复该语言上次音色，否则使用默认音色。 */
function ensureVoice(): void {
  const values = ttsVoiceOptions.value.map((item) => String(item.value))
  const remembered = voiceMemory.value[ttsLanguage.value]
  const next = remembered && values.includes(remembered) ? remembered : values[0] ?? ''
  if (ttsVoice.value !== next) ttsVoice.value = next
}

/** 服务 ID 到语言代码（兼容旧目录缺少 metadata 的情况）。 */
function languageOf(serviceId: string): string {
  const languages: Record<string, string> = {
    'speech:asr-zh': 'zh-CN', 'speech:asr-en': 'en', 'speech:asr-ja': 'ja',
    'speech:asr-ko': 'ko', 'speech:asr-yue': 'yue', 'speech:asr-auto': 'auto',
    'speech:tts-zh': 'zh-CN', 'speech:tts-pt': 'pt-BR'
  }
  return languages[serviceId] ?? serviceId.replace('speech:tts-', '')
}

/** 服务语言：优先使用注册表元数据。 */
function serviceLanguage(item: ModelService): string {
  return item.metadata.speechLanguage || languageOf(item.serviceId)
}

/** ASR 语言分组：常用、最近、亚洲，避免平铺列表。 */
const asrLanguageGroups = computed(() => LANGUAGE_GROUPS.map((group) => ({
  ...group,
  items: asrServices.value.filter((item) => serviceLanguage(item) !== 'auto'
    && serviceGroup(item) === group.key)
})).filter((group) => group.items.length))
const asrRecentItems = computed(() => asrRecentLanguages.value
  .filter((code) => code !== 'auto')
  .map((code) => asrServices.value.find((item) => serviceLanguage(item) === code))
  .filter((item): item is ModelService => item !== undefined))

/** 服务分组：优先使用注册表元数据。 */
function serviceGroup(item: ModelService): TtsLanguageGroup {
  return (item.metadata.speechGroup as TtsLanguageGroup | undefined) || 'other'
}

/** 分组顺序。 */
function groupOrder(group?: string): number {
  const index = LANGUAGE_GROUPS.findIndex((item) => item.key === group)
  return index < 0 ? LANGUAGE_GROUPS.length : index
}

/** 语言展示名。 */
function languageName(language: string): string {
  if (language === 'auto') return tt('speechCenter.autoDetectLabel', '自动识别')
  return LANGUAGE_LABELS[language] ?? language
}

/** 音色展示名；优先使用目录标签，历史记录回退本地映射。 */
function voiceName(voiceId?: string, fallback?: string): string {
  if (!voiceId) return fallback || '—'
  return fallback || VOICE_LABELS[voiceId] || voiceId
}

/** 记录最近使用语言，最多 3 个。 */
function addRecent(language: string): void {
  if (!language) return
  const next = [language, ...recentLanguages.value.filter((item) => item !== language)].slice(0, 3)
  recentLanguages.value = next
  localStorage.setItem(RECENT_KEY, JSON.stringify(next))
}

/** 点击最近使用语言。 */
function selectRecentLanguage(language: string): void {
  disableAutoDetect()
  ttsLanguage.value = language
}

/** ASR 最近语言：关闭自动识别并指定语言。 */
function selectRecentAsrLanguage(language: string): void {
  asrAutoDetect.value = false
  asrLanguage.value = language
}

/** 手动切换语言后关闭自动识别，避免输入不断覆盖用户选择。 */
function onTtsLanguageChange(): void {
  disableAutoDetect()
}

/** 关闭自动识别并清理识别状态。 */
function disableAutoDetect(): void {
  ttsAutoDetect.value = false
  localStorage.setItem(AUTO_DETECT_KEY, 'false')
  ttsDetection.value = null
  ttsDetectionError.value = false
}

/** 自动识别开关变化。 */
function onAutoDetectChange(): void {
  localStorage.setItem(AUTO_DETECT_KEY, String(ttsAutoDetect.value))
  if (ttsAutoDetect.value) {
    scheduleTtsDetection()
  } else {
    ttsDetectSeq.value += 1
    ttsDetection.value = null
    ttsDetectionError.value = false
    ttsDetecting.value = false
  }
}

/** 输入停止 500ms 后识别语言；空文本立即清理。 */
function scheduleTtsDetection(): void {
  if (ttsDetectTimer.value) {
    clearTimeout(ttsDetectTimer.value)
    ttsDetectTimer.value = null
  }
  if (!ttsAutoDetect.value || !ttsText.value.trim()) {
    ttsDetectSeq.value += 1
    ttsDetection.value = null
    ttsDetectionError.value = false
    ttsDetecting.value = false
    return
  }
  ttsDetection.value = null
  ttsDetectionError.value = false
  ttsDetecting.value = true
  ttsDetectTimer.value = setTimeout(() => {
    ttsDetectTimer.value = null
    void runTtsDetection()
  }, 500)
}

/** 调用翻译服务的轻量语言检测；只在高置信度时切换语言。 */
async function runTtsDetection(): Promise<void> {
  const value = ttsText.value
  if (!ttsAutoDetect.value || !value.trim()) return
  const seq = ++ttsDetectSeq.value
  ttsDetecting.value = true
  ttsDetectionError.value = false
  try {
    const detected = await detectTranslationLanguage(value)
    if (seq !== ttsDetectSeq.value || !ttsAutoDetect.value || value !== ttsText.value) return
    ttsDetection.value = detected
    if (detected.reliable && detected.language && ttsServices.value.some(
      (item) => serviceLanguage(item) === detected.language)) {
      ttsLanguage.value = detected.language
    }
  } catch {
    if (seq === ttsDetectSeq.value) {
      ttsDetection.value = null
      ttsDetectionError.value = true
    }
  } finally {
    if (seq === ttsDetectSeq.value) ttsDetecting.value = false
  }
}

/** 语速恢复默认。 */
function resetSpeed(): void {
  ttsSpeed.value = 1
  savePrefs()
}

/** 清空 TTS 文本与结果。 */
function clearTtsText(): void {
  ttsText.value = ''
  ttsJob.value = null
  error.value = ''
  notice.value = ''
  revokeAudio()
}

watch(ttsLanguage, () => {
  ensureVoice()
  addRecent(ttsLanguage.value)
  ttsJob.value = null
  revokeAudio()
  savePrefs()
})

watch(ttsVoice, () => {
  if (!ttsVoice.value || !ttsLanguage.value) return
  voiceMemory.value = { ...voiceMemory.value, [ttsLanguage.value]: ttsVoice.value }
  localStorage.setItem(VOICE_MEMORY_KEY, JSON.stringify(voiceMemory.value))
  savePrefs()
})

watch(ttsSpeed, savePrefs)
watch(ttsText, scheduleTtsDetection)

/** 切换页签。 *//** 切换页签。 */
function selectTab(next: Tab): void {
  tab.value = next
  error.value = ''
  notice.value = ''
  if (next === 'history') void loadHistory()
}

/** 接收录音/上传音频，并立即生成本地预览地址。 */
function setAsrFile(file: File, duration = 0): void {
  clearAsrFile()
  asrFile.value = file
  asrAudioDuration.value = duration
  asrAudioUrl.value = URL.createObjectURL(file)
  asrJob.value = null
  transcript.value = ''
  void detectAsrLanguage(file)
}

/** 上传后立即探测语言，作为卡片内提示；失败不阻断转写。 */
async function detectAsrLanguage(file: File): Promise<void> {
  const seq = ++asrDetectSeq.value
  asrDetectedLanguage.value = ''
  asrDetectProbability.value = null
  asrDetectError.value = ''
  asrDetectLoading.value = true
  try {
    const result = await detectSpeechLanguage(file)
    if (seq !== asrDetectSeq.value) return
    asrDetectedLanguage.value = result.language || ''
    asrDetectProbability.value = typeof result.probability === 'number' ? result.probability : null
  } catch {
    if (seq === asrDetectSeq.value) asrDetectError.value = tt('speechCenter.asr.detectHint', '未能提前识别语言，提交后仍会自动检测')
  } finally {
    if (seq === asrDetectSeq.value) asrDetectLoading.value = false
  }
}

/** 使用提前探测到的语言作为指定语言。 */
function useDetectedAsrLanguage(): void {
  if (!asrDetectedService.value) return
  asrAutoDetect.value = false
  asrLanguage.value = asrDetectedLanguage.value
}

/** 清理 ASR 音频与预览。 */
function clearAsrFile(): void {
  if (asrAudioUrl.value) URL.revokeObjectURL(asrAudioUrl.value)
  asrAudioUrl.value = ''
  asrAudioDuration.value = 0
  asrFile.value = null
  asrJob.value = null
  transcript.value = ''
  asrDetectSeq.value += 1
  asrDetectedLanguage.value = ''
  asrDetectProbability.value = null
  asrDetectLoading.value = false
  asrDetectError.value = ''
}

/** 空结果后强制使用自动识别重试。 */
async function retryAsrAuto(): Promise<void> {
  asrAutoDetect.value = true
  await submitAsr()
}

/** 关闭自动识别并聚焦语言选择器。 */
function focusAsrLanguage(): void {
  asrAutoDetect.value = false
  void nextTick(() => asrLanguageSelect.value?.focus())
}

/** 录音/上传音频。 */
function onAsrRecorded(payload: { blob: Blob; filename: string; duration?: number }): void {
  const file = payload.blob instanceof File
    ? payload.blob
    : new File([payload.blob], payload.filename, { type: payload.blob.type || 'audio/webm' })
  setAsrFile(file, Number(payload.duration) || 0)
}

/** 读取音频元数据，补充上传文件时长。 */
function onAsrAudioMeta(event: Event): void {
  const audio = event.target as HTMLAudioElement
  if (Number.isFinite(audio.duration) && audio.duration > 0) {
    asrAudioDuration.value = audio.duration
  }
}

/** 提交 ASR。 */
async function submitAsr(): Promise<void> {
  if (!asrFile.value || asrBusy.value) {
    error.value = tt('speechCenter.asr.needAudio', '请先录音或上传音频')
    return
  }
  asrBusy.value = true
  error.value = ''
  notice.value = ''
  try {
    asrJob.value = await submitSpeechAsr(asrFile.value, asrRequestLanguage.value,
      newIdempotencyKey('speech-center-asr-'))
    const done = await waitSpeechJob(asrJob.value.jobId, 90000)
    asrJob.value = done
    transcript.value = done.result?.transcript ?? ''
    if (!transcript.value) throw new Error(tt('speechCenter.asr.noSpeech', '未识别到有效语音'))
    notice.value = tt('speechCenter.asr.done', '转写完成')
    await loadHistory()
  } catch (ex) {
    error.value = messageOf(ex)
    if (asrJob.value) asrJob.value = await safeGetJob(asrJob.value.jobId)
  } finally {
    asrBusy.value = false
  }
}

/** 取消 ASR。 */
async function cancelAsr(): Promise<void> {
  if (!asrJob.value) return
  try {
    await cancelSpeechJob(asrJob.value.jobId)
    asrJob.value = await safeGetJob(asrJob.value.jobId)
    asrBusy.value = false
  } catch (ex) {
    error.value = messageOf(ex)
  }
}

/** 提交 TTS。 */
async function submitTts(): Promise<void> {
  const text = ttsText.value.trim()
  if (!text || ttsBusy.value) {
    error.value = tt('speechCenter.tts.needText', '请输入要合成的文本')
    return
  }
  if (text.length > 200) {
    error.value = tt('speechCenter.tts.textTooLong', '文本不能超过 200 字')
    return
  }
  if (!ttsService.value) {
    error.value = tt('speechCenter.tts.serviceUnavailable', '当前语言的语音合成服务不可用')
    return
  }
  if (ttsDetectionBlocked.value) {
    error.value = tt('speechCenter.tts.unsupportedLang', '当前文本检测到不受支持的语言，请手动选择可用语言')
    return
  }
  if (ttsAutoDetect.value && ttsDetecting.value) return
  ttsBusy.value = true
  error.value = ''
  notice.value = ''
  try {
    ttsJob.value = await submitSpeechTts(text, ttsVoice.value, ttsSpeed.value,
      newIdempotencyKey('speech-center-tts-'))
    const done = await waitSpeechJob(ttsJob.value.jobId, 180000)
    ttsJob.value = done
    if (!done.artifact?.artifactId) throw new Error(tt('speechCenter.noArtifact', '语音产物缺失'))
    await loadAudio(done.artifact.artifactId)
    toast.success(tt('speechCenter.tts.done', '合成完成'))
    addRecent(ttsLanguage.value)
    savePrefs()
    await loadHistory()
  } catch (ex) {
    error.value = messageOf(ex)
    if (ttsJob.value) ttsJob.value = await safeGetJob(ttsJob.value.jobId)
  } finally {
    ttsBusy.value = false
  }
}

/** 取消 TTS。 */
async function cancelTts(): Promise<void> {
  if (!ttsJob.value) return
  try {
    await cancelSpeechJob(ttsJob.value.jobId)
    ttsJob.value = await safeGetJob(ttsJob.value.jobId)
    ttsBusy.value = false
    toast.info(tt('speechCenter.tts.stopped', '已停止合成'))
  } catch (ex) {
    error.value = messageOf(ex)
  }
}

/** 保存本地偏好。 */
function savePrefs(): void {
  localStorage.setItem('maas.speech.language', ttsLanguage.value)
  localStorage.setItem('maas.speech.voice', ttsVoice.value)
  localStorage.setItem('maas.speech.speed', String(ttsSpeed.value))
}

/** 加载历史。 */
async function loadHistory(): Promise<void> {
  historyLoading.value = true
  try {
    const page = await listSpeechJobs({
      page: historyPage.value,
      size: historySize,
      mode: historyMode.value === 'all' ? undefined : historyMode.value,
      status: historyStatus.value === 'all' ? undefined : historyStatus.value
    })
    historyItems.value = page.items
    historyTotal.value = page.total
  } catch (ex) {
    error.value = messageOf(ex)
  } finally {
    historyLoading.value = false
  }
}

/** 修改筛选后回到第一页。 */
function applyHistoryFilter(): void {
  historyPage.value = 1
  void loadHistory()
}

/** 翻页。 */
function changePage(delta: number): void {
  const next = historyPage.value + delta
  if (next < 1 || next > pageCount.value) return
  historyPage.value = next
  void loadHistory()
}

/** 播放历史音频。 */
async function playHistory(job: SpeechJob): Promise<void> {
  if (!job.artifact?.artifactId) return
  try {
    const blob = await downloadSpeechArtifact(job.artifact.artifactId)
    revokeHistoryAudio()
    historyAudioUrl.value = URL.createObjectURL(blob)
    historyPlayingId.value = job.jobId
  } catch (ex) {
    error.value = messageOf(ex)
  }
}

/** 请求删除单条历史。 */
function askDeleteHistory(job: SpeechJob): void {
  confirmJob.value = job
  confirmKind.value = 'delete'
  confirmVisible.value = true
}

/** 请求清空历史。 */
function askClearHistory(): void {
  confirmJob.value = null
  confirmKind.value = 'clear'
  confirmVisible.value = true
}

/** 确认历史删除/清空。 */
async function confirmHistoryAction(): Promise<void> {
  confirmVisible.value = false
  try {
    if (confirmKind.value === 'delete' && confirmJob.value) {
      await deleteSpeechJob(confirmJob.value.jobId)
      toast.success(tt('speechCenter.history.deleted', '已删除语音记录'))
    } else if (confirmKind.value === 'clear') {
      const count = await clearSpeechJobs()
      toast.success(tt('speechCenter.history.cleared', '已清空 {count} 条记录', { count }))
      historyPage.value = 1
    }
    await loadHistory()
  } catch (ex) {
    error.value = messageOf(ex)
  } finally {
    confirmJob.value = null
  }
}

/** 复制文本。 */
async function copyText(text?: string): Promise<void> {
  if (!text) return
  try {
    if (window.isSecureContext && navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    } else {
      const area = document.createElement('textarea')
      area.value = text
      area.style.position = 'fixed'
      area.style.opacity = '0'
      document.body.appendChild(area)
      area.select()
      document.execCommand('copy')
      area.remove()
    }
    toast.success(tt('speechCenter.copied', '已复制'))
  } catch {
    toast.error(tt('speechCenter.copyFailed', '复制失败'))
  }
}

/** 下载 ASR 转写文本。 */
function downloadTranscript(text?: string): void {
  if (!text) return
  const blob = new Blob([text], { type: 'text/plain;charset=utf-8' })
  downloadBlob(blob, 'speech-transcript.txt')
}

/** 下载 TTS 音频；文件名包含语言、音色和日期。 */
async function downloadAudio(artifactId?: string, language = ttsLanguage.value,
                             voiceId = ttsVoice.value): Promise<void> {
  if (!artifactId) return
  try {
    const blob = await downloadSpeechArtifact(artifactId)
    const date = new Date().toISOString().slice(0, 10).replace(/-/g, '')
    const prefix = language ? `${language}-` : ''
    downloadBlob(blob, `tts-${prefix}${voiceId}-${date}.wav`)
  } catch (ex) {
    error.value = messageOf(ex)
  }
}

/** 触发浏览器下载。 */
function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  URL.revokeObjectURL(url)
}

/** 拉取并播放 TTS 音频。 */
async function loadAudio(artifactId: string): Promise<void> {
  revokeAudio()
  const blob = await downloadSpeechArtifact(artifactId)
  audioUrl.value = URL.createObjectURL(blob)
}

/** 安全查询任务；失败不覆盖原错误。 */
async function safeGetJob(jobId: string): Promise<SpeechJob | null> {
  try {
    return await getSpeechJob(jobId)
  } catch {
    return null
  }
}

function revokeAudio(): void {
  if (audioUrl.value) {
    URL.revokeObjectURL(audioUrl.value)
    audioUrl.value = ''
  }
}

function revokeHistoryAudio(): void {
  if (historyAudioUrl.value) {
    URL.revokeObjectURL(historyAudioUrl.value)
    historyAudioUrl.value = ''
  }
  historyPlayingId.value = null
}

/** 把 ASR 结果带入翻译页；用户点击后才跳转，不自动切换。 */
function goTranslationSuggestion(): void {
  if (!transcript.value) return
  void router.push({
    path: '/translation',
    query: {
      text: transcript.value,
      source: asrSuggestionLanguage.value,
      target: asrTranslationTarget.value
    }
  })
}

/** 把 ASR 结果带入 TTS；只预填，不自动合成。 */
function useTtsSuggestion(): void {
  if (!transcript.value || !asrSuggestedTts.value) return
  ttsText.value = transcript.value
  ttsLanguage.value = asrSuggestionLanguage.value
  ensureVoice()
  tab.value = 'tts'
}

/** 读取 localStorage JSON；损坏时回退默认值。 */
function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key)
    return raw ? JSON.parse(raw) as T : fallback
  } catch {
    return fallback
  }
}

/** TTS 文本输入快捷键：Ctrl/Cmd + Enter 提交。 */
function onTtsKeydown(event: KeyboardEvent): void {
  if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
    event.preventDefault()
    void submitTts()
  }
}

function formatTime(value?: string): string {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '—' : date.toLocaleString()
}

function formatSize(value?: string | number): string {
  const bytes = Number(value ?? 0)
  if (!bytes) return '—'
  return bytes < 1024 * 1024 ? `${(bytes / 1024).toFixed(0)} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function messageOf(error: unknown): string {
  return error instanceof Error ? error.message : String(error)
}
</script>

<template>
  <div class="speech-center">
    <PageHeader :title="tt('speechCenter.title', '语音中心')" :subtitle="tt('speechCenter.subtitle', '录音/上传转写、文本合成与 30 天语音历史')">
      <template #actions>
        <StatusChip :label="asrStatusLabel" :tone="asrStatusTone" :icon="asrStatusIcon" />
        <StatusChip :label="ttsStatusLabel" :tone="ttsStatusTone" :icon="ttsStatusIcon" />
      </template>
    </PageHeader>

    <div class="tabs" role="tablist" :aria-label="tt('speechCenter.tabsAria', '语音功能')">
      <button class="tab" :class="{ active: tab === 'asr' }" type="button" role="tab"
        :aria-selected="tab === 'asr'" @click="selectTab('asr')">
        <PhMicrophone :size="16" />{{ tt('speechCenter.tab.asr', '语音转写') }} <span class="abbr">ASR</span>
      </button>
      <button class="tab" :class="{ active: tab === 'tts' }" type="button" role="tab"
        :aria-selected="tab === 'tts'" @click="selectTab('tts')">
        <PhSpeakerHigh :size="16" />{{ tt('speechCenter.tab.tts', '语音合成') }} <span class="abbr">TTS</span>
      </button>
      <button class="tab" :class="{ active: tab === 'history' }" type="button" role="tab"
        :aria-selected="tab === 'history'" @click="selectTab('history')">
        <PhClockCounterClockwise :size="16" />{{ tt('speechCenter.tab.history', '历史记录') }}
      </button>
    </div>

    <StatusHint v-if="error" tone="danger" :message="error" />
    <StatusHint v-else-if="notice" tone="success" :message="notice" />

    <section v-if="tab === 'asr'" class="tts-layout asr-layout">
      <div class="panel tts-compose asr-compose">
        <div class="panel__head">
          <h2><PhMicrophone :size="18" />{{ tt('speechCenter.tab.asr', '语音转写') }} <span class="abbr">ASR</span></h2>
          <button v-if="asrBusy" class="btn btn--danger" type="button" @click="cancelAsr">
            <PhStop :size="15" />{{ tt('speechCenter.asr.stop', '停止转写') }}
          </button>
        </div>
        <p class="muted">{{ tt('speechCenter.asr.inputHint', '录音或上传 wav/mp3/m4a/flac/ogg/webm；单文件 ≤5 分钟、≤50MB。') }}</p>
        <VoiceRecorder @recorded="onAsrRecorded" @cancelled="error = ''" />
        <div v-if="asrFile" class="file-line asr-file">
          <PhWaveform :size="18" weight="duotone" class="asr-file__icon" />
          <div class="asr-file__meta">
            <span class="mono">{{ asrFile.name }}</span>
            <span class="muted">{{ formatSize(asrFile.size) }}<template v-if="asrDurationLabel"> · {{ asrDurationLabel }}</template></span>
          </div>
          <audio v-if="asrAudioUrl" class="asr-file__audio" :src="asrAudioUrl" controls
            @loadedmetadata="onAsrAudioMeta" />
          <div v-if="asrDetectLoading" class="asr-file__detect">
            <PhSpinnerGap :size="14" class="spin" />{{ tt('speechCenter.asr.detecting', '正在探测语言…') }}
          </div>
          <div v-else-if="asrDetectedLanguage" class="asr-file__detect">
            <PhGlobe :size="14" />
            {{ tt('speechCenter.asr.detectedLanguage', '检测语言：') }}{{ languageName(asrDetectedLanguage) }}
            <span v-if="asrDetectProbability != null" class="muted">
              {{ Math.round(asrDetectProbability * 100) }}%
            </span>
            <button v-if="asrDetectedService && !asrAutoDetect"
              class="link" type="button" @click="useDetectedAsrLanguage">
              {{ tt('speechCenter.asr.useLanguage', '使用此语言') }}
            </button>
          </div>
          <div v-else-if="asrDetectError" class="asr-file__detect muted">
            {{ asrDetectError }}
          </div>
          <button class="icon-btn" type="button" :aria-label="tt('speechCenter.asr.removeAudio', '移除音频')" :title="tt('speechCenter.asr.removeAudio', '移除音频')"
            @click="clearAsrFile">
            <PhX :size="15" />
          </button>
        </div>
        <label class="asr-auto-toggle">
          <input v-model="asrAutoDetect" type="checkbox" />
          <span class="asr-auto-toggle__text">
            <strong>{{ tt('speechCenter.asr.autoDetect', '自动识别语言') }}</strong>
            <span class="muted">{{ tt('speechCenter.asr.autoDetectHint', '不确定语言时推荐；使用 Whisper CPU，速度较慢') }}</span>
          </span>
          <StatusChip v-if="asrAutoDetect && asrService" :label="tt('speechCenter.asr.autoDetect', '自动识别')"
            :tone="asrService.status === 'degraded' ? 'warning' : 'success'"
            :icon="asrService.status === 'degraded' ? PhWarningCircle : PhCheckCircle" />
        </label>
        <div class="row">
          <label class="field asr-language-field">
            <span class="field__label"><PhGlobe :size="14" />{{ tt('speechCenter.asr.language', '指定语言') }}</span>
            <select ref="asrLanguageSelect" v-model="asrLanguage" class="input"
              :disabled="asrAutoDetect || serviceLoading || !asrServices.length">
              <optgroup v-for="group in asrLanguageGroups" :key="group.key" :label="group.label">
                <option v-for="item in group.items" :key="item.serviceId"
                  :value="serviceLanguage(item)">
                  {{ languageName(serviceLanguage(item)) }}{{ item.status === 'degraded' ? ' · ' + tt('speechCenter.trial', '试用') : '' }}
                </option>
              </optgroup>
            </select>
            <StatusChip v-if="asrService" :label="asrService.status === 'degraded' ? tt('speechCenter.trial', '试用') : tt('speechCenter.asr.canTranscribe', '可转写')"
              :tone="asrService.status === 'degraded' ? 'warning' : 'success'"
              :icon="asrService.status === 'degraded' ? PhWarningCircle : PhCheckCircle" />
          </label>
          <button class="btn btn--primary" type="button" :disabled="asrBusy || !asrFile || !asrReady" @click="submitAsr">
            <PhMicrophone :size="15" />{{ asrBusy ? tt('speechCenter.asr.transcribing', '转写中…') : (asrAutoDetect ? tt('speechCenter.asr.startAuto', '开始自动转写') : tt('speechCenter.asr.start', '开始转写')) }}
          </button>
          <span v-if="!asrReady" class="muted">{{ tt('speechCenter.asr.unavailable', 'ASR 服务不可用') }}</span>
        </div>
        <div v-if="!asrAutoDetect && asrRecentItems.length" class="recent-row">
          <span class="field__label"><PhClockCounterClockwise :size="14" />{{ tt('speechCenter.recent', '最近') }}</span>
          <button v-for="item in asrRecentItems" :key="item.serviceId" class="recent-chip" type="button"
            :class="{ active: asrLanguage === serviceLanguage(item) }"
            @click="selectRecentAsrLanguage(serviceLanguage(item))">
            {{ languageName(serviceLanguage(item)) }}
          </button>
        </div>
        <p v-if="!asrAutoDetect && asrService?.status === 'degraded'" class="field__hint">
          {{ tt('speechCenter.asr.trialHint', '试用语言结果需校对；如质量不稳定，请切换到自动识别或中文/英语。') }}
        </p>
        <p v-else-if="!asrAutoDetect" class="field__hint">
          {{ tt('speechCenter.asr.trialSelectable', '未正式启用的语言也可选择试用，结果会标记为“试用”。') }}
        </p>
      </div>

      <div class="panel tts-result asr-result">
        <div class="panel__head">
          <h2><PhWaveform :size="18" />{{ tt('speechCenter.asr.resultTitle', '转写结果') }} <span class="abbr">ASR</span></h2>
          <div class="result-head-status">
            <StatusChip v-if="asrResultTrial" :label="tt('speechCenter.asr.trialCheck', '试用 · 建议校对')"
              tone="warning" :icon="PhWarningCircle" />
            <StatusTag v-if="asrJob" :status="asrJob.status" type="inference" />
          </div>
        </div>
        <StatusHint v-if="asrResultOutside" tone="warning"
          :message="tt('speechCenter.asr.outsideHint', '检测语言未纳入正式 ASR 服务；已保留转写文本，建议校对后再使用。')" />
        <template v-if="asrBusy">
          <div class="result-placeholder">
            <PhWaveform :size="42" />
            <p>{{ tt('speechCenter.asr.recognizing', '正在识别语音…') }}</p>
            <span class="muted">{{ tt('speechCenter.asr.recognizingHint', '自动识别可能稍慢，请稍候') }}</span>
          </div>
        </template>
        <template v-else-if="transcript">
          <div class="result__head">
            <span class="result-meta">
              <template v-if="asrJob?.result?.detectedLanguage">
                {{ tt('speechCenter.asr.detectedLanguage', '检测语言：') }}{{ languageName(asrSuggestionLanguage) }}
              </template>
              <template v-if="asrJob?.result?.audioSeconds">
                · {{ asrJob.result.audioSeconds.toFixed(1) }}s
              </template>
              <template v-if="asrResultProbability != null">
                · {{ tt('speechCenter.asr.confidence', '检测置信度') }} {{ Math.round(asrResultProbability * 100) }}%
              </template>
            </span>
            <div class="actions">
              <button class="btn" type="button" @click="copyText(transcript)">
                <PhCopy :size="14" />{{ tt('speechCenter.copy', '复制') }}
              </button>
              <button class="btn" type="button" @click="downloadTranscript(transcript)">
                <PhDownloadSimple :size="14" />TXT
              </button>
            </div>
          </div>
          <pre class="transcript">{{ transcript }}</pre>
          <div class="next-actions">
            <div class="next-actions__copy">
              <strong>{{ tt('speechCenter.asr.nextSteps', '下一步建议') }}</strong>
              <span class="muted">
                {{ tt('speechCenter.asr.translateTo', '翻译为 {lang}', { lang: languageName(asrTranslationTarget) }) }} ·
                {{ tt('speechCenter.asr.recommendedVoice', '推荐音色') }} {{ asrSuggestedVoice ? voiceName(asrSuggestedVoice) : tt('speechCenter.asr.noTtsVoice', '暂无可直接使用的 TTS 音色') }}
              </span>
            </div>
            <div class="actions">
              <button class="btn" type="button" @click="goTranslationSuggestion">
                <PhTranslate :size="15" />{{ tt('speechCenter.asr.goTranslate', '去翻译') }}
              </button>
              <button class="btn" type="button" :disabled="!asrSuggestedTts" @click="useTtsSuggestion">
                <PhSpeakerHigh :size="15" />{{ tt('speechCenter.asr.goSynthesize', '去合成') }}
              </button>
            </div>
          </div>
          <div class="result-actions">
            <button class="btn" type="button" :disabled="asrBusy || !asrFile" @click="submitAsr">
              <PhArrowsClockwise :size="15" />{{ tt('speechCenter.asr.retranscribe', '重新转写') }}
            </button>
          </div>
        </template>
        <EmptyState v-else :title="tt('speechCenter.asr.emptyTitle', '还没有转写结果')"
          :description="tt('speechCenter.asr.emptyDesc', '录制或上传音频，选择语言后开始转写。')"
          :icon="PhWaveform" />
        <div v-if="asrJob" class="job">
          <div class="job__meta">
            <StatusTag :status="asrJob.status" type="inference" />
            <span v-if="asrJob.result?.detectedLanguage" class="muted">
              {{ tt('speechCenter.asr.detectedLanguage', '检测语言：') }}{{ languageName(asrJob.result.detectedLanguage) }}
            </span>
            <span v-if="asrJob.error" class="error">{{ asrJob.error.message }}</span>
            <template v-if="asrJob.status === 'failed'">
              <button v-if="asrJob.error?.code === 'ASR_NO_SPEECH'" class="btn btn--ghost btn--sm"
                type="button" :disabled="asrBusy" @click="retryAsrAuto">
                <PhArrowsClockwise :size="14" />{{ tt('speechCenter.asr.autoRetry', '自动识别重试') }}
              </button>
              <button v-if="asrJob.error?.code === 'ASR_NO_SPEECH'" class="link" type="button"
                @click="focusAsrLanguage">{{ tt('speechCenter.asr.changeLanguage', '换语言') }}</button>
              <button v-else class="btn btn--ghost btn--sm" type="button"
                :disabled="asrBusy" @click="submitAsr">
                <PhArrowsClockwise :size="14" />{{ tt('speechCenter.retry', '重试') }}
              </button>
            </template>
            <details class="job__details">
              <summary>{{ tt('speechCenter.jobDetails', '任务详情') }}</summary>
              <span class="mono">{{ asrJob.jobId }}</span>
            </details>
          </div>
        </div>
      </div>
    </section>

    <section v-else-if="tab === 'tts'" class="tts-layout">
      <div class="panel tts-compose">
        <div class="panel__head">
          <h2><PhSpeakerHigh :size="18" />{{ tt('speechCenter.tab.tts', '语音合成') }} <span class="abbr">TTS</span></h2>
          <StatusTag v-if="ttsJob" :status="ttsJob.status" type="inference" />
        </div>

        <div class="field field--full">
          <div class="field__line">
            <label class="field__label" for="tts-text">{{ tt('speechCenter.tts.inputLabel', '输入文本') }}</label>
            <span class="muted">{{ ttsChars }}/200</span>
          </div>
          <textarea id="tts-text" v-model="ttsText" class="textarea" rows="7" maxlength="200"
            :placeholder="tt('speechCenter.tts.placeholder', '输入要播报的{lang}文本，最多 200 字', { lang: ttsLanguageName })"
            :aria-describedby="ttsQualityHint ? 'tts-quality-hint' : undefined"
            @keydown="onTtsKeydown" />
        </div>

        <div class="field-grid">
          <label class="field">
            <span class="field__line">
              <span class="field__label"><PhGlobe :size="14" />{{ tt('speechCenter.tts.language', '语言') }}</span>
              <span class="auto-detect">
                <input v-model="ttsAutoDetect" type="checkbox" :aria-label="tt('speechCenter.tts.autoDetectAria', '自动识别文本语言')"
                  @change="onAutoDetectChange" />
                {{ tt('speechCenter.tts.autoDetect', '自动识别') }}
              </span>
            </span>
            <select v-model="ttsLanguage" class="input" :disabled="serviceLoading || !ttsServices.length"
              @change="onTtsLanguageChange">
              <optgroup v-for="group in ttsLanguageGroups" :key="group.key" :label="group.label">
                <option v-for="item in group.items" :key="item.serviceId" :value="serviceLanguage(item)">
                  {{ languageName(serviceLanguage(item)) }}{{ item.status === 'degraded' ? ' · ' + tt('speechCenter.trial', '试用') : '' }}
                </option>
              </optgroup>
            </select>
          </label>
          <label class="field">
            <span class="field__label"><PhUserSound :size="14" />{{ tt('speechCenter.tts.voice', '音色') }}</span>
            <select v-model="ttsVoice" class="input" :disabled="!ttsVoiceOptions.length">
              <option v-for="item in ttsVoiceOptions" :key="String(item.value)" :value="String(item.value)">
                {{ voiceName(String(item.value), item.label) }}
              </option>
            </select>
          </label>
          <label class="field field--speed">
            <span class="field__label"><PhSpeedometer :size="14" />{{ tt('speechCenter.tts.speed', '语速') }} <strong>{{ ttsSpeed.toFixed(1) }}x</strong></span>
            <input v-model.number="ttsSpeed" type="range" min="0.7" max="1.3" step="0.1"
              :aria-label="tt('speechCenter.tts.speed', '语速')" />
            <button class="reset-btn" type="button" :disabled="ttsSpeed === 1" @click="resetSpeed">
              <PhArrowCounterClockwise :size="13" />{{ tt('speechCenter.reset', '重置') }}
            </button>
          </label>
        </div>

        <div v-if="ttsRecentItems.length" class="recent-row">
          <span class="field__label"><PhClockCounterClockwise :size="14" />{{ tt('speechCenter.recent', '最近') }}</span>
          <button v-for="item in ttsRecentItems" :key="item.serviceId" class="recent-chip" type="button"
            :class="{ active: ttsLanguage === serviceLanguage(item) }"
            @click="selectRecentLanguage(serviceLanguage(item))">
            {{ languageName(serviceLanguage(item)) }}
          </button>
        </div>

        <p v-if="ttsDetectionHint" class="detect-hint" :class="`tone-${ttsDetectionTone}`"
          role="status" aria-live="polite">
          <component :is="ttsDetectionIcon" :size="14" :class="{ spin: ttsDetecting }" />
          {{ ttsDetectionHint }}
        </p>
        <StatusHint v-if="ttsQualityHint" id="tts-quality-hint" tone="warning" :message="ttsQualityHint" />
        <StatusHint v-if="ttsCommercialHint" tone="warning" :message="ttsCommercialHint" />
        <StatusHint v-if="!serviceLoading && !ttsReady" tone="warning"
          :message="tt('speechCenter.tts.serviceUnavailableHint', '当前语言的语音合成服务不可用，请切换语言或稍后重试。')" />

        <div class="tts-actions">
          <button class="btn btn--ghost" type="button" :disabled="ttsBusy || !ttsText" @click="clearTtsText">
            <PhX :size="15" />{{ tt('speechCenter.clear', '清空') }}
          </button>
          <span class="shortcut">Ctrl/Cmd + Enter</span>
          <button v-if="ttsBusy" class="btn btn--danger" type="button" @click="cancelTts">
            <PhStop :size="15" />{{ tt('speechCenter.tts.stop', '停止合成') }}
          </button>
          <button class="btn btn--primary" type="button"
            :disabled="ttsBusy || !ttsText.trim() || !ttsReady || ttsDetectionBlocked
              || (ttsAutoDetect && ttsDetecting)" @click="submitTts">
            <PhSpeakerHigh :size="15" />{{ ttsBusy ? tt('speechCenter.tts.synthesizing', '合成中…') : tt('speechCenter.tts.synthesize', '合成语音') }}
          </button>
        </div>
      </div>

      <div class="panel tts-result">
        <div class="panel__head">
          <h2><PhWaveform :size="18" />{{ tt('speechCenter.tts.resultTitle', '合成结果') }}</h2>
          <span v-if="ttsBusy" class="muted">{{ tt('speechCenter.tts.synthesizingHint', '正在合成，请稍候…') }}</span>
        </div>
        <template v-if="ttsBusy">
          <div class="result-placeholder">
            <PhWaveform :size="42" />
            <p>{{ tt('speechCenter.tts.generating', '正在生成语音…') }}</p>
            <span class="muted">{{ tt('speechCenter.tts.generatingHint', '通常需要几秒钟') }}</span>
          </div>
        </template>
        <template v-else-if="audioUrl">
          <audio :src="audioUrl" controls class="result-audio" />
          <p class="result-meta">{{ ttsResultMeta }}</p>
          <div class="result-actions">
            <button class="btn" type="button" @click="downloadAudio(ttsJob?.artifact?.artifactId)">
              <PhDownloadSimple :size="15" />{{ tt('speechCenter.tts.downloadWav', '下载 WAV') }}
            </button>
            <button class="btn" type="button" :disabled="!ttsText.trim()" @click="submitTts">
              <PhArrowsClockwise :size="15" />{{ tt('speechCenter.tts.resynthesize', '重新合成') }}
            </button>
          </div>
        </template>
        <EmptyState v-else :title="tt('speechCenter.tts.emptyTitle', '还没有合成结果')"
          :description="tt('speechCenter.tts.emptyDesc', '输入文本，选择语言与音色后开始合成。')"
          :icon="PhWaveform" />
        <div v-if="ttsJob" class="job">
          <div class="job__meta">
            <StatusTag :status="ttsJob.status" type="inference" />
            <span>{{ voiceName(ttsJob.voiceId) }}</span>
            <span v-if="ttsJob.artifact?.durationMs" class="muted">
              {{ tt('speechCenter.seconds', '{n} 秒', { n: (ttsJob.artifact.durationMs / 1000).toFixed(1) }) }}
            </span>
            <details class="job__details">
              <summary>{{ tt('speechCenter.jobDetails', '任务详情') }}</summary>
              <span class="mono">{{ ttsJob.jobId }}</span>
            </details>
          </div>
          <StatusHint v-if="ttsJob.error" tone="danger" :message="ttsJob.error.message" />
        </div>
      </div>
    </section>

    <section v-else class="panel">
      <div class="panel__head">
        <h2><PhClockCounterClockwise :size="18" />{{ tt('speechCenter.history.title', '历史记录') }}
          <span class="muted">{{ tt('speechCenter.history.subtitle', '保留 30 天 · 仅本人可见') }}</span>
        </h2>
        <button class="btn btn--danger" type="button" :disabled="!historyItems.length" @click="askClearHistory">
          <PhTrash :size="15" />{{ tt('speechCenter.history.clearAll', '清空全部') }}
        </button>
      </div>
      <div class="row filters">
        <label class="field">
          <span class="field__label">{{ tt('speechCenter.history.type', '类型') }}</span>
          <select v-model="historyMode" class="input" @change="applyHistoryFilter">
            <option value="all">{{ tt('speechCenter.history.all', '全部') }}</option>
            <option value="asr">{{ tt('speechCenter.history.asr', '转写') }}</option>
            <option value="tts">{{ tt('speechCenter.history.tts', '合成') }}</option>
          </select>
        </label>
        <label class="field">
          <span class="field__label">{{ tt('speechCenter.history.status', '状态') }}</span>
          <select v-model="historyStatus" class="input" @change="applyHistoryFilter">
            <option value="all">{{ tt('speechCenter.history.all', '全部') }}</option>
            <option value="queued">{{ tt('speechCenter.status.queued', '排队中') }}</option>
            <option value="running">{{ tt('speechCenter.status.running', '处理中') }}</option>
            <option value="succeeded">{{ tt('speechCenter.status.succeeded', '已完成') }}</option>
            <option value="failed">{{ tt('speechCenter.status.failed', '失败') }}</option>
            <option value="cancelled">{{ tt('speechCenter.status.cancelled', '已取消') }}</option>
            <option value="expired">{{ tt('speechCenter.status.expired', '已过期') }}</option>
          </select>
        </label>
        <span class="muted">{{ tt('speechCenter.history.count', '{count} 条', { count: historyTotal }) }}</span>
      </div>
      <p v-if="historyLoading" class="muted">{{ tt('speechCenter.loading', '加载中…') }}</p>
      <EmptyState v-else-if="!historyItems.length" :title="tt('speechCenter.history.emptyTitle', '暂无语音历史')"
        :description="tt('speechCenter.history.emptyDesc', '完成的转写和合成记录会保留在这里。')" :icon="PhClockCounterClockwise" />
      <template v-else>
        <article v-for="item in historyItems" :key="item.jobId" class="history-item">
          <div class="history-item__main">
            <div class="history-item__head">
              <PhMicrophone v-if="item.mode === 'asr'" :size="16" />
              <PhSpeakerHigh v-else :size="16" />
              <strong>{{ item.mode === 'asr' ? tt('speechCenter.tab.asr', '语音转写') : tt('speechCenter.tab.tts', '语音合成') }}</strong>
              <StatusTag :status="item.status" type="inference" />
              <span class="muted">{{ formatTime(item.createdAt) }}</span>
            </div>
            <p class="history-item__text">
              {{ item.mode === 'asr' ? (item.result?.transcript || tt('speechCenter.history.noTranscript', '无转写文本')) : (item.result?.text || tt('speechCenter.history.textUnavailable', '原文不可用（未配置加密密钥）')) }}
            </p>
            <span class="muted">
              {{ item.mode === 'asr'
                ? `${formatSize(item.input?.bytes)} · ${item.result?.audioSeconds ?? '—'}s`
                : `${voiceName(item.voiceId)} · ${item.artifact?.durationMs ?? '—'}ms · ${formatSize(item.artifact?.bytes)}` }}
            </span>
          </div>
          <div class="history-item__actions">
            <button v-if="item.mode === 'asr'" class="mini" type="button" @click="copyText(item.result?.transcript)">
              <PhCopy :size="13" />{{ tt('speechCenter.copy', '复制') }}
            </button>
            <button v-if="item.mode === 'asr'" class="mini" type="button" @click="downloadTranscript(item.result?.transcript)">
              <PhDownloadSimple :size="13" />TXT
            </button>
            <template v-if="item.mode === 'tts' && item.artifact?.artifactId">
              <button class="mini" type="button" @click="playHistory(item)">
                <PhPlay :size="13" />{{ tt('speechCenter.history.play', '播放') }}
              </button>
              <button class="mini" type="button" @click="downloadAudio(item.artifact.artifactId, '', item.voiceId)">
                <PhDownloadSimple :size="13" />WAV
              </button>
              <button v-if="item.result?.text" class="mini" type="button" @click="copyText(item.result.text)">
                <PhCopy :size="13" />{{ tt('speechCenter.history.source', '原文') }}
              </button>
            </template>
            <button class="mini danger" type="button" @click="askDeleteHistory(item)">
              <PhTrash :size="13" />{{ tt('speechCenter.delete', '删除') }}
            </button>
          </div>
          <audio v-if="historyPlayingId === item.jobId && historyAudioUrl" :src="historyAudioUrl"
            controls autoplay class="history-audio" />
        </article>
      </template>
      <div v-if="pageCount > 1" class="pager">
        <button class="btn" type="button" :disabled="historyPage <= 1" @click="changePage(-1)">{{ tt('speechCenter.pager.prev', '上一页') }}</button>
        <span class="muted">{{ historyPage }} / {{ pageCount }}</span>
        <button class="btn" type="button" :disabled="historyPage >= pageCount" @click="changePage(1)">{{ tt('speechCenter.pager.next', '下一页') }}</button>
      </div>
    </section>

    <ConfirmDialog v-model:visible="confirmVisible"
      :title="confirmKind === 'clear' ? tt('speechCenter.confirm.clearTitle', '清空语音历史') : tt('speechCenter.confirm.deleteTitle', '删除语音记录')"
      :message="confirmKind === 'clear'
        ? tt('speechCenter.confirm.clearMessage', '清空后全部语音历史和音频将立即删除，且不可恢复。')
        : tt('speechCenter.confirm.deleteMessage', '删除后这条语音历史和音频将立即删除，且不可恢复。')"
      :confirm-text="tt('speechCenter.confirm.delete', '确认删除')" danger @confirm="confirmHistoryAction" />
  </div>
</template>

<style scoped>
.speech-center { display: flex; flex-direction: column; gap: var(--space-4); }
.tabs { display: flex; gap: var(--space-1); border-bottom: 1px solid var(--border); overflow-x: auto; }
.tab {
  display: inline-flex; align-items: center; gap: var(--space-2);
  height: 38px; padding: 0 var(--space-3); border: 0; border-bottom: 2px solid transparent;
  background: transparent; color: var(--text-secondary); cursor: pointer; font: inherit; white-space: nowrap;
}
.tab:hover { color: var(--text-primary); }
.tab.active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: var(--fw-medium); }
.abbr { color: var(--text-tertiary); font-size: var(--fs-tiny); letter-spacing: .04em; font-weight: var(--fw-medium); }
.panel {
  padding: var(--space-4); background: var(--bg-surface); border: 1px solid var(--border);
  border-radius: var(--radius-lg); display: flex; flex-direction: column; gap: var(--space-3); min-width: 0;
}
.panel__head, .result__head, .row, .history-item__head, .actions, .pager, .field__line, .tts-actions, .result-actions {
  display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); flex-wrap: wrap;
}
.panel__head h2, .result__head h3 {
  display: flex; align-items: center; gap: var(--space-2); margin: 0; font-size: var(--fs-body);
}
.panel__head h2 .muted { font-weight: var(--fw-normal); }
.muted { color: var(--text-tertiary); font-size: var(--fs-small); }
.mono { font-family: var(--font-mono, monospace); font-size: var(--fs-small); }
.error { color: var(--color-danger); font-size: var(--fs-small); }
.textarea, .input {
  border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-2);
  color: var(--text-primary); background: var(--bg-surface); font: inherit;
}
.textarea { width: 100%; resize: vertical; min-height: 148px; line-height: 1.6; }
.textarea:focus, .input:focus { outline: 2px solid var(--color-primary-soft); border-color: var(--color-primary); }
.input { height: 34px; }
.field { display: flex; flex-direction: column; gap: var(--space-1); min-width: 0; }
.field--full { width: 100%; }
.field__line { width: 100%; }
.field__label { display: inline-flex; align-items: center; gap: 4px; color: var(--text-secondary); font-size: var(--fs-small); }
.field__label strong { color: var(--text-primary); font-weight: var(--fw-medium); }
.auto-detect { display: inline-flex; align-items: center; gap: 4px; color: var(--text-tertiary); font-size: var(--fs-tiny); cursor: pointer; }
.auto-detect input { accent-color: var(--color-primary); }
.detect-hint { display: flex; align-items: center; gap: 4px; margin: 0; font-size: var(--fs-small); }
.detect-hint svg { flex: none; }
.detect-hint.tone-info { color: var(--text-tertiary); }
.detect-hint.tone-success { color: var(--color-success); }
.detect-hint.tone-warning { color: var(--color-warning); }
.detect-hint.tone-danger { color: var(--color-danger); }
.spin { animation: spin 1s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
.field-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) minmax(190px, .8fr); gap: var(--space-3); }
.field--speed { position: relative; padding-bottom: 20px; }
.field--speed input[type="range"] { width: 100%; accent-color: var(--color-primary); }
.reset-btn {
  position: absolute; inset-inline-end: 0; bottom: 0; display: inline-flex; align-items: center; gap: 3px;
  border: 0; background: transparent; color: var(--text-tertiary); cursor: pointer; font: inherit; font-size: var(--fs-small);
}
.reset-btn:disabled { opacity: .4; cursor: default; }
.recent-row { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-1); }
.recent-chip {
  display: inline-flex; align-items: center; height: 24px; padding: 0 var(--space-2);
  border: 1px solid var(--border); border-radius: var(--radius-full); background: transparent;
  color: var(--text-secondary); cursor: pointer; font: inherit; font-size: var(--fs-small);
}
.recent-chip:hover, .recent-chip.active { color: var(--color-primary); border-color: var(--color-primary); background: var(--color-primary-soft); }
.tts-layout, .asr-layout { display: grid; grid-template-columns: minmax(0, 1.35fr) minmax(300px, .9fr); gap: var(--space-4); align-items: start; }
.tts-compose, .tts-result, .asr-compose, .asr-result { min-height: 100%; }
.tts-actions { justify-content: flex-end; margin-top: auto; }
.tts-actions .btn--ghost { margin-inline-end: auto; }
.shortcut { margin-inline-end: auto; color: var(--text-tertiary); font-size: var(--fs-tiny); }
.btn, .mini, .icon-btn {
  display: inline-flex; align-items: center; justify-content: center; gap: 4px; height: 34px;
  padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md);
  background: var(--bg-surface); color: var(--text-primary); font: inherit; font-size: var(--fs-small); cursor: pointer;
}
.btn:hover, .mini:hover, .icon-btn:hover { background: var(--bg-hover); }
.btn--primary { border-color: transparent; background: var(--color-primary); color: var(--color-text-inverse); }
.btn--primary:hover { background: var(--color-primary-hover); }
.btn--ghost { border-color: transparent; background: transparent; color: var(--text-secondary); }
.btn--danger { border-color: transparent; background: transparent; color: var(--color-danger); }
.btn--danger:hover { background: var(--color-danger-soft); }
.icon-btn { width: 32px; height: 32px; padding: 0; }
.mini { height: 28px; padding: 0 var(--space-2); }
.mini.danger { color: var(--color-danger); }
.btn:disabled, .mini:disabled, .icon-btn:disabled { opacity: .45; cursor: not-allowed; }
.link { border: 0; background: transparent; color: var(--color-primary); cursor: pointer; font: inherit; font-size: var(--fs-small); }
.file-line { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-2); background: var(--bg-muted); border-radius: var(--radius-md); }
.asr-file { flex-wrap: wrap; }
.asr-file__icon { color: var(--color-primary); flex: none; }
.asr-file__meta { display: flex; flex-direction: column; gap: 2px; min-width: 0; flex: 1; }
.asr-file__meta .mono { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.asr-file__audio { width: min(100%, 360px); height: 32px; }
.asr-file__detect { display: flex; align-items: center; flex-wrap: wrap; gap: 4px; flex-basis: 100%; color: var(--text-secondary); font-size: var(--fs-small); }
.result-head-status { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; }
.next-actions { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); flex-wrap: wrap; }
.next-actions__copy { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.next-actions__copy strong { font-size: var(--fs-small); }
.asr-language-field .status-chip { align-self: flex-start; margin-top: 2px; }
.asr-auto-toggle { display: flex; align-items: flex-start; gap: var(--space-2); padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); cursor: pointer; }
.asr-auto-toggle input { margin-top: 4px; accent-color: var(--color-primary); }
.asr-auto-toggle__text { display: flex; flex-direction: column; gap: 2px; flex: 1; }
.asr-auto-toggle__text strong { font-size: var(--fs-small); }
.asr-auto-toggle .status-chip { flex: none; }
.asr-auto-action { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; }
.transcript {
  margin: 0; padding: var(--space-3); white-space: pre-wrap; overflow: auto; max-height: 360px;
  border-radius: var(--radius-md); background: var(--bg-page); font-family: var(--font-mono, monospace);
  font-size: 12px; line-height: 1.55;
}
.job { display: flex; flex-direction: column; gap: var(--space-2); padding: var(--space-2); border-radius: var(--radius-md); background: var(--bg-muted); }
.job__meta { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-2); font-size: var(--fs-small); }
.job__details { margin-inline-start: auto; color: var(--text-tertiary); font-size: var(--fs-small); }
.job__details summary { cursor: pointer; }
.job__details .mono { display: block; margin-top: 4px; color: var(--text-secondary); }
.result-placeholder {
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: var(--space-2);
  min-height: 220px; padding: var(--space-6); color: var(--text-tertiary); text-align: center;
}
.result-placeholder p { margin: 0; color: var(--text-secondary); }
.result-placeholder svg { color: var(--color-primary); animation: pulse 1.4s ease-in-out infinite; }
.result-audio { width: 100%; }
.result-meta { margin: 0; color: var(--text-secondary); font-size: var(--fs-small); }
.result-actions { justify-content: flex-start; }
.history-item {
  display: flex; flex-direction: column; gap: var(--space-2); padding: var(--space-3);
  border: 1px solid var(--border); border-radius: var(--radius-md);
}
.history-item__main { display: flex; flex-direction: column; gap: var(--space-1); min-width: 0; }
.history-item__head { justify-content: flex-start; }
.history-item__head svg { color: var(--text-tertiary); }
.history-item__text {
  margin: 0; color: var(--text-secondary); white-space: pre-wrap; display: -webkit-box;
  -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden;
}
.history-item__actions { display: flex; align-items: center; gap: var(--space-1); flex-wrap: wrap; }
.history-audio { width: 100%; }
.pager { justify-content: center; }
.filters { justify-content: flex-start; }
.filters .field { min-width: 120px; }
@keyframes pulse { 0%, 100% { opacity: .35; transform: scale(.96); } 50% { opacity: 1; transform: scale(1); } }
@media (max-width: 980px) {
  .tts-layout, .asr-layout { grid-template-columns: 1fr; }
  .field-grid { grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); }
  .field--speed { grid-column: 1 / -1; }
}
@media (max-width: 640px) {
  .field-grid { grid-template-columns: 1fr; }
  .tts-actions { align-items: stretch; }
  .tts-actions .btn, .tts-actions .shortcut { width: 100%; justify-content: center; }
  .tts-actions .shortcut { order: 3; }
  .tts-actions .btn--ghost { order: 2; }
  .tts-actions .btn--primary, .tts-actions .btn--danger { order: 1; }
  .row { align-items: stretch; }
  .row .field { width: 100%; }
}
@media (prefers-reduced-motion: reduce) {
  .result-placeholder svg, .spin { animation: none; }
}
</style>
