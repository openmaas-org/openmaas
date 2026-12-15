<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 翻译客户端：同步短文本翻译、自动经英语中转、路线提示与历史。 */
import { computed, onBeforeUnmount, onMounted, ref, watch, type Component } from 'vue'
import { useRoute } from 'vue-router'
import {
  PhArrowsLeftRight,
  PhCheckCircle,
  PhClockCounterClockwise,
  PhCopy,
  PhFlag,
  PhInfo,
  PhMagnifyingGlass,
  PhMinusCircle,
  PhSignpost,
  PhTranslate,
  PhTrash,
  PhWarning
} from '@phosphor-icons/vue'
import { EmptyState, Modal, PageHeader, ProgressBar, StatusChip, StatusHint } from '@/components/common'
import {
  cancelTranslationJob,
  createTranslationJob,
  detectTranslationLanguage,
  getTranslationJob,
  listTranslationGlossaries,
  listTranslationLanguages,
  submitTranslationFeedback,
  translateText,
  type TranslationDetection,
  type TranslationGlossary,
  type TranslationLanguage,
  type TranslationMode,
  type TranslationIssue,
  type TranslationJobStatus,
  type TranslationResult,
  type TranslationRoute,
  type TranslationTarget
} from '@/api/translation'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import { copyText } from '@/utils/clipboard'

const HISTORY_KEY = 'maas.translation.history.v1'
const PREFS_KEY = 'maas.translation.prefs.v1'
const HISTORY_LIMIT = 500
const CHUNK_CHARS = 1200
const ASYNC_TEXT_THRESHOLD = 300
const ASYNC_MAX_CHARS = 5000

interface TranslationHistoryItem {
  id: string
  createdAt: string
  sourceLang: string
  targetLang: string
  sourceText: string
  translatedText: string
  modeRequested: TranslationMode
  modeEffective: TranslationMode
  engine: string
  qualityStatus: string
  fallbackUsed: boolean
  processingTimeMs: number
  route?: TranslationRoute
  via?: string | null
  glossary?: string
}

interface TranslationPreferences {
  sourceLang?: string
  targetLang?: string
  mode?: TranslationMode
  allowPivot?: boolean
  sourceAuto?: boolean
  glossary?: string
}

interface RequestSnapshot {
  sourceLang: string
  targetLang: string
  text: string
  mode: TranslationMode
  allowPivot: boolean
  glossary: string
}

interface TranslationChunk {
  text: string
  separator: string
}

const LANGUAGE_LABELS: Record<string, string> = {
  'zh-CN': '简体中文',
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
  cy: 'Cymraeg（威尔士语）',
  et: 'Eesti（爱沙尼亚语）',
  eu: 'Euskara（巴斯克语）',
  kk: 'Қазақша（哈萨克语）',
  lv: 'Latviešu（拉脱维亚语）',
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
  sr: 'Српски（塞尔维亚语）'
}
const MODE_ORDER: Array<Exclude<TranslationMode, 'auto'>> = ['fast', 'standard', 'high']
const GROUP_ORDER = ['common', 'asian', 'southeast_asian', 'south_asian', 'european', 'middle_east', 'other']

const toast = useToast()
const route = useRoute()
const languages = ref<TranslationLanguage[]>([])
const glossaries = ref<TranslationGlossary[]>([])
const loadingLanguages = ref(true)
const sourceLang = ref('zh-CN')
const targetLang = ref('en')
const text = ref('')
const mode = ref<TranslationMode>('auto')
const allowPivot = ref(true)
const glossaryId = ref('')
const sourceAuto = ref(true)
const detectingSource = ref(false)
const detection = ref<TranslationDetection | null>(null)
const detectionError = ref(false)
const detectTimer = ref<ReturnType<typeof setTimeout> | null>(null)
const detectSeq = ref(0)
const result = ref<TranslationResult | null>(null)
const partialText = ref('')
const submitted = ref<RequestSnapshot | null>(null)
const error = ref('')
const busy = ref(false)
const chunkProgress = ref<{ total: number; completed: number } | null>(null)
const cancelled = ref(false)
const asyncJobId = ref('')
const asyncStatus = ref<TranslationJobStatus | ''>('')
let asyncPollTimer: ReturnType<typeof setTimeout> | null = null
let abortController: AbortController | null = null
const history = ref<TranslationHistoryItem[]>([])
const historyOpen = ref(false)
const historyQuery = ref('')
const historyLang = ref('')
const detailsOpen = ref(false)
const feedbackOpen = ref(false)
const feedbackIssue = ref<TranslationIssue | ''>('')
const feedbackNote = ref('')
const feedbackBusy = ref(false)
const feedbackError = ref('')

const sourceOptions = computed(() => languages.value)
const targetOptions = computed(() => {
  const source = languages.value.find((item) => item.code === sourceLang.value)
  return (source?.targets || []).filter(
    (item) => allowPivot.value || (item.route || 'direct') === 'direct'
  )
})
const currentTarget = computed(() => targetOptions.value.find(
  (item) => item.target === targetLang.value))
const currentRoute = computed<TranslationRoute>(() => currentTarget.value?.route || 'direct')
const currentVia = computed(() => currentTarget.value?.via || null)
const availableModes = computed(() => MODE_ORDER.filter(
  (item) => Boolean(currentTarget.value?.modes?.[item])))
const effectiveMode = computed<TranslationMode>(() => {
  if (!currentTarget.value) return 'auto'
  if (mode.value !== 'auto' && availableModes.value.includes(mode.value)) return mode.value
  if (availableModes.value.includes('standard')) return 'standard'
  return availableModes.value[0] || 'auto'
})
const currentModeInfo = computed(() => {
  if (!currentTarget.value) return undefined
  return currentTarget.value.modes?.[effectiveMode.value]
    || currentTarget.value.modes?.auto
    || currentTarget.value.modes?.[availableModes.value[0]]
})
const modeOptions = computed<TranslationMode[]>(() => ['auto', ...availableModes.value])

const showPivotToggle = computed(() => Boolean(sourceLang.value) && sourceLang.value !== 'en')
const targetCounts = computed(() => {
  const direct = targetOptions.value.filter(
    (item) => (item.route || 'direct') === 'direct').length
  return {
    total: targetOptions.value.length,
    direct,
    pivot: targetOptions.value.length - direct
  }
})
const targetSummary = computed(() => tt(
  'translation.targetSummary',
  '{total} 个目标 · {direct} 个直连 · {pivot} 个经英语',
  targetCounts.value
))
const routeChain = computed(() => {
  if (!targetLang.value) return ''
  const source = languageLabel(sourceLang.value)
  const target = languageLabel(targetLang.value)
  return currentVia.value
    ? `${source} → ${languageLabel(currentVia.value)} → ${target}`
    : `${source} → ${target}`
})
const qualityHint = computed(() => currentTarget.value?.qualityStatus === 'degraded'
  ? tt('translation.qualityHint', '质量可能下降，专业术语和语气建议校对。')
  : '')
