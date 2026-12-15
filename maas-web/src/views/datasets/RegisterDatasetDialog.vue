<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * RegisterDatasetDialog 注册数据集 —— 对照数据集规划 第 2/3 步
 *
 * 来源：HuggingFace / ModelScope / 本地上传 / OSS；本地上传选择文件后先注册再上传。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { PhCaretRight, PhUploadSimple, PhFolder } from '@phosphor-icons/vue'
import { FormDialog } from '@/components/common'
import { getDatasetSourceMeta, importDataset, registerDataset } from '@/api/datasets'
import { useDatasetUpload } from '@/composables/useDatasetUpload'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'
import { useDraftFields } from '@/composables/useDraftForm'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success', datasetId: string): void
}>()

const toast = useToast()
const { formatBytes } = useLocale()

type Source = 'huggingface' | 'modelscope' | 'http' | 'host' | 'sftp' | 'local' | 'oss'

const name = ref('')
const displayName = ref('')
const dataType = ref('text')
const visibility = ref<'public' | 'internal'>('internal')
const language = ref('multi')
const formatHint = ref('')
const metaLoading = ref(false)
const taskType = ref('')
const purpose = ref('')
const leakageGroup = ref('')
const source = ref<Source>('huggingface')
const repoId = ref('')
const ossPath = ref('')
const files = ref<File[]>([])
const activeUpload = ref<ReturnType<typeof useDatasetUpload> | null>(null)
const description = ref('')
const tagsText = ref('')
const license = ref('')
const advancedOpen = ref(false)
const submitting = ref(false)
const touched = ref(false)
const draft = useDraftFields('register-dataset', { name, displayName, dataType, taskType, purpose, leakageGroup, source, repoId, ossPath, description, tagsText, license, visibility })

const isExternal = computed(() => source.value === 'huggingface' || source.value === 'modelscope'
  || source.value === 'http' || source.value === 'host' || source.value === 'sftp')
const isRemoteMeta = computed(() => ['huggingface', 'modelscope'].includes(source.value))
const repoLabel = computed(() => source.value === 'http' ? tt('dataset.url', 'URL')
  : source.value === 'host' ? tt('dataset.hostPathLabel', '主机路径')
    : source.value === 'sftp' ? tt('dataset.sftpLabel', 'SFTP 地址')
      : tt('dataset.repoId', '仓库 ID'))
const sourceWire = computed(() => source.value === 'huggingface' ? 'hf' : source.value === 'host' ? 'local' : source.value)
const ROLE: Record<string, string> = { source: 'source', training: 'training', calibration: 'calibration', golden: 'golden', fidelity: 'fidelity', regression: 'regression', safety: 'safety', knowledge: 'knowledge', 'test-fixture': 'test' }

const nameFormatError = computed(() => {
  const n = name.value.trim()
  if (!n) return tt('dataset.nameRequired', '请输入名称')
  if (n.length < 9 || n.length > 96) return tt('dataset.nameLength', '名称需为 9–96 字符')
  if (!/^[a-z][a-z0-9]*(-[a-z0-9]+)+$/.test(n)) {
    return tt('dataset.nameFormat', '格式：public|internal-用途-内容-语言，如 public-golden-mmlu-en')
  }
  if (/-v\d+$/.test(n) || /-\d{8}$/.test(n)) {
    return tt('dataset.nameStableHint', '名称不要包含版本号或日期')
  }
  const parts = n.split('-')
  if (parts.length < 4) return tt('dataset.nameFormat', '格式：public|internal-用途-内容-语言')
  if (purpose.value && ROLE[purpose.value] && parts[1] !== ROLE[purpose.value]) {
    return tt('dataset.nameRoleMismatch', '名称用途段必须与数据用途一致')
  }
  return ''
})
const nameError = computed(() => touched.value ? nameFormatError.value : '')
const purposeError = computed(() => {
  if (!touched.value) return ''
  return purpose.value ? '' : tt('dataset.purposeRequired', '请选择数据用途')
})
const repoError = computed(() => {
  if (!touched.value || !isExternal.value) return ''
  const r = repoId.value.trim()
  if (!r) return tt('dataset.repoRequired', '请输入仓库 ID')
  if (!r.includes('/')) return tt('dataset.repoInvalid', '仓库 ID 至少包含 "/"（如 org/model）')
  return ''
})
const valid = computed(
  () =>
    name.value.trim().length > 0 &&
    name.value.trim().length <= 96 &&
    !nameFormatError.value &&
    !!purpose.value &&
    (!isExternal.value || (repoId.value.trim() && repoId.value.includes('/')))
)

