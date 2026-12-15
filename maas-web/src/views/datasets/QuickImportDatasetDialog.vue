<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/**
 * QuickImportDatasetDialog 外部数据集快速导入。
 *
 * 最少只需来源 + 仓库 ID：查询源站元数据后自动生成名称/展示名/语言等，
 * 注册成功后立即创建导入任务，避免“注册 → 回列表 → 再导入”的二次操作。
 */
import { computed, ref, watch } from 'vue'
import { PhArrowsClockwise, PhCaretRight, PhMagnifyingGlass } from '@phosphor-icons/vue'
import { FormDialog } from '@/components/common'
import {
  createNextDatasetVersion, getDatasetSourceMeta, importDataset, listDatasetsBySource,
  registerDataset, type DatasetSourceMeta
} from '@/api/datasets'
import type { Dataset } from '@/api/types'
import { useToast } from '@/composables/useToast'
import { useDraftFields } from '@/composables/useDraftForm'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'success', datasetId: string): void }>()
const toast = useToast()

type Source = 'huggingface' | 'modelscope' | 'http'
const SOURCE_OPTIONS: Array<{ value: Source; label: string; placeholder: string }> = [
  { value: 'huggingface', label: 'HuggingFace', placeholder: 'dair-ai/emotion' },
  { value: 'modelscope', label: 'ModelScope', placeholder: 'AI-ModelScope/alpaca-gpt4-data-zh' },
  { value: 'http', label: 'HTTP', placeholder: 'https://example.com/data/' }
]

const source = ref<Source>('huggingface')
const repoId = ref('')
const revision = ref('')
const meta = ref<DatasetSourceMeta | null>(null)
const querying = ref(false)
const submitting = ref(false)
const advancedOpen = ref(false)
const nameTouched = ref(false)
const existing = ref<Dataset | null>(null)
const checkingExisting = ref(false)
const continueExisting = ref(false)
let querySeq = 0
let dupSeq = 0

const name = ref('')
const displayName = ref('')
const visibility = ref<'public' | 'internal'>('internal')
const purpose = ref('source')
const language = ref('multi')
const dataType = ref('text')
const format = ref('')
const license = ref('')
const tagsText = ref('')
const description = ref('')
const leakageGroup = ref('')
const draft = useDraftFields('quick-import-dataset', {
  source, repoId, revision, name, displayName, visibility, purpose, language,
  dataType, format, license, tagsText, description, leakageGroup, nameTouched
})

const LANGS = [
  { value: 'multi', label: tt('language.multi', '多语') },
  { value: 'en', label: 'English' },
  { value: 'zh', label: '中文' },
  { value: 'ja', label: '日本語' },
  { value: 'ko', label: '한국어' },
  { value: 'fr', label: 'Français' },
  { value: 'de', label: 'Deutsch' },
  { value: 'es', label: 'Español' },
  { value: 'pt', label: 'Português' },
  { value: 'ru', label: 'Русский' },
  { value: 'ar', label: 'العربية' }
]

const currentSource = computed(() => SOURCE_OPTIONS.find((item) => item.value === source.value)!)
const isRemoteMeta = computed(() => ['huggingface', 'modelscope'].includes(source.value))
const repoError = computed(() => {
  const value = repoId.value.trim()
  if (!value) return tt('dataset.repoRequired', '请输入仓库 ID')
  if (source.value !== 'http' && !value.includes('/')) return tt('dataset.repoInvalid', '仓库 ID 至少包含 "/"（如 org/model）')
  return ''
})
const nameFormatError = computed(() => {
  const value = name.value.trim()
  if (!value) return tt('dataset.nameRequired', '请输入名称')
  if (value.length < 9 || value.length > 96) return tt('dataset.nameLength', '名称需为 9–96 字符')
  if (!/^[a-z][a-z0-9]*(-[a-z0-9]+)+$/.test(value)) return tt('dataset.nameFormat', '格式：public|internal-用途-内容-语言')
  if (/-v\d+$/.test(value) || /-\d{8}$/.test(value)) return tt('dataset.nameStableHint', '名称不要包含版本号或日期')
  return ''
})
const LARGE_BYTES = 5 * 1024 ** 3
const tags = computed(() => tagsText.value.split(/[,，]/).map((tag) => tag.trim()).filter(Boolean))
const canSubmit = computed(() => !submitting.value && !querying.value && !checkingExisting.value
  && !repoError.value && !nameFormatError.value && !!purpose.value
  && (!existing.value || continueExisting.value))