const chunkPercent = computed(() => {
  const value = chunkProgress.value
  return value && value.total > 0 ? Math.round(value.completed / value.total * 100) : 0
})
const cancelledHint = computed(() => {
  const value = chunkProgress.value
  if (!cancelled.value || !value) return ''
  return tt('translation.cancelledHint', '已取消：完成 {done}/{total} 段，以上为部分译文。', {
    done: value.completed,
    total: value.total
  })
})
const useAsyncTranslation = computed(() => {
  const length = text.value.trim().length
  if (!length || length > ASYNC_MAX_CHARS) return false
  return length > ASYNC_TEXT_THRESHOLD
    || (effectiveMode.value !== 'fast' && mode.value !== 'fast')
})
const asyncStatusLabel = computed(() => {
  const labels: Record<string, string> = {
    QUEUED: tt('translation.jobQueued', '已提交，等待翻译资源'),
    WAITING_GPU: tt('translation.jobWaitingGpu', '等待 GPU 资源'),
    RUNNING: tt('translation.jobRunning', '翻译中'),
    FALLBACK: tt('translation.jobFallback', '已降级翻译'),
    SUCCEEDED: tt('translation.jobSucceeded', '翻译完成'),
    FAILED: tt('translation.jobFailed', '翻译失败'),
    CANCELLED: tt('translation.jobCancelled', '已取消')
  }
  return asyncStatus.value ? labels[asyncStatus.value] || asyncStatus.value : ''
})

const detectionHint = computed(() => {
  if (!sourceAuto.value) return ''
  if (detectingSource.value) return tt('translation.detectingSource', '正在识别源语言…')
  if (detectionError.value) {
    return tt('translation.detectFailed', '自动识别暂不可用，请手动选择源语言。')
  }
  if (detection.value?.reliable && detection.value.language) {
    return tt('translation.detectedSource', '已识别为 {language}',
      { language: languageLabel(detection.value.language) })
  }
  if (detection.value && text.value.trim()) {
    return tt('translation.detectLowConfidence', '无法可靠识别，请手动选择源语言。')
  }
  return ''
})
const canTranslate = computed(() => Boolean(
  text.value.trim() && targetLang.value && currentModeInfo.value && !busy.value))
const canSwap = computed(() => {
  if (!targetLang.value || !sourceLang.value || sourceLang.value === targetLang.value) {
    return false
  }
  const target = languages.value.find((item) => item.code === targetLang.value)
  return Boolean(target?.targets.some((item) => (
    item.target === sourceLang.value
    && (allowPivot.value || (item.route || 'direct') === 'direct')
  )))
})
const translateDisabledReason = computed(() => {
  if (loadingLanguages.value) return tt('translation.loadingLanguages', '正在加载语言列表…')
  if (!text.value.trim()) return tt('translation.inputRequired', '请输入原文')
  if (!targetLang.value || !currentTarget.value) {
    return tt('translation.selectTarget', '请选择目标语言')
  }
  if (!currentModeInfo.value) return tt('translation.modeUnavailable', '该目标暂无可用模式')
  if (busy.value) return tt('translation.translating', '翻译中…')
  return ''
})
const resultRoute = computed<TranslationRoute>(() => result.value?.route || 'direct')
const resultRouteChain = computed(() => {
  if (!result.value) return ''
  const value = result.value
  return value.via
    ? `${languageLabel(value.sourceLang)} → ${languageLabel(value.via)} → ${languageLabel(value.targetLang)}`
    : `${languageLabel(value.sourceLang)} → ${languageLabel(value.targetLang)}`
})
const canSubmitFeedback = computed(() => Boolean(
  result.value && feedbackIssue.value && !feedbackBusy.value))
const resultStale = computed(() => {
  const snapshot = submitted.value
  if (!snapshot || !result.value) return false
  return snapshot.sourceLang !== sourceLang.value
    || snapshot.targetLang !== targetLang.value
    || snapshot.text !== text.value
    || snapshot.mode !== mode.value
    || snapshot.allowPivot !== allowPivot.value
    || snapshot.glossary !== glossaryId.value
})

const sourceGroups = computed(() => GROUP_ORDER.map((group) => ({
  group,
  label: groupLabel(group),
  items: sourceOptions.value.filter((item) => item.group === group)
})).filter((item) => item.items.length))
const targetGroups = computed(() => GROUP_ORDER.map((group) => ({
  group,
  label: groupLabel(group),
  items: targetOptions.value.filter((item) => item.group === group)
})).filter((item) => item.items.length))

const filteredHistory = computed(() => {
  const query = historyQuery.value.trim().toLowerCase()
  return history.value.filter((item) => {
    if (historyLang.value && item.sourceLang !== historyLang.value
      && item.targetLang !== historyLang.value) return false
    if (!query) return true
    return item.sourceText.toLowerCase().includes(query)
      || item.translatedText.toLowerCase().includes(query)
  })
})

onMounted(async () => {
  loadPreferences()
  loadHistory()
  await loadLanguages()
  applyRoutePreset()
  void loadGlossaries()
})

/** 接收 ASR 结果页传来的文本/语言建议；只预填，不自动翻译。 */
function applyRoutePreset(): void {
  const queryText = typeof route.query.text === 'string' ? route.query.text : ''
  if (queryText.trim()) {
    text.value = queryText
    sourceAuto.value = false
  }
  const source = typeof route.query.source === 'string' ? route.query.source : ''
  if (source && languages.value.some((item) => item.code === source)) {
    sourceLang.value = source
  }
  const target = typeof route.query.target === 'string' ? route.query.target : ''
  if (target && targetOptions.value.some((item) => item.target === target)) {
    targetLang.value = target
  }
}

onBeforeUnmount(() => {
  if (detectTimer.value) clearTimeout(detectTimer.value)
  detectSeq.value += 1
  abortController?.abort()
  if (asyncJobId.value) {
    void cancelTranslationJob(asyncJobId.value).catch(() => undefined)
  }
})

watch([sourceLang, targetLang, mode, allowPivot, sourceAuto], savePreferences)
watch(text, scheduleDetection)
watch(sourceAuto, (enabled) => {
  if (enabled) {
    scheduleDetection()
    return
  }
  detectSeq.value += 1
  detection.value = null
  detectionError.value = false
  detectingSource.value = false
})
watch(sourceLang, () => {
  if (!languages.value.length) return
  if (!targetOptions.value.some((item) => item.target === targetLang.value)) {
    targetLang.value = preferredTargetCode()
  }
})
watch(allowPivot, (enabled) => {
  if (!languages.value.length) return
  if (enabled) {
    if (!targetLang.value) targetLang.value = preferredTargetCode()
    return
  }
  const selected = targetOptions.value.find((item) => item.target === targetLang.value)
  if (!selected) targetLang.value = ''
})
watch(availableModes, (modes) => {
  if (mode.value !== 'auto' && !modes.includes(mode.value)) mode.value = 'auto'
}, { immediate: true })

/** 语言显示名：本地化中文名 + 原生名。 */
function languageLabel(code: string): string {
  return LANGUAGE_LABELS[code] || languages.value.find((item) => item.code === code)?.name || code
}