watch(
  () => props.visible,
  (open) => {
    if (open) {
      name.value = ''
      displayName.value = ''
      dataType.value = 'text'
      visibility.value = 'internal'
      language.value = 'multi'
      formatHint.value = ''
      taskType.value = ''
      purpose.value = ''
      leakageGroup.value = ''
      source.value = 'huggingface'
      repoId.value = ''
      ossPath.value = ''
      files.value = []
      activeUpload.value = null
      description.value = ''
      tagsText.value = ''
      license.value = ''
      advancedOpen.value = false
      touched.value = false
      submitting.value = false
      draft.restore()
      window.addEventListener('keydown', onKey)
    } else {
      window.removeEventListener('keydown', onKey)
    }
  }
)

/** Esc 关闭。 */
function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape') emit('close')
}
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))

/** 后端 origin：直接透传所选来源（huggingface/modelscope/local/oss）。 */
const origin = computed(() => source.value)
/** 生成稳定名称。 */
function autoName(): void {
  const repo = repoId.value.trim().replace(/^https?:\/\//, '').split(/[?#]/)[0]
  const content = (repo.split('/').filter(Boolean).pop() || 'dataset')
    .toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '') || 'dataset'
  const role = ROLE[purpose.value] || 'source'
  name.value = `${visibility.value}-${role}-${content}-${language.value || 'multi'}`
  touched.value = true
}

/** 查询源站元数据并自动填充。 */
async function queryMeta(): Promise<void> {
  if (!isRemoteMeta.value || !repoId.value.trim()) return
  metaLoading.value = true
  try {
    const meta = await getDatasetSourceMeta(source.value, repoId.value.trim())
    if (!meta.known) return
    if (!displayName.value) displayName.value = meta.displayName || ''
    if (!description.value) description.value = meta.description || ''
    if (meta.modality) dataType.value = meta.modality
    if (meta.formats?.[0]) formatHint.value = meta.formats[0]
    if (meta.language) language.value = meta.language
    if (meta.license) license.value = meta.license
    if (meta.tags?.length) tagsText.value = meta.tags.join(', ')
    if (!name.value.trim()) autoName()
  } catch {
    // 查询失败不阻塞手动注册
  } finally {
    metaLoading.value = false
  }
}


/** 文件格式（本地按扩展名推断）。 */
function inferFormat(f: File | null): string | undefined {
  if (!f) return undefined
  const ext = f.name.split('.').pop()?.toLowerCase()
  return ext === 'jsonl' || ext === 'csv' || ext === 'parquet' ? ext : undefined
}

function onPickFile(e: Event): void {
  const input = e.target as HTMLInputElement
  files.value = input.files ? Array.from(input.files) : []
}

/** 相对路径名（预览）：与上传一致，剥离顶层文件夹名。 */
function relName(f: File): string {
  const wp = (f as File & { webkitRelativePath?: string }).webkitRelativePath || ''
  if (wp && wp.includes('/')) {
    return wp.split('/').slice(1).join('/')
  }
  return f.name
}

function onDrop(e: DragEvent): void {
  e.preventDefault()
  files.value = e.dataTransfer?.files ? Array.from(e.dataTransfer.files) : []
}

