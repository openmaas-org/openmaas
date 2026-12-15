<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import {
  PhCheck, PhCheckCircle, PhDownloadSimple, PhFloppyDisk, PhLightning,
  PhPaperPlaneTilt, PhShieldCheck, PhSparkle, PhUploadSimple, PhX, PhXCircle
} from '@phosphor-icons/vue'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import ModelCardLicenseControl from '@/components/artifacts/ModelCardLicenseControl.vue'
import { FormDialog } from '@/components/common'
import {
  approvePublicModelCard, diffPublicCardVersions, draftPublicModelCard, emptyPublicCard,
  exportPublicModelCard, fastPublishPublicModelCard, getPublicModelCard, getPublicationLane,
  listPublicCardVersions, listPublicationPlatforms,
  parsePublicCard, preflightPublicModelCard, publishPublicModelCard, rejectPublicModelCard,
  rollbackPublicCard, savePublicModelCard, submitPublicModelCard,
  type PublicCardDiffItem, type PublicCardVersion, type PublicExportResult,
  type PublicModelCard, type PublicModelCardResult, type PublicPreflightResult,
  type PublicationLane, type PublicationPlatform
} from '@/api/publicModelCards'

const props = defineProps<{ visible: boolean; artifactId: string; artifactStage?: string }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'exported', target: string): void }>()
const toast = useToast()

const LANGUAGE_OPTIONS = [
  { code: 'zh', label: '中文' }, { code: 'en', label: 'English' },
  { code: 'ja', label: '日本語' }, { code: 'ko', label: '한국어' },
  { code: 'yue', label: '粤语' }, { code: 'fr', label: 'Français' },
  { code: 'de', label: 'Deutsch' }, { code: 'es', label: 'Español' },
  { code: 'pt', label: 'Português' }, { code: 'ru', label: 'Русский' },
  { code: 'ar', label: 'العربية' }, { code: 'it', label: 'Italiano' },
  { code: 'nl', label: 'Nederlands' }, { code: 'pl', label: 'Polski' },
  { code: 'tr', label: 'Türkçe' }, { code: 'th', label: 'ไทย' },
  { code: 'vi', label: 'Tiếng Việt' }, { code: 'id', label: 'Bahasa Indonesia' },
  { code: 'hi', label: 'हिन्दी' }, { code: 'bn', label: 'বাংলা' },
  { code: 'fa', label: 'فارسی' }, { code: 'he', label: 'עברית' },
  { code: 'sv', label: 'Svenska' }, { code: 'da', label: 'Dansk' },
  { code: 'fi', label: 'Suomi' }, { code: 'no', label: 'Norsk' },
  { code: 'cs', label: 'Čeština' }, { code: 'sk', label: 'Slovenčina' },
  { code: 'hu', label: 'Magyar' }, { code: 'ro', label: 'Română' },
  { code: 'uk', label: 'Українська' }, { code: 'el', label: 'Ελληνικά' },
  { code: 'bg', label: 'Български' }, { code: 'hr', label: 'Hrvatski' },
  { code: 'sr', label: 'Српски' }, { code: 'sl', label: 'Slovenščina' },
  { code: 'lt', label: 'Lietuvių' }, { code: 'lv', label: 'Latviešu' },
  { code: 'et', label: 'Eesti' }, { code: 'ca', label: 'Català' },
  { code: 'eu', label: 'Euskara' }, { code: 'gl', label: 'Galego' },
  { code: 'af', label: 'Afrikaans' }, { code: 'sw', label: 'Kiswahili' },
  { code: 'ta', label: 'தமிழ்' }, { code: 'te', label: 'తెలుగు' },
  { code: 'ml', label: 'മലയാളം' }, { code: 'ur', label: 'اردو' }
]

const loading = ref(false)
const saving = ref(false)
const checking = ref(false)
const exporting = ref(false)
const card = ref<PublicModelCard>(emptyPublicCard())
const status = ref('draft')
const target = ref<'huggingface' | 'modelscope'>('huggingface')
const tagsText = ref('')
const languageSearch = ref('')
const customLanguage = ref('')
const customLanguages = ref<Array<{ code: string; label: string }>>([])
const versionBump = ref<'patch' | 'minor' | 'major'>('patch')
const preflight = ref<PublicPreflightResult | null>(null)
const acknowledgeWarnings = ref(false)
const exportResult = ref<PublicExportResult | null>(null)
const meta = ref<Partial<PublicModelCardResult>>({})
const reviewNote = ref('')
const versions = ref<PublicCardVersion[]>([])
const diffItems = ref<PublicCardDiffItem[]>([])
const lane = ref<PublicationLane | null>(null)
const platforms = ref<PublicationPlatform[]>([
  { code: 'huggingface', label: 'Hugging Face', modelIndex: true },
  { code: 'modelscope', label: 'ModelScope', modelIndex: false }
])
const dirty = ref(false)
const fastAttestation = ref(false)
const fastPublishing = ref(false)
let suppressDirty = false