const ROLE: Record<string, string> = {
  source: 'source', training: 'training', calibration: 'calibration', golden: 'golden',
  fidelity: 'fidelity', regression: 'regression', safety: 'safety', knowledge: 'knowledge',
  'test-fixture': 'test'
}

/** 生成稳定名称。 */
function suggestName(): string {
  const repo = repoId.value.trim().replace(/^https?:\/\//, '').split(/[?#]/)[0]
  const raw = repo.split('/').filter(Boolean).pop() || 'dataset'
  const content = raw.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '') || 'dataset'
  const role = ROLE[purpose.value] || 'source'
  return `${visibility.value}-${role}-${content}-${language.value || 'multi'}`
}

function syncName(): void {
  if (!nameTouched.value) {
    name.value = suggestName()
  }
}

/** 源站元数据自动填充。 */
function applyMeta(value: DatasetSourceMeta): void {
  meta.value = value
  if (!value.known) return
  if (!displayName.value) displayName.value = value.displayName || repoId.value
  if (value.description && !description.value) description.value = value.description
  if (value.modality) dataType.value = value.modality
  if (value.formats?.[0]) format.value = value.formats[0]
  if (value.language) language.value = value.language
  if (value.license) license.value = value.license
  if (value.tags?.length) tagsText.value = value.tags.join(', ')
  syncName()
}

/** 查询 HF/ModelScope 元数据。 */
async function queryMeta(): Promise<void> {
  if (!isRemoteMeta.value || repoError.value) return
  const seq = ++querySeq
  querying.value = true
  meta.value = null
  try {
    const value = await getDatasetSourceMeta(source.value, repoId.value.trim())
    if (seq !== querySeq) return
    applyMeta(value)
    if (!value.known) {
      toast.error(tt('dataset.metaQueryFailed', '源站信息查询失败，可继续使用默认字段导入'))
    }
  } catch (e) {
    toast.error((e as Error).message || tt('dataset.metaQueryFailed', '源站信息查询失败'))
  } finally {
    if (seq === querySeq) {
      querying.value = false
      syncName()
    }
  }
}

/** 仓库变化时清理自动填充，避免沿用上一个仓库的信息。 */
function resetAutoFields(): void {
  meta.value = null
  displayName.value = ''
  description.value = ''
  format.value = ''
  dataType.value = 'text'
  language.value = 'multi'
  license.value = ''
  tagsText.value = ''
}

function onRepoInput(): void {
  querySeq += 1
  dupSeq += 1
  resetAutoFields()
  existing.value = null
  continueExisting.value = false
  syncName()
}

/** 查询同来源仓库是否已注册。 */
async function checkExisting(): Promise<void> {
  if (repoError.value) return
  const seq = ++dupSeq
  checkingExisting.value = true
  try {
    const list = await listDatasetsBySource(source.value, repoId.value.trim())
    if (seq !== dupSeq) return
    existing.value = list[0] || null
    continueExisting.value = false
  } catch {
    existing.value = null
  } finally {
    if (seq === dupSeq) checkingExisting.value = false
  }
}

/** 仓库失焦：查询元数据并检查重复。 */
function onRepoBlur(): void {
  if (isRemoteMeta.value) void queryMeta()
  void checkExisting()
}

function onSourceChange(): void {
  repoId.value = ''
  resetAutoFields()
  syncName()
}

function onPurposeChange(): void {
  syncName()
}

function onVisibilityChange(): void {
  syncName()
}

/** 在已存在数据集上创建新版本并导入。 */
async function importNewVersion(): Promise<void> {
  if (!existing.value) return
  submitting.value = true
  try {
    const next = await createNextDatasetVersion(existing.value.id)
    const sourceWire = source.value === 'huggingface' ? 'hf' : source.value
    await importDataset(next.id, {
      source: sourceWire,
      repoId: repoId.value.trim(),
      revision: revision.value.trim() || undefined
    })
    toast.success(tt('dataset.quickImportStarted', '已创建版本并开始导入'))
    emit('success', next.id)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    submitting.value = false
  }
}