async function submit(): Promise<void> {
  touched.value = true
  if (!valid.value) return
  submitting.value = true
  try {
    const dataset = await registerDataset({
      name: name.value.trim(),
      displayName: displayName.value || undefined,
      taskType: taskType.value || undefined,
      purpose: purpose.value || undefined,
      leakageGroup: leakageGroup.value || undefined,
      modality: dataType.value,
      format: inferFormat(files.value[0] ?? null) || formatHint.value || undefined,
      origin: origin.value,
      sourceRepoId: isExternal.value ? repoId.value.trim()
        : (source.value === 'oss' ? ossPath.value.trim() || undefined : undefined),
      description: description.value || undefined,
      visibility: visibility.value,
      licenseJson: license.value.trim() ? JSON.stringify({ license: license.value.trim() }) : undefined,
      tags: tagsText.value.split(/[,，]/).map((tag) => tag.trim()).filter(Boolean)
    })
    // 本地上传：注册后多文件/目录分片直传
    if (source.value === 'local' && files.value.length) {
      const uploader = useDatasetUpload(() => dataset.id)
      activeUpload.value = uploader
      await uploader.upload(files.value)
    } else if (isExternal.value) {
      try {
        await importDataset(dataset.id, { source: sourceWire.value, repoId: repoId.value.trim() })
      } catch (e) {
        toast.error((e as Error).message || tt('dataset.importStartFailed', '数据集已注册，但导入任务启动失败'))
      }
    }
    draft.clear()
    toast.success(tt('dataset.registerSuccess', '数据集已注册'))
    emit('success', dataset.id)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('dataset.register', '注册数据集')" :busy="submitting" @close="emit('close')">
          <div class="dialog__body">
            <label class="field">
              <span class="field__label">
                {{ tt('dataset.name', '名称') }} *
                <button class="link name-auto" type="button" @click="autoName">{{ tt('dataset.autoName', '自动生成') }}</button>
              </span>
              <input v-model="name" class="field__control" :class="{ 'is-error': nameError }" @blur="touched = true" />
              <span v-if="nameError" class="field__error">{{ nameError }}</span>
              <span class="field__hint">{{ tt('dataset.nameHint', '稳定 slug：public|internal-用途-内容-语言，不含版本号') }}</span>
            </label>

            <label class="field">
              <span class="field__label">{{ tt('dataset.displayName', '显示名称') }}</span>
              <input v-model="displayName" class="field__control" placeholder="如 MMLU 英文技术金标集" />
            </label>

            <div class="grid2">
              <label class="field">
                <span class="field__label">{{ tt('dataset.dataType', '数据类型') }} *</span>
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
                <span class="field__label">{{ tt('dataset.taskType', '任务类型') }}</span>
                <select v-model="taskType" class="field__control">
                  <option value="">—</option>
                  <option value="sft">SFT</option>
                  <option value="dpo">DPO</option>
                  <option value="pretrain">Pretrain</option>
                  <option value="rm">RM</option>
                </select>
              </label>
            </div>

            <div class="grid2">
              <label class="field">
                <span class="field__label">{{ tt('dataset.purpose', '数据用途') }} *</span>
                <select v-model="purpose" class="field__control" :class="{ 'is-error': purposeError }" @blur="touched = true">
                  <option value="">{{ tt('common.select', '请选择') }}</option>
                  <option value="source">{{ tt('datasetPurpose.source', '源数据') }}</option>
                  <option value="training">{{ tt('datasetPurpose.training', '训练') }}</option>
                  <option value="calibration">{{ tt('datasetPurpose.calibration', '校准') }}</option>
                  <option value="golden">{{ tt('datasetPurpose.golden', '金标') }}</option>
                  <option value="fidelity">{{ tt('datasetPurpose.fidelity', '保真评测') }}</option>
                  <option value="knowledge">{{ tt('datasetPurpose.knowledge', '知识库') }}</option>
                  <option value="regression">{{ tt('datasetPurpose.regression', '回归') }}</option>
                  <option value="safety">{{ tt('datasetPurpose.safety', '安全') }}</option>
                  <option value="test-fixture">{{ tt('datasetPurpose.testFixture', '测试夹具') }}</option>
                </select>
                <span v-if="purposeError" class="field__error">{{ purposeError }}</span>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('dataset.leakageGroup', '泄漏分组') }}</span>
                <input v-model="leakageGroup" class="field__control" placeholder="如 public-cn-exam-v1" />
              </label>
            </div>

            <label class="field">
              <span class="field__label">{{ tt('dataset.visibilityLabel', '可见性') }}</span>
              <select v-model="visibility" class="field__control">
                <option value="internal">{{ tt('dataset.visibilityInternal', '内部') }}</option>
                <option value="public">{{ tt('dataset.visibilityPublic', '公开') }}</option>
              </select>
            </label>

            <label class="field">
              <span class="field__label">{{ tt('common.source', '来源') }} *</span>
              <select v-model="source" class="field__control">
                <option value="huggingface">HuggingFace</option>
                <option value="modelscope">ModelScope</option>
                <option value="http">HTTP</option>
                <option value="host">{{ tt('datasetSource.host', '主机路径') }}</option>
                <option value="sftp">SFTP</option>
                <option value="local">{{ tt('datasetSource.local', '本地上传') }}</option>
                <option value="oss">OSS</option>
              </select>
            </label>

            <label v-if="isExternal" class="field">
              <span class="field__label">{{ repoLabel }} *</span>
              <input v-model="repoId" class="field__control" :class="{ 'is-error': repoError }" placeholder="Qwen/Qwen2.5-7B" @blur="touched = true" />
              <span v-if="repoError" class="field__error">{{ repoError }}</span>
              <button v-if="isRemoteMeta" class="link" type="button" :disabled="metaLoading" @click="queryMeta">
                {{ metaLoading ? tt('common.loading', '查询中…') : tt('dataset.queryMeta', '查询源站信息') }}
              </button>
            </label>

            <div v-else-if="source === 'oss'" class="field">
              <span class="field__label">{{ tt('dataset.ossPath', '桶路径') }}</span>
              <input v-model="ossPath" class="field__control" placeholder="oss://bucket/path/" />
            </div>

            <div v-else class="field">
              <span class="field__label">{{ tt('dataset.localFile', '数据文件') }}</span>
              <label class="dropzone" @dragover.prevent @drop="onDrop">
                <PhUploadSimple :size="20" />
                <span v-if="files.length">{{ tt('dataset.filesSelected', '已选择 {count} 个文件', { count: files.length }) }}</span>
                <span v-else>{{ tt('dataset.dropHintMulti', '点击选择或拖拽文件到此（可多选/目录）') }}</span>
                <input type="file" accept=".jsonl,.csv,.parquet" multiple hidden @change="onPickFile" />
              </label>
              <label class="folder-pick">
                <PhFolder :size="15" />
                {{ tt('dataset.pickFolder', '选择文件夹') }}
                <input type="file" multiple webkitdirectory directory hidden @change="onPickFile" />
              </label>
              <ul v-if="files.length" class="pick-list">
                <li v-for="(f, i) in files.slice(0, 8)" :key="i">
                  <span class="pick-list__name">{{ relName(f) }}</span>
                  <span class="muted">{{ formatBytes(f.size) }}</span>
                </li>
                <li v-if="files.length > 8" class="muted">… {{ files.length }}</li>
              </ul>
              <div v-if="activeUpload" class="upload-progress">
                <div v-for="(it, i) in activeUpload.items" :key="i" class="upload-progress__row">
                  <span class="pick-list__name">{{ it.path }}</span>
                  <progress :value="it.uploaded" :max="it.size || 1" />
                  <span class="muted">{{ Math.round((it.uploaded / (it.size || 1)) * 100) }}%</span>
                </div>
              </div>
              <span class="field__hint">{{ tt('dataset.localHint', '支持多文件/目录，分片断点续传；浏览器直传对象存储') }}</span>
            </div>

            <label class="field">
              <span class="field__label">{{ tt('common.description', '描述') }}</span>
              <textarea v-model="description" class="field__control field__control--area" rows="2" />
            </label>

            <div class="advanced">
              <button type="button" class="advanced__toggle" @click="advancedOpen = !advancedOpen">
                <PhCaretRight :size="14" :class="{ 'is-open': advancedOpen }" />
                {{ tt('baseModel.advanced', '高级选项') }}
              </button>
              <div v-if="advancedOpen" class="advanced__body">
                <label class="field">
                  <span class="field__label">{{ tt('dataset.tags', '标签') }}</span>
                  <input v-model="tagsText" class="field__control" placeholder="tag1, tag2" />
                </label>
                <label class="field">
                  <span class="field__label">License</span>
                  <input v-model="license" class="field__control" placeholder="Apache-2.0" />
                </label>
              </div>
            </div>
          </div>

          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button type="button" class="btn btn--primary" :disabled="submitting || !valid" @click="submit">
              {{ submitting ? tt('common.loading', '加载中...') : tt('common.confirm', '确认') }}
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
  width: 560px;
  max-width: calc(100vw - var(--space-8));
  max-height: calc(100vh - var(--space-8));
  overflow: auto;
  background: var(--bg-elevated);
  border: 1px solid var(--border);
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
.dialog__title {
  margin: 0;
  font-size: var(--fs-h3);
  font-weight: var(--fw-semibold);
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
.dialog__body {
  padding: var(--space-5);
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}
.grid2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-4);
}
.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}
.field__label {
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.field__control {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-body);
}
.field__control--area {
  height: auto;
  padding: var(--space-2) var(--space-3);
  resize: vertical;
}
.field__control:focus {
  outline: none;
  border-color: var(--color-primary);
  box-shadow: 0 0 0 3px var(--focus-ring);
}
.field__control.is-error {
  border-color: var(--color-danger);
}
.field__error {
  color: var(--color-danger);
  font-size: var(--fs-small);
}
.name-auto { margin-left: var(--space-2); font-size: var(--fs-caption); }
.field__hint {
  font-size: var(--fs-small);
  color: var(--text-tertiary);
}
.dropzone {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-4);
  border: 1px dashed var(--border-strong);
  border-radius: var(--radius-md);
  background: var(--bg-muted);
  color: var(--text-secondary);
  cursor: pointer;
}
.dropzone:hover {
  border-color: var(--color-primary);
  color: var(--color-primary);
}
.advanced__toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  border: none;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  padding: 0;
}
.advanced__toggle svg.is-open {
  transform: rotate(90deg);
}
.advanced__body {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  margin-top: var(--space-2);
}
.dialog__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border);
}
.btn {
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  font-size: var(--fs-body);
  font-weight: var(--fw-medium);
  cursor: pointer;
}
.btn--ghost {
  background: var(--bg-surface);
  border-color: var(--border);
  color: var(--text-primary);
}
.btn--primary {
  background: var(--color-primary);
  color: var(--color-text-inverse);
}
.btn--primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.dialog-enter-active,
.dialog-leave-active {
  transition: opacity var(--transition-normal);
}
.dialog-enter-from,
.dialog-leave-to {
  opacity: 0;
}
.folder-pick {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  align-self: flex-start;
  padding: var(--space-1) var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-small);
  cursor: pointer;
}
.pick-list {
  list-style: none;
  margin: var(--space-2) 0 0;
  padding: 0;
  max-height: 140px;
  overflow: auto;
  font-size: var(--fs-small);
}
.pick-list li {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  padding: 2px 0;
}
.pick-list__name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.upload-progress {
  margin-top: var(--space-2);
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  max-height: 160px;
  overflow: auto;
}
.upload-progress__row {
  display: grid;
  grid-template-columns: 1fr 120px 42px;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--fs-small);
}
.upload-progress progress {
  width: 100%;
}
</style>