const visibleWarnings = computed(() => preflight.value?.warnCount ?? 0)
const languageOptions = computed(() => [...LANGUAGE_OPTIONS, ...customLanguages.value])
const filteredLanguages = computed(() => {
  const keyword = languageSearch.value.trim().toLowerCase()
  if (!keyword) return languageOptions.value
  return languageOptions.value.filter((item) =>
    item.code.toLowerCase().includes(keyword) || item.label.toLowerCase().includes(keyword))
})
const editable = computed(() => ['draft', 'rejected', 'approved', 'exported'].includes(status.value))
const canSubmit = computed(() =>
  ['draft', 'rejected'].includes(status.value)
  && Boolean(preflight.value?.ready)
  && (visibleWarnings.value === 0 || acknowledgeWarnings.value)
  && !dirty.value
)
const canExport = computed(() =>
  props.artifactStage === 'PROD'
  && ['approved', 'exported'].includes(status.value)
  && Boolean(preflight.value?.ready)
  && (visibleWarnings.value === 0 || acknowledgeWarnings.value)
  && !dirty.value
)

/** 状态中文标签。 */
function statusLabel(value: string): string {
  const map: Record<string, string> = {
    draft: tt('publicCard.statusDraft', '草稿'),
    pending_approval: tt('publicCard.statusPending', '待审批'),
    approved: tt('publicCard.statusApproved', '已批准'),
    rejected: tt('publicCard.statusRejected', '已驳回'),
    exported: tt('publicCard.statusExported', '已导出'),
    published: tt('publicCard.statusPublished', '已发布')
  }
  return map[value] ?? value
}

watch([card, tagsText], () => {
  if (!suppressDirty) dirty.value = true
}, { deep: true })

/** 逗号/顿号/空格分隔转数组。 */
function splitList(text: string): string[] {
  return text.split(/[,，、\s]+/).map((item) => item.trim()).filter(Boolean)
}

/** 同步标签文本到数组。 */
function syncLists(): void {
  card.value.tags = splitList(tagsText.value)
}

/** 切换语言多选。 */
function toggleLanguage(code: string): void {
  const current = card.value.languages || []
  card.value.languages = current.includes(code)
    ? current.filter((item) => item !== code)
    : [...current, code]
}

/** 添加自定义 BCP-47 语言代码。 */
function addCustomLanguage(): void {
  const code = customLanguage.value.trim()
  if (!/^[a-z]{2,3}(-[A-Za-z0-9]{2,8})*$/.test(code)) {
    toast.error(tt('publicCard.languageInvalid', '请输入合法语言代码，如 pt-BR'))
    return
  }
  if (!languageOptions.value.some((item) => item.code === code)) {
    customLanguages.value.push({ code, label: code })
  }
  if (!card.value.languages.includes(code)) card.value.languages.push(code)
  customLanguage.value = ''
  languageSearch.value = ''
}

/** 按语义版本升级公开版本。 */
function bumpPublicVersion(): void {
  const raw = (card.value.publicVersion || 'v1.0.0').replace(/^v/i, '')
  const parts = raw.split('.').map((item) => Number.parseInt(item, 10) || 0)
  const major = parts[0] || 1
  const minor = parts[1] || 0
  const patch = parts[2] || 0
  if (versionBump.value === 'major') card.value.publicVersion = `v${major + 1}.0.0`
  else if (versionBump.value === 'minor') card.value.publicVersion = `v${major}.${minor + 1}.0`
  else card.value.publicVersion = `v${major}.${minor}.${patch + 1}`
}

/** 版本历史中的公开发布版本。 */
function versionRelease(version: PublicCardVersion): string {
  try {
    return (JSON.parse(version.publicCardJson) as PublicModelCard).publicVersion || '—'
  } catch {
    return '—'
  }
}