/** 注册并立即触发导入。 */
async function submit(): Promise<void> {
  if (!canSubmit.value) return
  submitting.value = true
  try {
    const dataset = await registerDataset({
      name: name.value.trim(),
      displayName: displayName.value.trim() || undefined,
      taskType: undefined,
      purpose: purpose.value || 'source',
      leakageGroup: leakageGroup.value.trim() || undefined,
      modality: dataType.value || 'text',
      format: format.value || undefined,
      origin: source.value,
      sourceRepoId: repoId.value.trim(),
      description: description.value.trim() || undefined,
      visibility: visibility.value,
      licenseJson: license.value.trim() ? JSON.stringify({ license: license.value.trim() }) : undefined,
      tags: tags.value
    })
    try {
      const sourceWire = source.value === 'huggingface' ? 'hf' : source.value
      await importDataset(dataset.id, {
        source: sourceWire,
        repoId: repoId.value.trim(),
        revision: revision.value.trim() || undefined
      })
      toast.success(tt('dataset.quickImportStarted', '已创建数据集并开始导入'))
    } catch (e) {
      toast.error((e as Error).message || tt('dataset.importStartFailed', '数据集已创建，但导入任务启动失败'))
    }
    draft.clear()
    emit('success', dataset.id)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    submitting.value = false
  }
}