/** 反馈分组标题。 */
function groupLabel(group: string): string {
  if (group === 'common') return tt('translation.groupCommon', '常用')
  if (group === 'asian') return tt('translation.groupAsian', '亚洲')
  if (group === 'southeast_asian') return tt('translation.groupSoutheastAsian', '东南亚')
  if (group === 'south_asian') return tt('translation.groupSouthAsian', '南亚')
  if (group === 'european') return tt('translation.groupEuropean', '欧洲')
  if (group === 'middle_east') return tt('translation.groupMiddleEast', '中东')
  return tt('translation.groupOther', '其他')
}

/** 切换源语言后的目标：优先直连，其次第一个中转目标。 */
function preferredTargetCode(): string {
  const direct = targetOptions.value.find(
    (item) => (item.route || 'direct') === 'direct')
  return (direct || targetOptions.value[0])?.target || ''
}

/** 目标语言选项：直连无后缀，中转明确提示。 */
function targetOptionLabel(item: TranslationTarget): string {
  const label = languageLabel(item.target)
  if ((item.route || 'direct') === 'pivot') {
    return `${label} · ${tt('translation.viaEnglishShort', '经英语')}`
  }
  if (item.qualityStatus === 'degraded') {
    return `${label} · ${tt('translation.qualityDegradedShort', '质量降级')}`
  }
  return label
}

/** 路线显示名。 */
function routeLabel(route?: TranslationRoute): string {
  if (route === 'pivot') return tt('translation.routePivot', '经英语中转')
  if (route === 'identity') return tt('translation.routeIdentity', '无需翻译')
  if (!route) return tt('translation.routeUnknown', '—')
  return tt('translation.routeDirect', '直连')
}

/** 路线语义色：中转是正常能力，不使用警告色。 */
function routeTone(route?: TranslationRoute): 'success' | 'info' | 'neutral' {
  if (route === 'pivot') return 'info'
  if (route === 'direct') return 'success'
  return 'neutral'
}

/** 路线图标。 */
function routeIcon(route?: TranslationRoute): Component {
  if (route === 'pivot') return PhSignpost
  if (route === 'direct') return PhCheckCircle
  return PhMinusCircle
}

/** 术语表显示名。 */
function glossaryLabel(id?: string): string {
  if (!id) return tt('translation.glossaryNone', '未指定')
  return glossaries.value.find((item) => item.id === id)?.name || id
}

/** 模式显示名。 */
function modeLabel(item: TranslationMode): string {
  if (item === 'auto') return tt('translation.modeAuto', '自动')
  if (item === 'fast') return tt('translation.modeFast', '快速')
  if (item === 'high') return tt('translation.modeHigh', '高质量')
  return tt('translation.modeStandard', '标准')
}

/** 历史时间格式化。 */
function historyTime(value: string): string {
  return new Date(value).toLocaleString()
}

/** 加载上次语言、模式和中转偏好。 */
function loadPreferences(): void {
  try {
    const raw = localStorage.getItem(PREFS_KEY)
    if (!raw) return
    const parsed = JSON.parse(raw) as TranslationPreferences
    if (typeof parsed.sourceLang === 'string') sourceLang.value = parsed.sourceLang
    if (typeof parsed.targetLang === 'string') targetLang.value = parsed.targetLang
    if (parsed.mode === 'auto' || parsed.mode === 'fast'
      || parsed.mode === 'standard' || parsed.mode === 'high') {
      mode.value = parsed.mode
    }
    if (typeof parsed.allowPivot === 'boolean') allowPivot.value = parsed.allowPivot
    if (typeof parsed.sourceAuto === 'boolean') sourceAuto.value = parsed.sourceAuto
    if (typeof parsed.glossary === 'string') glossaryId.value = parsed.glossary
  } catch {
    // 偏好损坏时使用默认值，不影响翻译
  }
}

/** 保存语言和模式偏好；失败不阻塞翻译。 */
function savePreferences(): void {
  try {
    localStorage.setItem(PREFS_KEY, JSON.stringify({
      sourceLang: sourceLang.value,
      targetLang: targetLang.value,
      mode: mode.value,
      allowPivot: allowPivot.value,
      sourceAuto: sourceAuto.value,
      glossary: glossaryId.value
    }))
  } catch {
    // localStorage 不可用时忽略
  }
}

/** 手动选择源语言后关闭自动识别，避免下一次输入被覆盖。 */
function onSourceChange(): void {
  sourceAuto.value = false
  detection.value = null
  detectionError.value = false
}

/** 输入变化后延迟识别源语言，避免每次按键都请求后端。 */
function scheduleDetection(): void {
  detectSeq.value += 1
  if (detectTimer.value) {
    clearTimeout(detectTimer.value)
    detectTimer.value = null
  }
  if (!sourceAuto.value || !text.value.trim()) {
    detection.value = null
    detectionError.value = false
    detectingSource.value = false
    return
  }
  detection.value = null
  detectingSource.value = true
  detectTimer.value = setTimeout(() => {
    detectTimer.value = null
    void runDetection()
  }, 500)
}

/** 调用语言检测接口；低置信度不自动切换源语言。 */
async function runDetection(): Promise<void> {
  const value = text.value
  if (!sourceAuto.value || !value.trim()) return
  const seq = ++detectSeq.value
  detectingSource.value = true
  detectionError.value = false
  try {
    const detected = await detectTranslationLanguage(value)
    if (seq !== detectSeq.value || !sourceAuto.value || value !== text.value) return
    detection.value = detected
    if (detected.reliable && detected.language) {
      sourceLang.value = detected.language
    }
  } catch {
    if (seq === detectSeq.value) {
      detection.value = null
      detectionError.value = true
    }
  } finally {
    if (seq === detectSeq.value) detectingSource.value = false
  }
}

/** 加载可选术语表；失败不影响翻译主流程。 */
async function loadGlossaries(): Promise<void> {
  try {
    const data = await listTranslationGlossaries()
    glossaries.value = data.glossaries || []
    if (!glossaries.value.some((item) => item.id === glossaryId.value)) {
      glossaryId.value = data.default || glossaries.value[0]?.id || ''
    }
  } catch {
    glossaries.value = []
  }
}

/** 加载服务启用的语言矩阵。 */
async function loadLanguages(): Promise<void> {
  loadingLanguages.value = true
  try {
    languages.value = await listTranslationLanguages()
    if (!languages.value.some((item) => item.code === sourceLang.value)) {
      sourceLang.value = languages.value[0]?.code || ''
    }
    if (!targetOptions.value.some((item) => item.target === targetLang.value)) {
      targetLang.value = preferredTargetCode()
    }
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    loadingLanguages.value = false
  }
}

/** 按段落/长度切块；排版分隔符不送翻译接口，由前端重新拼接。 */
function splitTranslationChunks(value: string, maxChars = CHUNK_CHARS): TranslationChunk[] {
  const normalized = value.replace(/\r\n?/g, '\n').trim()
  if (!normalized) return []
  const chunks: TranslationChunk[] = []
  const parts = normalized.split(/(\n+)/)
  for (const part of parts) {
    if (!part) continue
    if (/^\n+$/.test(part)) {
      if (chunks.length) chunks[chunks.length - 1].separator += part
      continue
    }
    appendBlock(part)
  }
  return chunks

  function appendBlock(block: string): void {
    let rest = block
    while (rest.length > maxChars) {
      const cut = findCut(rest, maxChars)
      const piece = rest.slice(0, cut).trimEnd()
      rest = rest.slice(cut)
      const leading = rest.match(/^\s+/)?.[0] || ''
      rest = rest.slice(leading.length)
      if (piece) chunks.push({ text: piece, separator: leading })
    }
    if (rest.trim()) chunks.push({ text: rest.trim(), separator: '' })
  }
}