/** 从响应恢复表单。 */
function applyResult(result: PublicModelCardResult, resetCheck = true): void {
  suppressDirty = true
  card.value = parsePublicCard(result.publicCardJson)
  status.value = result.publicationStatus
  meta.value = result
  reviewNote.value = result.reviewNote || ''
  tagsText.value = card.value.tags.join(', ')
  for (const code of card.value.languages || []) {
    if (!LANGUAGE_OPTIONS.some((item) => item.code === code)
        && !customLanguages.value.some((item) => item.code === code)) {
      customLanguages.value.push({ code, label: code })
    }
  }
  if (resetCheck) {
    preflight.value = null
    exportResult.value = null
    acknowledgeWarnings.value = false
  }
  diffItems.value = []
  void nextTick(() => {
    dirty.value = false
    suppressDirty = false
  })
}

/** 加载版本与平台模板。 */
async function loadMetaLists(): Promise<void> {
  try {
    versions.value = await listPublicCardVersions(props.artifactId)
  } catch {
    versions.value = []
  }
  try {
    const rows = await listPublicationPlatforms()
    if (rows.length) platforms.value = rows
  } catch {
    // 使用内置平台列表
  }
}

async function load(): Promise<void> {
  loading.value = true
  try {
    const [result, laneResult] = await Promise.all([
      getPublicModelCard(props.artifactId),
      getPublicationLane(props.artifactId).catch(() => null)
    ])
    lane.value = laneResult
    applyResult(result)
    await loadMetaLists()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

watch(() => props.visible, (visible) => {
  if (visible) void load()
})

/** 保存公开卡；silent=true 用于预检/导出前落盘。 */
async function persist(silent: boolean): Promise<boolean> {
  syncLists()
  saving.value = !silent
  try {
    const result = await savePublicModelCard(props.artifactId, card.value)
    applyResult(result)
    await loadMetaLists()
    if (!silent) toast.success(tt('publicCard.saved', '公开卡已保存'))
    return true
  } catch (e) {
    toast.error((e as Error).message)
    return false
  } finally {
    saving.value = false
  }
}

/** 从内部卡生成公开草稿。 */
async function generateDraft(): Promise<void> {
  loading.value = true
  try {
    const result = await draftPublicModelCard(props.artifactId)
    applyResult(result)
    status.value = 'draft'
    toast.success(tt('publicCard.draftReady', '已生成公开草稿，请按实际业务补全'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 保存并执行公开预检。 */
async function runPreflight(): Promise<void> {
  if (dirty.value) {
    toast.error(tt('publicCard.saveFirst', '请先保存公开卡，再执行预检'))
    return
  }
  checking.value = true
  try {
    preflight.value = await preflightPublicModelCard(props.artifactId)
    acknowledgeWarnings.value = false
    if (!preflight.value.ready) {
      toast.error(tt('publicCard.preflightFailed', '公开预检未通过，请修正失败项'))
    } else if (preflight.value.warnCount > 0) {
      toast.info(tt('publicCard.preflightWarn', '公开预检通过，但存在需确认的警告项'))
    } else {
      toast.success(tt('publicCard.preflightPassed', '公开预检通过'))
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    checking.value = false
  }
}

/** 导出公开包并记录快照。 */
async function runExport(): Promise<void> {
  if (dirty.value) {
    toast.error(tt('publicCard.saveFirst', '请先保存公开卡，再执行预检'))
    return
  }
  if (!preflight.value?.ready) {
    toast.error(tt('publicCard.preflightFailed', '公开预检未通过，请修正失败项'))
    return
  }
  if (visibleWarnings.value > 0 && !acknowledgeWarnings.value) {
    toast.error(tt('publicCard.confirmWarnings', '请先确认预检警告项'))
    return
  }
  exporting.value = true
  try {
    exportResult.value = await exportPublicModelCard(
      props.artifactId, target.value, acknowledgeWarnings.value
    )
    status.value = 'exported'
    toast.success(tt('publicCard.exported', '公开包已导出，快照已记录'))
    emit('exported', target.value)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    exporting.value = false
  }
}

/** 快速通道：自动审批并导出。 */
async function runFastPublish(): Promise<void> {
  if (!lane.value?.eligible || !fastAttestation.value) {
    toast.error(tt('publicCard.fastAttestRequired', '请先确认未使用内部数据/未包含内部信息'))
    return
  }
  syncLists()
  fastPublishing.value = true
  try {
    const result = await fastPublishPublicModelCard(
      props.artifactId, card.value, target.value, true)
    status.value = result.status
    if (result.needsApproval) {
      toast.info(result.message)
      await load()
    } else {
      exportResult.value = result.export || null
      toast.success(tt('publicCard.fastPublished', '快速发布完成，公开包已导出'))
      await loadMetaLists()
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    fastPublishing.value = false
  }
}

/** 提交审批。 */
async function runSubmit(): Promise<void> {
  if (!preflight.value?.ready) {
    toast.error(tt('publicCard.preflightFirst', '请先执行公开预检'))
    return
  }
  saving.value = true
  try {
    applyResult(await submitPublicModelCard(props.artifactId, acknowledgeWarnings.value), false)
    toast.success(tt('publicCard.submitted', '已提交审批'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

/** 审批通过。 */
async function runApprove(): Promise<void> {
  saving.value = true
  try {
    applyResult(await approvePublicModelCard(props.artifactId, reviewNote.value), false)
    toast.success(tt('publicCard.approved', '公开卡已批准'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

/** 驳回。 */
async function runReject(): Promise<void> {
  saving.value = true
  try {
    applyResult(await rejectPublicModelCard(props.artifactId, reviewNote.value), false)
    toast.success(tt('publicCard.rejected', '公开卡已驳回'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

/** 标记已发布。 */
async function runPublish(): Promise<void> {
  exporting.value = true
  try {
    applyResult(await publishPublicModelCard(props.artifactId), false)
    toast.success(tt('publicCard.published', '已标记为发布'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    exporting.value = false
  }
}

/** 对比最近两个版本。 */
async function runDiff(): Promise<void> {
  try {
    diffItems.value = await diffPublicCardVersions(props.artifactId)
    if (!diffItems.value.length) toast.info(tt('publicCard.noDiff', '最近两个版本无差异'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 回滚到指定版本。 */
async function runRollback(version: number): Promise<void> {
  if (!window.confirm(tt('publicCard.rollbackConfirm', '确定回滚到版本 v{version}？回滚后需重新审批。', { version }))) return
  saving.value = true
  try {
    applyResult(await rollbackPublicCard(props.artifactId, version))
    await loadMetaLists()
    toast.success(tt('publicCard.rolledBack', '已回滚到 v{version}', { version }))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

/** 复制 README。 */
async function copyReadme(): Promise<void> {
  if (!exportResult.value) return
  try {
    await navigator.clipboard.writeText(exportResult.value.readme)
    toast.success(tt('publicCard.copied', 'README 已复制'))
  } catch {
    toast.error(tt('publicCard.copyFailed', '复制失败，请手动选择'))
  }
}

/** 下载 README。 */
function downloadReadme(): void {
  if (!exportResult.value) return
  const blob = new Blob([exportResult.value.readme], { type: 'text/markdown;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `README-${exportResult.value.target}.md`
  link.click()
  URL.revokeObjectURL(url)
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('publicCard.title', '公开发布')" :busy="saving" width="1080px" @close="emit('close')">
          <template #header-extra>
            <span class="public-status">{{ statusLabel(status) }} · v{{ meta.version || 0 }}</span>
          </template>

          <div class="dialog__body public-grid">
            <section class="public-form">
              <div v-if="lane" class="lane-banner" :class="{ 'is-fast': lane.eligible }">
                <strong>
                  {{ lane.eligible ? tt('publicCard.fastLane', '快速通道') : tt('publicCard.standardLane', '标准发布通道') }}
                </strong>
                <span v-if="lane.eligible">
                  {{ tt('publicCard.fastLaneHint', '公开基座衍生的非训练型压缩：草稿会自动带出基座、许可、压缩参数与评测摘要。') }}
                </span>
                <span v-else>
                  {{ tt('publicCard.standardLaneHint', '需完整公开卡与审批。原因：') }}{{ lane.reasons.join('；') }}
                </span>
                <span v-if="lane.eligible" class="muted">
                  {{ lane.baseModel }} · {{ lane.method }} {{ lane.precision }} · {{ lane.baseModelLicense }}
                </span>
                <span v-if="lane.eligible && lane.lineage?.length" class="muted">
                  {{ lane.lineage.join(' → ') }}
                </span>
                <span v-for="warning in lane.warnings" :key="warning" class="lane-warning">
                  {{ warning }}
                </span>
                <div v-if="lane.eligible" class="fast-actions">
                  <label class="checkbox">
                    <input v-model="fastAttestation" type="checkbox" />
                    <span>{{ tt('publicCard.fastAttest', '我确认未使用内部数据、未包含内部信息，并已确认基座许可允许衍生发布') }}</span>
                  </label>
                </div>
              </div>

              <p v-if="dirty" class="public-warning">
                {{ tt('publicCard.dirty', '有未保存修改；保存后需要重新提交审批。') }}
              </p>
              <label v-if="status === 'pending_approval'" class="field">
                <span class="field__label">{{ tt('publicCard.reviewNote', '审批意见') }}</span>
                <input v-model="reviewNote" class="field__control" :placeholder="tt('publicCard.reviewPlaceholder', '可选：审批说明或驳回原因')" />
              </label>

              <p v-if="artifactStage !== 'PROD'" class="public-warning">
                {{ tt('publicCard.prodOnly', '仅 PROD 制品可导出公开包。') }}
              </p>
              <p class="field__hint">
                {{ tt('publicCard.hint', '公开卡是内部卡的去敏投影；请逐项确认许可证、基座归属和公开联系人。') }}
              </p>

              <div class="form-grid">
                <label class="field">
                  <span class="field__label">{{ tt('publicCard.publicName', '公开模型名称') }} *</span>
                  <input v-model="card.publicName" class="field__control" />
                </label>
                <div class="field">
                  <span class="field__label">{{ tt('publicCard.publicVersion', '公开版本') }}</span>
                  <div class="version-row">
                    <input v-model="card.publicVersion" class="field__control" placeholder="v1.0.0" />
                    <select v-model="versionBump" class="field__control version-select">
                      <option value="patch">{{ tt('publicCard.bumpPatch', '补丁') }}</option>
                      <option value="minor">{{ tt('publicCard.bumpMinor', '次版本') }}</option>
                      <option value="major">{{ tt('publicCard.bumpMajor', '主版本') }}</option>
                    </select>
                    <button class="btn btn--small" type="button" @click="bumpPublicVersion">{{ tt('publicCard.bumpApply', '升级') }}</button>
                  </div>
                  <span class="field__hint">{{ tt('publicCard.versionHint', '卡片版本用于编辑历史；公开发布版本建议使用语义版本。') }}</span>
                </div>
                <label class="field field--full">
                  <span class="field__label">{{ tt('publicCard.license', '公开许可证') }} *</span>
                  <ModelCardLicenseControl v-model="card.license" />
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('publicCard.baseModel', '基座模型仓库 ID') }} *</span>
                  <input v-model="card.baseModel" class="field__control" placeholder="Qwen/Qwen2.5-7B-Instruct" />
                </label>
                <div class="field">
                  <span class="field__label">{{ tt('publicCard.baseModelLicense', '基座模型许可证') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <ModelCardLicenseControl v-model="card.baseModelLicense" public-only test-id="base-model-license" />
                  <button class="link field__inline-action" type="button"
                    @click="card.baseModelLicense = card.license">{{ tt('publicCard.baseLicenseSame', '与公开许可证相同') }}</button>
                </div>
                <div class="field field--full">
                  <span class="field__label">{{ tt('publicCard.languages', '语言') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <div class="language-chips">
                    <button v-for="language in filteredLanguages" :key="language.code" type="button"
                      class="language-chip" :class="{ 'is-active': card.languages.includes(language.code) }"
                      @click="toggleLanguage(language.code)">
                      <PhCheck v-if="card.languages.includes(language.code)" :size="12" weight="bold" />
                      {{ language.label }} <span class="language-code">{{ language.code }}</span>
                    </button>
                  </div>
                  <span class="field__hint">{{ tt('publicCard.languagesHint', '可多选；支持自定义 BCP-47 语言代码。') }}</span>
                  <div class="language-tools">
                    <input v-model="languageSearch" class="field__control" :placeholder="tt('publicCard.languageSearch', '搜索语言…')" />
                    <input v-model="customLanguage" class="field__control" :placeholder="tt('publicCard.languageCustomPlaceholder', '自定义代码，如 pt-BR')" />
                    <button class="btn btn--small" type="button" @click="addCustomLanguage">{{ tt('publicCard.languageAdd', '添加') }}</button>
                  </div>
                </div>
                <label class="field">
                  <span class="field__label">{{ tt('publicCard.tags', '标签') }}</span>
                  <input v-model="tagsText" class="field__control" placeholder="finance, qa" />
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('publicCard.taskType', '任务类型') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <input v-model="card.taskType" class="field__control" placeholder="text-generation" />
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('publicCard.pipelineTag', 'Pipeline Tag') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <input v-model="card.pipelineTag" class="field__control" placeholder="text-generation" />
                </label>
                <label class="field field--full">
                  <span class="field__label">{{ tt('publicCard.intendedUse', '预期用途') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <textarea v-model="card.intendedUse" class="field__control" rows="2" />
                </label>
                <label class="field field--full">
                  <span class="field__label">{{ tt('publicCard.outOfScope', '不适用范围') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <textarea v-model="card.outOfScope" class="field__control" rows="2" />
                </label>
                <label class="field field--full">
                  <span class="field__label">{{ tt('publicCard.trainingDataSummary', '训练数据摘要') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <textarea v-model="card.trainingDataSummary" class="field__control" rows="2" />
                </label>
                <label class="field field--full">
                  <span class="field__label">{{ tt('publicCard.limitations', '限制与风险') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <textarea v-model="card.limitations" class="field__control" rows="2" />
                </label>
                <label class="field field--full">
                  <span class="field__label">{{ tt('publicCard.ethical', '伦理与合规说明') }}</span>
                  <textarea v-model="card.ethicalConsiderations" class="field__control" rows="2" />
                </label>
                <label class="field field--full">
                  <span class="field__label">{{ tt('publicCard.evaluationSummary', '评测摘要') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <textarea v-model="card.evaluationSummary" class="field__control" rows="2" />
                </label>
                <label class="field field--full">
                  <span class="field__label">{{ tt('publicCard.citation', '引用方式') }}</span>
                  <input v-model="card.citation" class="field__control" />
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('publicCard.publicContact', '公开联系人') }} <em class="optional">{{ tt('publicCard.recommended', '推荐') }}</em></span>
                  <input v-model="card.publicContact" class="field__control" placeholder="ml-platform@company.com" />
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('publicCard.accessType', '访问类型') }}</span>
                  <select v-model="card.accessType" class="field__control">
                    <option value="open">{{ tt('publicCard.open', '公开') }}</option>
                    <option value="gated">{{ tt('publicCard.gated', '需申请/gated') }}</option>
                  </select>
                </label>
                <label class="checkbox field--full">
                  <input v-model="card.commercialUse" type="checkbox" />
                  <span>{{ tt('publicCard.commercialUse', '允许商业使用') }}</span>
                </label>
              </div>
            </section>

            <aside class="public-rail">
              <div class="rail-head">
                <strong>{{ tt('publicCard.preflight', '公开预检') }}</strong>
              </div>
              <p v-if="!preflight" class="field__hint">{{ tt('publicCard.preflightHint', '先保存公开卡，再执行预检；失败项会阻止提交和导出。') }}</p>
              <ul v-else class="checks">
                <li v-for="check in preflight.checks" :key="check.code + check.message" :class="`is-${check.status.toLowerCase()}`">
                  <span class="check-status">{{ check.status }}</span>
                  <span>{{ check.message }}</span>
                </li>
              </ul>

              <div class="review-meta">
                <p v-if="meta.submittedBy">{{ tt('publicCard.submittedMeta', '提交：{actor}', { actor: meta.submittedBy }) }}</p>
                <p v-if="meta.reviewedBy">{{ tt('publicCard.reviewedMeta', '审批：{actor}', { actor: meta.reviewedBy }) }}<span v-if="meta.reviewNote"> · {{ meta.reviewNote }}</span></p>
                <p v-if="meta.publishedAt">{{ tt('publicCard.publishedMeta', '发布时间：{time}', { time: meta.publishedAt }) }}</p>
              </div>

              <div class="export-box">
                <label class="field">
                  <span class="field__label">{{ tt('publicCard.target', '导出目标') }}</span>
                  <select v-model="target" class="field__control">
                    <option v-for="platform in platforms" :key="platform.code" :value="platform.code">{{ platform.label }}</option>
                  </select>
                </label>
                <label v-if="visibleWarnings > 0" class="checkbox">
                  <input v-model="acknowledgeWarnings" type="checkbox" />
                  <span>{{ tt('publicCard.ackWarnings', '我已确认预检警告项') }}</span>
                </label>
              </div>

              <div class="version-box">
                <div class="rail-head">
                  <strong>{{ tt('publicCard.versions', '版本历史') }}</strong>
                  <button class="link" type="button" :disabled="versions.length < 2" @click="runDiff">
                    {{ tt('publicCard.diff', '对比最近版本') }}
                  </button>
                </div>
                <ul class="version-list">
                  <li v-for="version in versions" :key="version.versionNo">
                    <span>卡片 v{{ version.versionNo }} · 发布 {{ versionRelease(version) }} · {{ statusLabel(version.status) }}</span>
                    <span class="muted">{{ version.actor || 'system' }}</span>
                    <button v-if="editable" class="link" type="button" @click="runRollback(version.versionNo)">
                      {{ tt('publicCard.rollback', '回滚') }}
                    </button>
                  </li>
                </ul>
                <ul v-if="diffItems.length" class="diff-list">
                  <li v-for="item in diffItems" :key="item.field">
                    <strong>{{ item.field }}</strong>
                    <span class="muted">{{ item.before || '—' }} → {{ item.after || '—' }}</span>
                  </li>
                </ul>
              </div>

              <div v-if="exportResult" class="export-result">
                <div class="rail-head">
                  <strong>README.md</strong>
                  <div class="export-actions">
                    <button class="link" type="button" @click="copyReadme">{{ tt('publicCard.copy', '复制') }}</button>
                    <button class="link" type="button" @click="downloadReadme">{{ tt('publicCard.download', '下载') }}</button>
                  </div>
                </div>
                <pre class="readme">{{ exportResult.readme }}</pre>
              </div>
            </aside>
          </div>

          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">
              <PhX :size="14" />{{ tt('common.close', '关闭') }}
            </button>
            <button v-if="editable" type="button" class="btn btn--ghost" :disabled="loading" @click="generateDraft">
              <PhSparkle :size="14" />{{ lane?.eligible ? tt('publicCard.generateFastDraft', '生成快速公开卡') : tt('publicCard.generateDraft', '从内部卡生成草稿') }}
            </button>
            <button v-if="editable" type="button" class="btn btn--ghost" :disabled="checking || dirty" @click="runPreflight">
              <PhShieldCheck :size="14" />{{ checking ? tt('publicCard.checking', '预检中…') : tt('publicCard.runPreflight', '公开预检') }}
            </button>
            <button v-if="editable" type="button" class="btn btn--ghost" :disabled="saving" @click="persist(false)">
              <PhFloppyDisk :size="14" />{{ saving ? tt('publicCard.saving', '保存中…') : tt('publicCard.save', '保存公开卡') }}
            </button>
            <button v-if="['draft', 'rejected'].includes(status)" type="button" class="btn btn--ghost"
              :disabled="saving || !canSubmit" @click="runSubmit">
              <PhPaperPlaneTilt :size="14" />{{ tt('publicCard.submit', '提交审批') }}
            </button>
            <button v-if="status === 'pending_approval'" type="button" class="btn btn--ghost" :disabled="saving" @click="runApprove">
              <PhCheckCircle :size="14" />{{ tt('publicCard.approve', '批准') }}
            </button>
            <button v-if="status === 'pending_approval'" type="button" class="btn btn--ghost" :disabled="saving" @click="runReject">
              <PhXCircle :size="14" />{{ tt('publicCard.reject', '驳回') }}
            </button>
            <button v-if="['approved', 'exported'].includes(status)" type="button" class="btn btn--ghost"
              :disabled="exporting || !canExport" @click="runExport">
              <PhDownloadSimple :size="14" />{{ exporting ? tt('publicCard.exporting', '导出中…') : tt('publicCard.export', '导出公开包') }}
            </button>
            <button v-if="status === 'exported'" type="button" class="btn btn--ghost" :disabled="exporting" @click="runPublish">
              <PhUploadSimple :size="14" />{{ tt('publicCard.publish', '标记已发布') }}
            </button>
            <button v-if="lane?.eligible" type="button" class="btn btn--primary"
              :disabled="fastPublishing || !fastAttestation" @click="runFastPublish">
              <PhLightning :size="14" />{{ fastPublishing ? tt('publicCard.fastPublishing', '发布中…') : tt('publicCard.fastPublish', '快速发布') }}
            </button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay {
  position: fixed;
  inset: 0;
  z-index: 1000;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--overlay);
}
.dialog {
  width: 1080px;
  max-width: calc(100vw - var(--space-8));
  max-height: calc(100vh - var(--space-8));
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background: var(--bg-elevated);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.dialog__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--border);
}
.dialog__title { margin: 0; font-size: var(--fs-h3); }
.public-status {
  margin-left: var(--space-2);
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.dialog__close {
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
}
.dialog__body { padding: var(--space-5); overflow: auto; flex: 1; }
.public-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 380px;
  gap: var(--space-4);
  align-items: start;
}
.public-form { display: flex; flex-direction: column; gap: var(--space-3); }
.public-actions { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.public-warning { margin: 0; color: var(--color-warning); font-size: var(--fs-small); }
.lane-banner { display: flex; flex-direction: column; gap: 4px; padding: var(--space-3); border: 1px solid var(--border); border-left: 4px solid var(--color-warning); border-radius: var(--radius-md); background: var(--bg-hover); font-size: var(--fs-small); color: var(--text-secondary); }
.lane-banner.is-fast { border-left-color: var(--color-success); }
.lane-banner strong { color: var(--text-primary); }
.lane-warning { color: var(--color-warning); }
.fast-actions { display: flex; flex-direction: column; gap: var(--space-2); margin-top: var(--space-2); }
.checkbox { display: flex; align-items: flex-start; gap: var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.form-grid { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); }
.field { display: flex; flex-direction: column; gap: 4px; }
.field--full { grid-column: 1 / -1; }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-body);
}
textarea.field__control { height: auto; padding: var(--space-2) var(--space-3); resize: vertical; }
.field__hint { margin: 0; color: var(--text-tertiary); font-size: var(--fs-small); line-height: 1.5; }
.optional { color: var(--text-tertiary); font-size: 10px; font-style: normal; font-weight: 400; margin-left: 4px; }
.version-row { display: flex; gap: 6px; align-items: center; }
.version-row .field__control:first-child { flex: 1; }
.version-select { width: 110px; }
.field__inline-action { align-self: flex-start; font-size: var(--fs-small); }
.language-tools { display: grid; grid-template-columns: 1fr 1fr auto; gap: 6px; margin-top: 4px; }
.language-chips { display: flex; flex-wrap: wrap; gap: 6px; }
.language-chip { display: inline-flex; align-items: center; gap: 4px; height: 26px; padding: 0 8px; border: 1px solid var(--border); border-radius: 999px; background: var(--bg-surface); color: var(--text-secondary); cursor: pointer; font-size: var(--fs-small); }
.language-chip.is-active { border-color: var(--color-success); color: var(--color-success); background: var(--color-success-soft); }
.language-code { color: var(--text-tertiary); font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 10px; }
.checkbox { display: flex; align-items: center; gap: var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.public-rail {
  position: sticky;
  top: 16px;
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-hover);
  max-height: calc(100vh - 220px);
  overflow: auto;
}
.rail-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); }
.checks { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 6px; }
.checks li { display: flex; gap: var(--space-2); font-size: var(--fs-small); line-height: 1.4; }
.check-status { font-weight: 600; }
.checks .is-pass .check-status { color: var(--color-success); }
.checks .is-warn .check-status { color: var(--color-warning); }
.checks .is-fail .check-status { color: var(--color-danger); }
.export-box { display: flex; flex-direction: column; gap: var(--space-2); padding-top: var(--space-3); border-top: 1px solid var(--border); }
.version-box { display: flex; flex-direction: column; gap: var(--space-2); padding-top: var(--space-3); border-top: 1px solid var(--border); }
.version-list, .diff-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 6px; font-size: var(--fs-small); }
.version-list li { display: flex; align-items: center; gap: var(--space-2); }
.version-list li .link { margin-left: auto; }
.diff-list li { display: flex; flex-direction: column; gap: 2px; padding: var(--space-1) 0; border-bottom: 1px dashed var(--border); }
.muted { color: var(--text-tertiary); }
.review-meta { display: flex; flex-direction: column; gap: 4px; font-size: var(--fs-small); color: var(--text-secondary); }
.review-meta p { margin: 0; }
.export-result { display: flex; flex-direction: column; gap: var(--space-2); }
.export-actions { display: flex; gap: var(--space-2); }
.readme {
  margin: 0;
  max-height: 280px;
  overflow: auto;
  padding: var(--space-2);
  background: var(--bg-surface);
  border-radius: var(--radius-sm);
  font-size: var(--fs-small);
  white-space: pre-wrap;
}
.dialog__footer { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: var(--space-2); padding: var(--space-4) var(--space-5); border-top: 1px solid var(--border); background: var(--bg-elevated); }
.btn { display: inline-flex; align-items: center; justify-content: center; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid transparent; border-radius: var(--radius-md); font-size: var(--fs-body); cursor: pointer; }
.btn--small { height: 30px; padding: 0 var(--space-3); font-size: var(--fs-small); }
.btn--ghost { background: var(--bg-surface); border-color: var(--border); color: var(--text-primary); }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.6; cursor: not-allowed; }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; padding: 0; font-size: var(--fs-small); }
@media (max-width: 980px) {
  .public-grid { grid-template-columns: 1fr; }
  .public-rail { position: static; max-height: none; }
  .form-grid { grid-template-columns: 1fr; }
}
</style>