watch(() => props.visible, (open) => {
  if (!open) return
  source.value = 'huggingface'
  repoId.value = ''
  revision.value = ''
  meta.value = null
  querying.value = false
  submitting.value = false
  advancedOpen.value = false
  nameTouched.value = false
  name.value = ''
  displayName.value = ''
  visibility.value = 'internal'
  purpose.value = 'source'
  language.value = 'multi'
  dataType.value = 'text'
  format.value = ''
  license.value = ''
  tagsText.value = ''
  description.value = ''
  leakageGroup.value = ''
  draft.restore()
})
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('dataset.quickImport', '导入外部数据集')" :subtitle="tt('dataset.quickImportSubtitle', '只需来源和仓库 ID，其余信息自动识别')" :busy="submitting" width="620px" @close="emit('close')">
          <div class="dialog__body">
            <div class="quick-head">
              <label class="field">
                <span class="field__label">{{ tt('common.source', '来源') }} *</span>
                <select v-model="source" class="field__control" @change="onSourceChange">
                  <option v-for="item in SOURCE_OPTIONS" :key="item.value" :value="item.value">{{ item.label }}</option>
                </select>
              </label>
              <label class="field quick-head__repo">
                <span class="field__label">{{ tt('dataset.repoOrUrl', '仓库 ID / URL') }} *</span>
                <div class="repo-row">
                  <input v-model="repoId" class="field__control" :class="{ 'is-error': repoError }" :placeholder="currentSource.placeholder" @input="onRepoInput" @blur="onRepoBlur" />
                  <button v-if="isRemoteMeta" class="btn" type="button" :disabled="querying || !!repoError" @click="queryMeta">
                    <PhArrowsClockwise :size="14" :class="{ spin: querying }" />
                    {{ querying ? tt('common.loading', '查询中…') : tt('dataset.queryMeta', '查询') }}
                  </button>
                </div>
                <span v-if="repoError" class="field__error">{{ repoError }}</span>
              </label>
            </div>

            <div v-if="existing" class="duplicate-card">
              <div>
                <strong>{{ tt('dataset.duplicateTitle', '该来源仓库已注册') }}</strong>
                <div class="muted">{{ existing.displayName || existing.name }} · v{{ existing.version ?? 1 }}</div>
              </div>
              <div class="duplicate-actions">
                <button class="link" type="button" @click="emit('success', existing.id)">{{ tt('dataset.openExisting', '打开已有') }}</button>
                <button class="link" type="button" :disabled="submitting" @click="importNewVersion">{{ tt('dataset.importNewVersion', '导入为新版本') }}</button>
                <button v-if="!continueExisting" class="link" type="button" @click="continueExisting = true">{{ tt('dataset.continueCreate', '继续创建') }}</button>
              </div>
            </div>

            <div v-if="meta?.known" class="meta-card">
              <div class="meta-card__title">
                <PhMagnifyingGlass :size="15" />
                {{ meta.displayName || repoId }}
                <span class="muted">· {{ tt('dataset.metaRecognized', '已识别源站信息') }}</span>
              </div>
              <div class="meta-grid">
                <span>{{ tt('dataset.fileCount', '文件数') }}: <b>{{ meta.fileCount }}</b></span>
                <span>{{ tt('dataset.totalSize', '总大小') }}: <b>{{ meta.totalBytes ? (meta.totalBytes / 1024 / 1024).toFixed(1) + ' MB' : '—' }}</b></span>
                <span v-if="meta.formats.length">{{ tt('dataset.format', '格式') }}: <b>{{ meta.formats.join(', ') }}</b></span>
                <span v-if="meta.splits.length">Splits: <b>{{ meta.splits.join(', ') }}</b></span>
                <span v-if="meta.license">License: <b>{{ meta.license }}</b></span>
                <span v-if="meta.language">Language: <b>{{ meta.language }}</b></span>
              </div>
              <p v-if="meta.totalBytes >= LARGE_BYTES" class="large-warning">
                {{ tt('dataset.largeImportWarning', '该数据集约 {size} GB，导入可能耗时较长，请确认磁盘与网络余量。', { size: (meta.totalBytes / 1024 ** 3).toFixed(1) }) }}
              </p>
            </div>

            <label class="field">
              <span class="field__label">{{ tt('dataset.name', '名称') }} *</span>
              <input v-model="name" class="field__control" :class="{ 'is-error': nameFormatError }" @input="nameTouched = true" />
              <span v-if="nameFormatError" class="field__error">{{ nameFormatError }}</span>
              <span class="field__hint">{{ tt('dataset.nameAutoHint', '根据可见性/用途/仓库/语言自动生成；可手动修改') }}</span>
            </label>

            <div class="grid2">
              <label class="field">
                <span class="field__label">{{ tt('dataset.visibilityLabel', '可见性') }}</span>
                <select v-model="visibility" class="field__control" @change="onVisibilityChange">
                  <option value="internal">{{ tt('dataset.visibilityInternal', '内部') }}</option>
                  <option value="public">{{ tt('dataset.visibilityPublic', '公开') }}</option>
                </select>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('dataset.purpose', '数据用途') }}</span>
                <select v-model="purpose" class="field__control" @change="onPurposeChange">
                  <option value="source">{{ tt('datasetPurpose.source', '源数据') }}</option>
                  <option value="training">{{ tt('datasetPurpose.training', '训练') }}</option>
                  <option value="calibration">{{ tt('datasetPurpose.calibration', '校准') }}</option>
                  <option value="golden">{{ tt('datasetPurpose.golden', '金标') }}</option>
                  <option value="fidelity">{{ tt('datasetPurpose.fidelity', '保真评测') }}</option>
                  <option value="regression">{{ tt('datasetPurpose.regression', '回归') }}</option>
                  <option value="safety">{{ tt('datasetPurpose.safety', '安全') }}</option>
                  <option value="knowledge">{{ tt('datasetPurpose.knowledge', '知识库') }}</option>
                  <option value="test-fixture">{{ tt('datasetPurpose.testFixture', '测试夹具') }}</option>
                </select>
              </label>
            </div>

            <div class="grid2">
              <label class="field">
                <span class="field__label">{{ tt('dataset.displayName', '显示名称') }}</span>
                <input v-model="displayName" class="field__control" :placeholder="tt('dataset.displayNamePlaceholder', '如 Emotion 情绪分类数据集')" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('dataset.language', '语言') }}</span>
                <select v-model="language" class="field__control" @change="syncName">
                  <option v-for="item in LANGS" :key="item.value" :value="item.value">{{ item.label }}</option>
                </select>
              </label>
            </div>

            <button class="advanced__toggle" type="button" @click="advancedOpen = !advancedOpen">
              <PhCaretRight :size="14" :class="{ 'is-open': advancedOpen }" />
              {{ tt('baseModel.advanced', '高级选项') }}
            </button>
            <div v-if="advancedOpen" class="advanced__body">
              <div class="grid2">
                <label class="field">
                  <span class="field__label">{{ tt('dataset.dataType', '数据类型') }}</span>
                  <select v-model="dataType" class="field__control">
                    <option value="text">{{ tt('dataType.text', '文本') }}</option>
                    <option value="multimodal">{{ tt('dataType.multimodal', '多模态') }}</option>
                    <option value="audio">{{ tt('dataType.audio', '音频') }}</option>
                    <option value="image">{{ tt('dataType.image', '图像') }}</option>
                    <option value="tabular">{{ tt('dataType.tabular', '表格') }}</option>
                    <option value="robot">{{ tt('dataType.robot', '机器人') }}</option>
                    <option value="other">{{ tt('dataType.other', '其他') }}</option>
                  </select>
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('dataset.format', '文件格式') }}</span>
                  <input v-model="format" class="field__control" placeholder="jsonl / parquet / csv" />
                </label>
              </div>
              <div class="grid2">
                <label class="field">
                  <span class="field__label">License</span>
                  <input v-model="license" class="field__control" placeholder="Apache-2.0 / MIT / cc-by-4.0" />
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('dataset.leakageGroup', '泄漏分组') }}</span>
                  <input v-model="leakageGroup" class="field__control" placeholder="如 public-cn-exam-v1" />
                </label>
              </div>
              <label class="field">
                <span class="field__label">{{ tt('dataset.tags', '标签') }}</span>
                <input v-model="tagsText" class="field__control" placeholder="finance, sft, chinese" />
              </label>
              <label class="field">
                <span class="field__label">Revision</span>
                <input v-model="revision" class="field__control" placeholder="main" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('common.description', '描述') }}</span>
                <textarea v-model="description" class="field__control field__control--area" rows="2" />
              </label>
            </div>
          </div>

          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button type="button" class="btn btn--primary" :disabled="!canSubmit" @click="submit">
              {{ submitting ? tt('common.loading', '处理中…') : tt('dataset.registerAndImport', '注册并导入') }}
            </button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog__body { padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-4); }