/** 在标点或空格处切块，避免硬切单词。 */
function findCut(value: string, maxChars: number): number {
  const marks = ['。', '！', '？', '；', '.', '!', '?', ';']
  let punctuation = -1
  for (const mark of marks) punctuation = Math.max(punctuation, value.lastIndexOf(mark, maxChars - 1))
  if (punctuation >= Math.floor(maxChars * 0.55)) return punctuation + 1
  const space = value.lastIndexOf(' ', maxChars - 1)
  return space >= Math.floor(maxChars * 0.55) ? space : maxChars
}

/** 聚合分块结果；任一中转/降级都会保留风险标记。 */
function aggregateResult(snapshot: RequestSnapshot,
                         chunks: TranslationChunk[],
                         responses: TranslationResult[],
                         elapsed: number): TranslationResult {
  const translated = responses
    .map((item, index) => item.translatedText + chunks[index].separator)
    .join('')
    .trim()
  const pivot = responses.find((item) => item.route === 'pivot')
  const route: TranslationRoute = pivot ? 'pivot' : 'direct'
  return {
    translatedText: translated,
    sourceLang: snapshot.sourceLang,
    targetLang: snapshot.targetLang,
    engine: [...new Set(responses.map((item) => item.engine))].join(' + '),
    qualityStatus: responses.some((item) => item.qualityStatus === 'degraded')
      ? 'degraded' : 'enabled',
    modeRequested: snapshot.mode,
    modeEffective: responses[0]?.modeEffective || 'standard',
    fallbackUsed: responses.some((item) => item.fallbackUsed),
    charCount: snapshot.text.length,
    processingTimeMs: elapsed,
    route,
    via: pivot?.via || null,
    glossary: snapshot.glossary || responses[0]?.glossary,
    requestId: responses[0]?.requestId,
    fallbackChain: responses.length === 1 ? responses[0].fallbackChain : undefined
  }
}

/** 长文本/标准模式走异步 job；提交后轮询状态，直到终态。 */
async function submitAsync(snapshot: RequestSnapshot): Promise<void> {
  busy.value = true
  error.value = ''
  result.value = null
  partialText.value = ''
  submitted.value = null
  cancelled.value = false
  asyncJobId.value = ''
  asyncStatus.value = 'QUEUED'
  chunkProgress.value = { total: 1, completed: 0 }
  try {
    const created = await createTranslationJob({
      text: snapshot.text,
      sourceLang: snapshot.sourceLang,
      targetLang: snapshot.targetLang,
      mode: snapshot.mode,
      allowFallback: true,
      allowPivot: snapshot.allowPivot,
      glossary: snapshot.glossary || undefined
    }, `translation-${Date.now()}-${Math.random().toString(36).slice(2)}`)
    asyncJobId.value = created.jobId
    while (!cancelled.value && asyncJobId.value) {
      const job = await getTranslationJob(asyncJobId.value)
      asyncStatus.value = job.status
      if (job.status === 'SUCCEEDED') {
        if (job.result) {
          result.value = job.result
          submitted.value = snapshot
          addHistory(snapshot.text, job.result)
          chunkProgress.value = { total: 1, completed: 1 }
        } else {
          error.value = tt('translation.emptyResult', '翻译结果为空，请调整文本后重试。')
        }
        break
      }
      if (job.status === 'FAILED') {
        error.value = job.error?.message || tt('translation.jobFailed', '翻译失败')
        break
      }
      if (job.status === 'CANCELLED') {
        cancelled.value = true
        break
      }
      await new Promise<void>((resolve) => {
        asyncPollTimer = setTimeout(resolve, 1000)
      })
    }
  } catch (e) {
    if (!cancelled.value) error.value = (e as Error).message
  } finally {
    if (asyncPollTimer) {
      clearTimeout(asyncPollTimer)
      asyncPollTimer = null
    }
    busy.value = false
    if (!cancelled.value) chunkProgress.value = null
  }
}

/** 提交翻译；长文本分块顺序请求，支持进度和取消。 */
async function submit(): Promise<void> {
  if (!canTranslate.value) return
  const snapshot: RequestSnapshot = {
    sourceLang: sourceLang.value,
    targetLang: targetLang.value,
    text: text.value,
    mode: mode.value,
    allowPivot: allowPivot.value,
    glossary: glossaryId.value
  }
  if (useAsyncTranslation.value) {
    await submitAsync(snapshot)
    return
  }
  const chunks = splitTranslationChunks(snapshot.text)
  if (!chunks.length) return
  busy.value = true
  error.value = ''
  result.value = null
  partialText.value = ''
  submitted.value = null
  cancelled.value = false
  chunkProgress.value = { total: chunks.length, completed: 0 }
  abortController = new AbortController()
  const controller = abortController
  const started = performance.now()
  const responses: TranslationResult[] = []
  let failure = ''
  try {
    for (const chunk of chunks) {
      if (controller.signal.aborted) break
      const response = await translateText(
        chunk.text,
        snapshot.sourceLang,
        snapshot.targetLang,
        snapshot.mode,
        true,
        snapshot.allowPivot,
        snapshot.glossary,
        controller.signal
      )
      responses.push(response)
      partialText.value = responses
        .map((item, index) => item.translatedText + chunks[index].separator)
        .join('')
        .trim()
      chunkProgress.value = { total: chunks.length, completed: responses.length }
    }
  } catch (e) {
    if (controller.signal.aborted) cancelled.value = true
    else failure = (e as Error).message
  }
  if (responses.length) {
    const elapsed = Math.round(performance.now() - started)
    result.value = aggregateResult(snapshot, chunks, responses, elapsed)
    submitted.value = snapshot
    if (cancelled.value) {
      // 保留已完成部分供查看，但不写入历史
    } else if (failure) {
      error.value = failure
    } else if (!result.value.translatedText) {
      error.value = tt('translation.emptyResult', '翻译结果为空，请调整文本后重试。')
    } else {
      addHistory(snapshot.text, result.value)
    }
  } else if (failure) {
    error.value = failure
  } else if (controller.signal.aborted) {
    cancelled.value = true
  }
  busy.value = false
  abortController = null
  partialText.value = ''
  if (!cancelled.value) chunkProgress.value = null
  if (!result.value && !error.value && !cancelled.value) {
    error.value = tt('translation.emptyResult', '翻译结果为空，请调整文本后重试。')
  }
}

/** 取消当前分块翻译；已完成的块保留为部分译文。 */
function cancelTranslation(): void {
  if (!busy.value) return
  cancelled.value = true
  abortController?.abort()
  if (asyncJobId.value) {
    void cancelTranslationJob(asyncJobId.value).catch(() => undefined)
    asyncJobId.value = ''
  }
}

/** 从 localStorage 加载翻译历史。 */
function loadHistory(): void {
  try {
    const raw = localStorage.getItem(HISTORY_KEY)
    if (!raw) return
    const parsed = JSON.parse(raw) as TranslationHistoryItem[]
    if (Array.isArray(parsed)) history.value = parsed.slice(0, HISTORY_LIMIT)
  } catch {
    history.value = []
  }
}

/** 保存成功翻译；超过上限删除最旧记录。 */
function addHistory(sourceText: string, value: TranslationResult): void {
  const item: TranslationHistoryItem = {
    id: typeof crypto !== 'undefined' && 'randomUUID' in crypto
      ? crypto.randomUUID()
      : `${Date.now()}-${Math.random().toString(16).slice(2)}`,
    createdAt: new Date().toISOString(),
    sourceLang: value.sourceLang,
    targetLang: value.targetLang,
    sourceText,
    translatedText: value.translatedText,
    modeRequested: value.modeRequested,
    modeEffective: value.modeEffective,
    engine: value.engine,
    qualityStatus: value.qualityStatus,
    fallbackUsed: value.fallbackUsed,
    processingTimeMs: value.processingTimeMs,
    route: value.route,
    via: value.via,
    glossary: value.glossary
  }
  history.value = [item, ...history.value].slice(0, HISTORY_LIMIT)
  saveHistory()
}

/** 持久化历史；失败不影响翻译主流程。 */
function saveHistory(): void {
  try {
    localStorage.setItem(HISTORY_KEY, JSON.stringify(history.value))
  } catch {
    // localStorage 满或不可用时丢弃最旧记录再尝试一次
    history.value = history.value.slice(0, Math.max(200, Math.floor(HISTORY_LIMIT / 2)))
    try { localStorage.setItem(HISTORY_KEY, JSON.stringify(history.value)) } catch { /* ignore */ }
  }
}

/** 复用历史参数和原文。 */
function reuseHistory(item: TranslationHistoryItem): void {
  sourceLang.value = item.sourceLang
  targetLang.value = item.targetLang
  text.value = item.sourceText
  mode.value = item.modeRequested
  sourceAuto.value = false
  if (item.glossary && glossaries.value.some((entry) => entry.id === item.glossary)) {
    glossaryId.value = item.glossary
  }
  if (item.route === 'pivot') allowPivot.value = true
  result.value = null
  submitted.value = null
  error.value = ''
  historyOpen.value = false
}

/** 删除单条历史。 */
function removeHistory(id: string): void {
  history.value = history.value.filter((item) => item.id !== id)
  saveHistory()
}

/** 清空全部历史。 */
function clearHistory(): void {
  if (!window.confirm(tt('translation.historyClearConfirm', '确定清空全部翻译历史吗？'))) return
  history.value = []
  saveHistory()
}

/** 交换语言；已有译文时作为新原文。 */
function swap(): void {
  if (!canSwap.value) {
    toast.info(tt('translation.swapUnavailable', '当前服务未启用反向翻译'))
    return
  }
  const previousSource = sourceLang.value
  const previousTarget = targetLang.value
  const previousResult = result.value
  sourceLang.value = previousTarget
  targetLang.value = previousSource
  if (previousResult?.translatedText) {
    text.value = previousResult.translatedText
    result.value = null
    submitted.value = null
  }
  error.value = ''
}

/** 打开反馈弹窗并清空上次选择。 */
function openFeedback(): void {
  feedbackIssue.value = ''
  feedbackNote.value = ''
  feedbackError.value = ''
  feedbackOpen.value = true
}

/** 提交质量反馈；只发送元数据，不发送原文/译文。 */
async function submitFeedback(): Promise<void> {
  const value = result.value
  const issue = feedbackIssue.value
  if (!value || !issue) return
  feedbackBusy.value = true
  feedbackError.value = ''
  try {
    await submitTranslationFeedback({
      requestId: value.requestId,
      sourceLang: value.sourceLang,
      targetLang: value.targetLang,
      route: value.route || 'direct',
      via: value.via,
      modeRequested: value.modeRequested,
      modeEffective: value.modeEffective,
      engine: value.engine,
      qualityStatus: value.qualityStatus,
      fallbackUsed: value.fallbackUsed,
      glossary: value.glossary,
      issue,
      note: feedbackNote.value.trim()
    })
    feedbackOpen.value = false
    feedbackIssue.value = ''
    feedbackNote.value = ''
    toast.success(tt('translation.feedbackSuccess', '已提交反馈，感谢。'))
  } catch (e) {
    feedbackError.value = (e as Error).message
  } finally {
    feedbackBusy.value = false
  }
}

/** 复制译文。 */
async function copyResult(): Promise<void> {
  if (!result.value?.translatedText) return
  const ok = await copyText(result.value.translatedText)
  if (ok) toast.success(tt('translation.copied', '已复制译文'))
  else toast.error(tt('translation.copyFailed', '复制失败'))
}

/** 清空输入和结果。 */
function clear(): void {
  text.value = ''
  result.value = null
  submitted.value = null
  error.value = ''
}
</script>