.quick-head { display: grid; grid-template-columns: 160px minmax(0, 1fr); gap: var(--space-4); }
.quick-head__repo { min-width: 0; }
.repo-row { display: flex; gap: var(--space-2); }
.repo-row .field__control { flex: 1; }
.duplicate-card { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); padding: var(--space-3); border: 1px solid var(--color-warning); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); }
.duplicate-actions { display: inline-flex; gap: var(--space-3); flex-wrap: wrap; }
.meta-card { padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); }
.meta-card__title { display: flex; align-items: center; gap: var(--space-1); color: var(--color-primary); font-weight: var(--fw-semibold); margin-bottom: var(--space-2); }
.meta-grid { display: flex; flex-wrap: wrap; gap: var(--space-3); color: var(--text-secondary); }
.large-warning { margin: var(--space-2) 0 0; color: var(--color-warning); font-size: var(--fs-small); }
.grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-4); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); font-size: var(--fs-body); }
.field__control--area { height: auto; padding: var(--space-2) var(--space-3); resize: vertical; }
.field__control:focus { outline: none; border-color: var(--color-primary); box-shadow: 0 0 0 3px var(--focus-ring); }
.field__control.is-error { border-color: var(--color-danger); }
.field__error { color: var(--color-danger); font-size: var(--fs-small); }
.field__hint { color: var(--text-tertiary); font-size: var(--fs-small); }
.advanced__toggle { display: inline-flex; align-items: center; gap: var(--space-1); align-self: flex-start; border: none; background: transparent; color: var(--text-secondary); cursor: pointer; padding: 0; }
.advanced__toggle svg.is-open { transform: rotate(90deg); }
.advanced__body { display: flex; flex-direction: column; gap: var(--space-3); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--ghost { background: var(--bg-surface); }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.spin { animation: spin 1s linear infinite; }
@keyframes spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
@media (max-width: 640px) {
  .quick-head, .grid2 { grid-template-columns: 1fr; }
}
</style>