<template>
  <div class="translation-page">
    <PageHeader :title="tt('translation.title', '翻译')"
      :subtitle="tt('translation.subtitle', '私有化短文本多语种翻译')">
      <template #actions>
        <button class="btn btn--ghost btn--sm" type="button" @click="historyOpen = true">
          <PhClockCounterClockwise :size="15" />
          {{ tt('translation.history', '历史') }} ({{ history.length }})
        </button>
      </template>
    </PageHeader>

    <section class="translation-card">
      <div class="translation-controls">
        <div class="translation-language-row">
          <label class="translation-select" for="translation-source">
            <span>{{ tt('translation.source', '源语言') }}</span>
            <select id="translation-source" v-model="sourceLang" class="input"
              :disabled="loadingLanguages || busy" @change="onSourceChange">
              <optgroup v-for="group in sourceGroups" :key="group.group" :label="group.label">
                <option v-for="item in group.items" :key="item.code" :value="item.code">
                  {{ languageLabel(item.code) }}
                </option>
              </optgroup>
            </select>
          </label>
          <button class="swap-button" type="button"
            :disabled="!canSwap || busy"
            :aria-label="tt('translation.swap', '交换语言')"
            :title="canSwap ? tt('translation.swap', '交换语言')
              : tt('translation.swapUnavailable', '当前服务未启用反向翻译')"
            @click="swap">
            <PhArrowsLeftRight :size="17" />
          </button>
          <label class="translation-select" for="translation-target">
            <span>{{ tt('translation.target', '目标语言') }}</span>
            <select id="translation-target" v-model="targetLang" class="input"
              :disabled="loadingLanguages || busy || !targetOptions.length">
              <option value="" disabled>{{ tt('translation.selectTarget', '请选择目标语言') }}</option>
              <optgroup v-for="group in targetGroups" :key="group.group" :label="group.label">
                <option v-for="item in group.items" :key="item.target" :value="item.target">
                  {{ targetOptionLabel(item) }}
                </option>
              </optgroup>
            </select>
          </label>
          <label class="translation-select translation-select--mode" for="translation-mode">
            <span>{{ tt('translation.mode', '模式') }}</span>
            <select id="translation-mode" v-model="mode" class="input"
              :disabled="loadingLanguages || busy || !targetOptions.length">
              <option v-for="item in modeOptions" :key="item" :value="item">
                {{ modeLabel(item) }}
              </option>
            </select>
          </label>
          <label v-if="glossaries.length" class="translation-select translation-select--glossary"
            for="translation-glossary">
            <span>{{ tt('translation.glossary', '术语表') }}</span>
            <select id="translation-glossary" v-model="glossaryId" class="input"
              :disabled="busy">
              <option v-for="item in glossaries" :key="item.id" :value="item.id">
                {{ item.name }}（{{ item.termCount }}）
              </option>
            </select>
          </label>
        </div>

        <div class="translation-route-row">
          <label class="translation-toggle translation-toggle--auto">
            <input v-model="sourceAuto" type="checkbox" :disabled="busy" />
            <span>{{ tt('translation.autoSource', '自动识别源语言') }}</span>
          </label>
          <label v-if="showPivotToggle" class="translation-toggle translation-toggle--pivot">
            <input v-model="allowPivot" type="checkbox" :disabled="loadingLanguages || busy" />
            <span>{{ tt('translation.allowPivot', '允许经英语中转') }}</span>
          </label>
          <div v-if="currentTarget" class="translation-route" role="status">
            <PhSignpost :size="15" aria-hidden="true" />
            <span class="translation-route__chain">
              {{ tt('translation.route', '路线') }}：{{ routeChain }}
            </span>
            <StatusChip :label="routeLabel(currentRoute)" :tone="routeTone(currentRoute)"
              :icon="routeIcon(currentRoute)" />
            <StatusChip v-if="currentTarget.qualityStatus === 'degraded'"
              :label="tt('translation.qualityDegraded', '质量可能下降')"
              tone="warning" :icon="PhWarning" />
          </div>
          <span v-else-if="!loadingLanguages" class="translation-summary">{{ targetSummary }}</span>
        </div>
        <p v-if="showPivotToggle" class="translation-hint">
          {{ tt('translation.allowPivotHint', '无直连时自动经英语转译，可能影响语气和术语。') }}
        </p>
        <p v-if="showPivotToggle && !allowPivot" class="translation-hint">
          {{ tt('translation.pivotOffHint', '当前仅显示直连方向。') }}
        </p>
        <p v-if="detectionHint" class="translation-hint">{{ detectionHint }}</p>
        <p v-if="!loadingLanguages && !targetOptions.length" class="translation-error">
          {{ allowPivot
            ? tt('translation.noTargetsHint', '当前源语言暂无可用的直连或中转目标。')
            : tt('translation.noDirectTargetsHint', '当前源语言没有直连目标，请开启经英语中转。') }}
        </p>
        <p v-else-if="currentTarget && qualityHint" class="translation-hint">
          {{ qualityHint }}
        </p>
      </div>

      <div class="translation-grid">
        <div class="translation-panel">
          <div class="translation-panel__head">
            <span>{{ tt('translation.input', '原文') }}</span>
            <span>{{ text.length }} / 5000</span>
          </div>
          <textarea id="translation-input" v-model="text" class="input translation-textarea" rows="12"
            maxlength="5000" dir="auto"
            :aria-label="tt('translation.input', '原文')"
            :placeholder="tt('translation.inputPlaceholder', '输入要翻译的文本…')"
            @keydown.ctrl.enter.prevent="submit"
            @keydown.meta.enter.prevent="submit" />
          <div class="translation-actions">
            <button class="btn btn--ghost btn--sm" type="button"
              :disabled="!text && !result" @click="clear">
              <PhTrash :size="14" /> {{ tt('translation.clear', '清空') }}
            </button>
            <button v-if="busy" class="btn btn--ghost btn--sm" type="button"
              @click="cancelTranslation">
              {{ tt('translation.cancel', '取消') }}
            </button>
            <button class="btn btn--primary" type="button"
              :disabled="!canTranslate"
              :title="translateDisabledReason"
              :aria-label="tt('translation.translate', '翻译')"
              @click="submit">
              <PhTranslate :size="15" />
              {{ busy ? tt('translation.translating', '翻译中…') : tt('translation.translate', '翻译') }}
            </button>
          </div>
          <div v-if="busy && asyncJobId" class="translation-progress">
            <span>{{ asyncStatusLabel }}</span>
          </div>
          <div v-else-if="busy && chunkProgress && chunkProgress.total > 1" class="translation-progress">
            <ProgressBar :value="chunkPercent" status="running" :show-label="false" />
            <span>{{ chunkProgress.completed }} / {{ chunkProgress.total }}</span>
          </div>
        </div>

        <div class="translation-panel">
          <div class="translation-panel__head">
            <span>{{ tt('translation.output', '译文') }}</span>
            <button class="translation-copy" type="button"
              :disabled="!result?.translatedText"
              :title="tt('translation.copy', '复制译文')"
              :aria-label="tt('translation.copy', '复制译文')"
              @click="copyResult">
              <PhCopy :size="14" />
            </button>
          </div>
          <div class="translation-result" dir="auto" aria-live="polite"
            :aria-busy="busy">
            <template v-if="busy && partialText">{{ partialText }}</template>
            <span v-else-if="busy" class="translation-placeholder">
              {{ tt('translation.translating', '翻译中…') }}
            </span>
            <template v-else-if="result?.translatedText">{{ result.translatedText }}</template>
            <span v-else class="translation-placeholder">
              {{ tt('translation.outputPlaceholder', '译文会显示在这里') }}
            </span>
          </div>
          <div v-if="result" class="translation-meta">
            <StatusChip :label="routeLabel(resultRoute)" :tone="routeTone(resultRoute)"
              :icon="routeIcon(resultRoute)" />
            <StatusChip v-if="result.qualityStatus === 'degraded'"
              :label="tt('translation.qualityDegraded', '质量可能下降')"
              tone="warning" :icon="PhWarning" />
            <span>{{ modeLabel(result.modeEffective) }}</span>
            <span>{{ result.processingTimeMs }} ms</span>
            <span>{{ tt('translation.charCount', '{count} 字符', { count: result.charCount }) }}</span>
            <button class="translation-details" type="button" @click="detailsOpen = true">
              <PhInfo :size="13" /> {{ tt('translation.details', '详情') }}
            </button>
            <button class="translation-details" type="button" @click="openFeedback">
              <PhFlag :size="13" /> {{ tt('translation.feedback', '反馈问题') }}
            </button>
          </div>
        </div>
      </div>

      <StatusHint v-if="cancelledHint" tone="warning" :message="cancelledHint" />
      <StatusHint v-if="resultStale" tone="warning"
        :message="tt('translation.staleHint', '参数已变化，请重新翻译。')">
        <template #action>
          <button class="btn btn--ghost btn--sm" type="button"
            :disabled="!canTranslate" @click="submit">
            {{ tt('translation.retranslate', '重新翻译') }}
          </button>
        </template>
      </StatusHint>
      <StatusHint v-if="error" tone="danger" :message="error">
        <template #action>
          <button class="btn btn--ghost btn--sm" type="button"
            :disabled="!canTranslate" @click="submit">
            {{ tt('translation.retry', '重试') }}
          </button>
        </template>
      </StatusHint>
      <p v-else class="translation-hint">
        {{ tt('translation.hint', '支持 Ctrl/⌘ + Enter 提交；单次最多 5000 字符。') }}
      </p>
    </section>

    <Modal v-model:visible="detailsOpen" :title="tt('translation.detailsTitle', '翻译详情')" size="md">
      <dl v-if="result" class="translation-details-grid">
        <dt>{{ tt('translation.route', '路线') }}</dt>
        <dd>{{ resultRouteChain }}</dd>
        <dt>{{ tt('translation.glossary', '术语表') }}</dt>
        <dd>{{ glossaryLabel(result.glossary) }}</dd>
        <dt>{{ tt('translation.mode', '模式') }}</dt>
        <dd>{{ modeLabel(result.modeRequested) }} → {{ modeLabel(result.modeEffective) }}</dd>
        <dt>{{ tt('translation.engine', '引擎') }}</dt>
        <dd>{{ result.engine }}</dd>
        <dt>{{ tt('translation.fallbackEngine', '备用引擎') }}</dt>
        <dd>{{ result.fallbackUsed
          ? tt('translation.fallbackYes', '是')
          : tt('translation.fallbackNo', '否') }}</dd>
        <dt>{{ tt('translation.duration', '耗时') }}</dt>
        <dd>{{ result.processingTimeMs }} ms</dd>
        <template v-if="result.requestId">
          <dt>{{ tt('translation.requestId', '请求 ID') }}</dt>
          <dd class="translation-details-grid__mono">{{ result.requestId }}</dd>
        </template>
      </dl>
      <div v-if="result?.fallbackChain?.length" class="translation-chain">
        <h4>{{ tt('translation.fallbackChain', '引擎尝试链路') }}</h4>
        <div v-for="(attempt, index) in result.fallbackChain" :key="index"
          class="translation-chain__item">
          <span>{{ attempt.route }} · {{ attempt.engine }}</span>
          <span>{{ attempt.status }} · {{ attempt.durationMs }} ms</span>
          <span v-if="attempt.errorCode" class="translation-degraded">{{ attempt.errorCode }}</span>
        </div>
      </div>
      <EmptyState v-else-if="!result" :title="tt('translation.outputPlaceholder', '译文会显示在这里')"
        :description="tt('translation.detailsEmpty', '完成一次翻译后可查看路线和引擎详情。')" />
    </Modal>

    <Modal v-model:visible="feedbackOpen" :title="tt('translation.feedbackTitle', '反馈译文问题')" size="md">
      <div class="feedback-form">
        <p class="feedback-intro">
          {{ tt('translation.feedbackIntro', '反馈将用于评测和后续模型验收。') }}
        </p>
        <label class="feedback-field">
          <span>{{ tt('translation.feedbackIssue', '问题类型') }}</span>
          <select v-model="feedbackIssue" class="input">
            <option value="" disabled>{{ tt('translation.feedbackIssuePlaceholder', '请选择问题类型') }}</option>
            <option value="meaning">{{ tt('translation.feedbackMeaning', '语义错误') }}</option>
            <option value="terminology">{{ tt('translation.feedbackTerminology', '术语/专名') }}</option>
            <option value="grammar">{{ tt('translation.feedbackGrammar', '语法/语气') }}</option>
            <option value="format">{{ tt('translation.feedbackFormat', '格式/换行') }}</option>
            <option value="other">{{ tt('translation.feedbackOther', '其他') }}</option>
          </select>
        </label>
        <label class="feedback-field">
          <span>{{ tt('translation.feedbackNote', '补充说明（可选）') }}</span>
          <textarea v-model="feedbackNote" class="input feedback-note" rows="4" maxlength="500"
            :placeholder="tt('translation.feedbackNotePlaceholder', '请勿填写原文或敏感信息…')" />
          <span class="feedback-count">{{ feedbackNote.length }} / 500</span>
        </label>
        <p class="feedback-privacy">
          {{ tt('translation.feedbackPrivacy', '不上传原文/译文；仅记录方向、路线、引擎和问题类型。') }}
        </p>
        <StatusHint v-if="feedbackError" tone="danger" :message="feedbackError" />
      </div>
      <template #footer>
        <button class="btn btn--ghost" type="button" @click="feedbackOpen = false">
          {{ tt('translation.feedbackCancel', '取消') }}
        </button>
        <button class="btn btn--primary" type="button"
          :disabled="!canSubmitFeedback" @click="submitFeedback">
          {{ feedbackBusy
            ? tt('translation.feedbackSubmitting', '提交中…')
            : tt('translation.feedbackSubmit', '提交反馈') }}
        </button>
      </template>
    </Modal>

    <Modal v-model:visible="historyOpen" :title="tt('translation.historyTitle', '翻译历史')" size="xl">
      <div class="history-toolbar">
        <label class="history-search">
          <PhMagnifyingGlass :size="15" />
          <input v-model="historyQuery" class="input"
            :placeholder="tt('translation.historySearch', '搜索原文或译文…')" />
        </label>
        <select v-model="historyLang" class="input history-lang">
          <option value="">{{ tt('translation.historyAllLanguages', '全部语言') }}</option>
          <option v-for="item in languages" :key="item.code" :value="item.code">
            {{ languageLabel(item.code) }}
          </option>
        </select>
        <button class="btn btn--ghost btn--sm" type="button" :disabled="!history.length"
          @click="clearHistory">
          <PhTrash :size="14" /> {{ tt('translation.historyClear', '清空历史') }}
        </button>
      </div>
      <p class="history-note">{{ tt('translation.historyLocalOnly', '历史仅保存在本机浏览器。') }}</p>
      <div v-if="filteredHistory.length" class="history-list">
        <article v-for="item in filteredHistory" :key="item.id" class="history-item">
          <header class="history-item__head">
            <span>{{ historyTime(item.createdAt) }}</span>
            <span>{{ languageLabel(item.sourceLang) }} → {{ languageLabel(item.targetLang) }}</span>
            <StatusChip v-if="item.route" :label="routeLabel(item.route)"
              :tone="routeTone(item.route)" :icon="routeIcon(item.route)" />
            <StatusChip v-if="item.qualityStatus === 'degraded'"
              :label="tt('translation.qualityDegraded', '质量可能下降')"
              tone="warning" :icon="PhWarning" />
            <span v-if="item.fallbackUsed" class="translation-degraded">
              {{ tt('translation.fallbackUsed', '备用引擎') }}
            </span>
            <span>{{ modeLabel(item.modeEffective) }} · {{ item.engine }}</span>
          </header>
          <p class="history-item__source">{{ item.sourceText }}</p>
          <p class="history-item__translated" dir="auto">{{ item.translatedText }}</p>
          <footer class="history-item__actions">
            <span>{{ item.processingTimeMs }} ms</span>
            <button class="btn btn--ghost btn--sm" type="button" @click="reuseHistory(item)">
              {{ tt('translation.historyReuse', '复用') }}
            </button>
            <button class="btn btn--ghost btn--sm" type="button" @click="removeHistory(item.id)">
              {{ tt('translation.historyDelete', '删除') }}
            </button>
          </footer>
        </article>
      </div>
      <EmptyState v-else :title="tt('translation.historyEmpty', '暂无翻译历史')"
        :description="tt('translation.historyEmptyHint', '完成一次翻译后会保存在当前浏览器。')" />
    </Modal>
  </div>
</template>

<style scoped>
.translation-page { display: flex; flex-direction: column; gap: var(--space-4); }
.translation-card { border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-elevated); padding: var(--space-4); display: flex; flex-direction: column; gap: var(--space-3); }
.translation-controls { display: flex; flex-direction: column; gap: var(--space-2); }
.translation-language-row { display: flex; align-items: flex-end; gap: var(--space-2); flex-wrap: wrap; }
.translation-select { display: flex; flex-direction: column; gap: 4px; min-width: 150px; color: var(--text-secondary); font-size: var(--fs-small); }
.translation-select .input { min-width: 150px; }
.translation-select--mode { min-width: 140px; }
.translation-select--glossary { min-width: 180px; }
.swap-button { width: 34px; height: 34px; display: inline-flex; align-items: center; justify-content: center; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-base); color: var(--text-secondary); cursor: pointer; }
.swap-button:hover:not(:disabled) { color: var(--color-primary); border-color: var(--color-primary); }
.swap-button:disabled { opacity: .4; cursor: not-allowed; }
.translation-route-row { display: flex; align-items: center; gap: var(--space-3); flex-wrap: wrap; min-height: 24px; }
.translation-toggle { display: inline-flex; align-items: center; gap: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); cursor: pointer; }
.translation-toggle input { accent-color: var(--color-primary); }
.translation-route { display: inline-flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; color: var(--text-secondary); font-size: var(--fs-small); }
.translation-route > svg { color: var(--color-info, var(--color-primary)); flex: none; }
.translation-route__chain { white-space: nowrap; }
.translation-summary { color: var(--text-tertiary); font-size: var(--fs-caption); }
.translation-hint { margin: 0; color: var(--text-tertiary); font-size: var(--fs-caption); }
.translation-error { margin: 0; color: var(--color-danger); font-size: var(--fs-small); }
.translation-degraded { color: var(--color-warning); font-size: var(--fs-caption); }
.translation-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: var(--space-3); }
.translation-panel { min-width: 0; display: flex; flex-direction: column; gap: var(--space-2); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-base); }
.translation-panel__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.translation-panel__head > span:last-child { color: var(--text-tertiary); font-size: var(--fs-caption); }
.translation-textarea { min-height: 260px; resize: vertical; line-height: 1.6; }
.translation-result { min-height: 260px; max-height: 460px; overflow-y: auto; padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.6; }
.translation-placeholder { color: var(--text-tertiary); }
.translation-actions { display: flex; align-items: center; justify-content: flex-end; gap: var(--space-2); }
.translation-progress { display: flex; align-items: center; gap: var(--space-2); color: var(--text-tertiary); font-size: var(--fs-caption); }
.translation-progress :deep(.progress) { flex: 1; }
.translation-copy { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border: 0; border-radius: var(--radius-sm); background: transparent; color: var(--text-tertiary); cursor: pointer; }
.translation-copy:hover:not(:disabled) { color: var(--color-primary); background: var(--bg-hover); }
.translation-copy:disabled { opacity: .35; cursor: not-allowed; }
.translation-meta { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; color: var(--text-tertiary); font-size: var(--fs-caption); }
.translation-meta > span { display: inline-flex; align-items: center; gap: 3px; }
.translation-details { display: inline-flex; align-items: center; gap: 3px; border: 0; background: transparent; color: var(--color-primary); cursor: pointer; font-size: var(--fs-caption); }
.translation-details:hover { text-decoration: underline; }
.translation-details-grid { display: grid; grid-template-columns: max-content 1fr; gap: var(--space-2) var(--space-4); margin: 0; }
.translation-details-grid dt { color: var(--text-tertiary); font-size: var(--fs-small); }
.translation-details-grid dd { margin: 0; color: var(--text-primary); font-size: var(--fs-small); overflow-wrap: anywhere; }
.translation-details-grid__mono { font-family: var(--font-mono); font-size: var(--fs-caption) !important; }
.translation-chain { margin-top: var(--space-4); }
.translation-chain h4 { margin: 0 0 var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.translation-chain__item { display: flex; gap: var(--space-3); flex-wrap: wrap; padding: var(--space-2) 0; border-top: 1px solid var(--border); color: var(--text-secondary); font-size: var(--fs-caption); }
.feedback-form { display: flex; flex-direction: column; gap: var(--space-3); }
.feedback-intro { margin: 0; color: var(--text-secondary); font-size: var(--fs-small); }
.feedback-field { display: flex; flex-direction: column; gap: 4px; color: var(--text-secondary); font-size: var(--fs-small); }
.feedback-note { min-height: 96px; resize: vertical; }
.feedback-count { align-self: flex-end; color: var(--text-tertiary); font-size: var(--fs-caption); }
.feedback-privacy { margin: 0; color: var(--text-tertiary); font-size: var(--fs-caption); }
.history-toolbar { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; margin-bottom: var(--space-2); }
.history-search { display: flex; align-items: center; gap: 6px; flex: 1; min-width: 220px; color: var(--text-tertiary); }
.history-search .input { flex: 1; }
.history-lang { max-width: 200px; }
.history-note { margin: 0 0 var(--space-3); color: var(--text-tertiary); font-size: var(--fs-caption); }
.history-list { display: flex; flex-direction: column; gap: var(--space-2); max-height: 60vh; overflow-y: auto; }
.history-item { border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-3); background: var(--bg-base); }
.history-item__head { display: flex; gap: var(--space-3); flex-wrap: wrap; align-items: center; color: var(--text-tertiary); font-size: var(--fs-caption); }
.history-item__source { margin: var(--space-2) 0 4px; color: var(--text-secondary); font-size: var(--fs-small); white-space: pre-wrap; overflow-wrap: anywhere; }
.history-item__translated { margin: 0; color: var(--text-primary); white-space: pre-wrap; overflow-wrap: anywhere; }
.history-item__actions { display: flex; align-items: center; justify-content: flex-end; gap: var(--space-2); margin-top: var(--space-2); color: var(--text-tertiary); font-size: var(--fs-caption); }
@media (max-width: 900px) {
  .translation-grid { grid-template-columns: 1fr; }
  .translation-textarea, .translation-result { min-height: 180px; }
  .translation-language-row { display: grid; grid-template-columns: 1fr; }
  .translation-select, .translation-select .input, .translation-select--mode { width: 100%; }
  .swap-button { justify-self: center; }
  .translation-route-row { align-items: flex-start; }
  .translation-route__chain { white-space: normal; overflow-wrap: anywhere; }
}
</style>
