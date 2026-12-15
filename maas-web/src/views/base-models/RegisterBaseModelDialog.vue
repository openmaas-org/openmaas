<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * RegisterBaseModelDialog 注册基座模型对话框 —— 对照规划文档 §2.2（注册）
 *
 * 主表单：名称/家族/提供方/参数档位/来源/仓库 ID/权重格式/量化/许可证/可商用/描述；
 * 高级选项：上下文长度、镜像地址、标签（折叠）。
 * source=hf 或 modelscope 时仓库 ID 必填。
 */
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { PhCaretRight, PhCloud, PhCube, PhGlobe, PhHardDrives } from '@phosphor-icons/vue'
import { FormDialog } from '@/components/common'
import { createBaseModel, getBaseModelBySource, listModelPullers, pullBaseModel, querySourceMeta, querySourceRefs, type ModelPuller } from '@/api/baseModels'
import { useToast } from '@/composables/useToast'
import type { BaseModel } from '@/api/types'
import { tt } from '@/utils/i18nText'
import { useDraftFields } from '@/composables/useDraftForm'
import TagInput from '@/components/common/TagInput.vue'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success', model: BaseModel, taskId?: string): void
  (e: 'open', id: string): void
  (e: 'pulled', taskId: string): void
}>()

const toast = useToast()

const name = ref('')
const family = ref('')
const provider = ref('')
const parameterScale = ref('')
const source = ref('hf')
const repoId = ref('')
const revision = ref('main')
const weightFormat = ref('safetensors')
const quantFormat = ref('none')
const quantBits = ref('none')
const sizeBytes = ref<number | undefined>(undefined)
const licenseType = ref('apache')
const commercialOk = ref(false)
const description = ref('')
const contextLength = ref<number | undefined>(undefined)
const mirrorEndpoint = ref('')
const tags = ref<string[]>([])
const tagsSuggestions = ref<string[]>(['chat', 'text-generation', 'instruct', 'base'])
const revisions = ref<string[]>([])
const loadingRefs = ref(false)
const nameInput = ref<HTMLInputElement | null>(null)
const nameEdited = ref(false)
const familyEdited = ref(false)
const parameterCount = ref<number | undefined>(undefined)
const numLayers = ref<number | undefined>(undefined)
const numKvHeads = ref<number | undefined>(undefined)
const headDim = ref<number | undefined>(undefined)
const hiddenSize = ref<number | undefined>(undefined)
const tokenizer = ref('')
const querying = ref(false)
const metaNote = ref('')
/** 源站采集：任务类型（HF pipeline_tag）与模态（按任务/标签推断）。 */
const autoTaskType = ref('')
const autoModality = ref('')
const metaLoaded = ref(false)
const duplicateModel = ref<BaseModel | null>(null)
const checkingExisting = ref(false)
const pullers = ref<ModelPuller[]>([])
let querySeq = 0
let duplicateSeq = 0
let metaTimer: ReturnType<typeof setTimeout> | null = null
const pullerNodeId = ref(localStorage.getItem('maas.modelPuller.default') || 'auto')
const advancedOpen = ref(false)
const submitting = ref(false)
const touched = ref(false)
const draft = useDraftFields('register-base-model', { name, family, provider, parameterScale, source, repoId, revision, weightFormat, quantFormat, quantBits, licenseType, commercialOk, description, contextLength, mirrorEndpoint, tags, sizeBytes })

const families = ['Qwen', 'Llama', 'DeepSeek', 'GLM', 'Mistral', 'Gemma', 'Other']
const sources = [
  { value: 'hf', label: 'HuggingFace', icon: PhGlobe },
  { value: 'modelscope', label: 'ModelScope', icon: PhCloud },
  { value: 'local', label: '内部 / 本地上传', icon: PhHardDrives },
  { value: 'other', label: '其他', icon: PhCube }
]
const currentSource = computed(() => sources.find((s) => s.value === source.value) || sources[0])
const opts = (arr: Array<[string, string]>) => arr.map(([value, label]) => ({ value, label }))
const weightOptions = opts([['safetensors', 'Safetensors'], ['bin', 'PyTorch (.bin)'], ['gguf', 'GGUF']])
const quantOptions = opts([['none', 'None'], ['gptq', 'GPTQ'], ['awq', 'AWQ'], ['bnb', 'BitsAndBytes'], ['gguf', 'GGUF'], ['fp16', 'FP16'], ['bf16', 'BF16']])
const quantBitOptions = opts([['none', 'None'], ['4', '4-bit'], ['8', '8-bit'], ['16', '16-bit'], ['32', '32-bit']])
const licenseOptions = opts([['apache', 'Apache-2.0'], ['mit', 'MIT'], ['llama', 'Llama'], ['qwen', 'Qwen'], ['commercial', 'Commercial'], ['custom', 'Custom']])
function formatSize(n?: number): string {
  if (!n) return '—'
  if (n < 1024) return n + ' B'
  if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB'
  if (n < 1024 * 1024 * 1024) return (n / 1024 / 1024).toFixed(1) + ' MB'
  return (n / 1024 / 1024 / 1024).toFixed(2) + ' GB'
}

/** 远程来源需仓库 ID。 */
const needsRepo = computed(() => source.value === 'hf' || source.value === 'modelscope')

const nameError = computed(() => {
  if (!touched.value) return ''
  const n = name.value.trim()
  if (!n) return tt('baseModel.nameRequired', '请输入名称')
  if (n.length > 128) return tt('baseModel.nameTooLong', '名称不超过 128 字符')
  return ''
})
const repoError = computed(() =>
  touched.value && needsRepo.value && !repoId.value.trim() ? tt('baseModel.repoRequired', '请输入仓库 ID') : ''
)
const valid = computed(() => !!name.value.trim() && !nameError.value && !repoError.value
  && !quantRequired.value && !duplicateModel.value)

watch(
  () => props.visible,
  (open) => {
    if (open) {
      name.value = ''
      family.value = ''
      provider.value = ''
      parameterScale.value = ''
      source.value = 'hf'
      repoId.value = ''
      revision.value = 'main'
      weightFormat.value = 'safetensors'
      quantFormat.value = 'none'
      quantBits.value = 'none'
      sizeBytes.value = undefined
      licenseType.value = 'apache'
      commercialOk.value = false
      description.value = ''
      contextLength.value = undefined
      mirrorEndpoint.value = ''
      tags.value = []
      revisions.value = []
      metaLoaded.value = false
      duplicateModel.value = null
      nameEdited.value = false
      familyEdited.value = false
      advancedOpen.value = false
      touched.value = false
      submitting.value = false
      draft.restore()
      void loadPullers()
      void nextTick(() => nameInput.value?.focus())
      window.addEventListener('keydown', onKey)
    } else {
      window.removeEventListener('keydown', onKey)
    }
  }
)

function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape') emit('close')
}
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))

function licenseToOption(license?: string, commercial?: boolean): string {
  const l = (license || '').toLowerCase()
  if (l.includes('apache')) return 'apache'
  if (l.includes('mit')) return 'mit'
  if (l.includes('llama')) return 'llama'
  if (l.includes('qwen')) return 'qwen'
  if (commercial === true) return 'commercial'
  return l ? 'custom' : licenseType.value
}

async function loadPullers(): Promise<void> {
  try { pullers.value = await listModelPullers() } catch { pullers.value = [] }
}

/** 由 HF pipeline_tag/标签推断模态（结构化字段）；无法判断默认 text。 */
function deriveModality(pipeline?: string, tags?: string[], family?: string): string {
  const hay = [pipeline || '', family || '', ...(tags || [])].join(' ').toLowerCase()
  if (/image-text|text-image|vision-language|any-to-any|multimodal/.test(hay)) return 'multimodal'
  const hasImg = /image|vision|diffusion|segmentation|detection|depth|clip/.test(hay)
  const hasAudio = /audio|speech|voice|whisper|asr|tts/.test(hay)
  if (/video/.test(hay)) return 'video'
  if (hasImg && hasAudio) return 'multimodal'
  if (hasAudio) return 'audio'
  if (hasImg) return 'image'
  return 'text'
}

async function onQuerySource(silent = false): Promise<void> {
  if (!needsRepo.value) { metaNote.value = tt('baseModel.queryNeedRemote', '仅 HuggingFace / ModelScope 支持查询'); return }
  const repo = repoId.value.trim()
  if (!repo) { touched.value = true; return }
  const seq = ++querySeq
  querying.value = true
  metaNote.value = ''
  try {
    const m = await querySourceMeta(source.value, repo, revision.value.trim() || undefined)
    if (seq !== querySeq) return
    if (!m.known) { metaNote.value = m.note || tt('baseModel.queryFailed', '源站查询失败'); return }
    if (!nameEdited.value && m.suggestedName) name.value = m.suggestedName
    if (!familyEdited.value) family.value = extractFamily(m.family || repo)
    if (!provider.value.trim() && m.author) provider.value = m.author
    if (!parameterScale.value && m.parameterScale) parameterScale.value = m.parameterScale
    if (!contextLength.value && m.contextLength) contextLength.value = m.contextLength
    if (m.weightFormat) weightFormat.value = m.weightFormat
    if (m.quantFormat) quantFormat.value = m.quantFormat
    if (m.quantBits && m.quantBits !== 'none') quantBits.value = m.quantBits
    if (m.totalBytes) sizeBytes.value = Number(m.totalBytes)
    maybeAutoScale()
    if (m.licenseType) { licenseType.value = licenseToOption(m.licenseType, m.commercialOk); commercialOk.value = m.commercialOk === true }
    if (!description.value.trim() && m.description) description.value = m.description
    if (m.tags?.length) { tags.value = [...m.tags]; tagsSuggestions.value = m.tags.slice(0, 12) }
    autoTaskType.value = m.pipelineTag || ''
    autoModality.value = deriveModality(m.pipelineTag, m.tags, m.family)
    if (m.revision) revision.value = m.revision
    parameterCount.value = m.parameterCount ?? parameterCount.value
    numLayers.value = m.numLayers ?? numLayers.value
    numKvHeads.value = m.numKvHeads ?? numKvHeads.value
    headDim.value = m.headDim ?? headDim.value
    hiddenSize.value = m.hiddenSize ?? hiddenSize.value
    if (m.tokenizer) tokenizer.value = m.tokenizer
    metaLoaded.value = true
    if (!silent) toast.success(tt('baseModel.queryOk', '已从源站填充'))
  } catch (e) {
    if (seq === querySeq) metaNote.value = (e as Error).message
  } finally {
    if (seq === querySeq) querying.value = false
  }
}

/** 来源仓库重复检测。 */
async function checkExisting(): Promise<void> {
  if (!needsRepo.value || !repoId.value.trim()) { duplicateModel.value = null; return }
  const seq = ++duplicateSeq
  checkingExisting.value = true
  try {
    const found = await getBaseModelBySource(source.value, repoId.value.trim(), revision.value.trim() || 'main')
    if (seq !== duplicateSeq) return
    duplicateModel.value = found
  } catch {
    if (seq === duplicateSeq) duplicateModel.value = null
  } finally {
    if (seq === duplicateSeq) checkingExisting.value = false
  }
}

/** 仓库形如 org/model 时才自动查询，避免半输入请求。 */
function isRepoShape(value: string): boolean {
  return /^[\w.-]+\/[\w.-]+$/.test(value.trim())
}

/** 打开已有模型/重新拉取。 */
function openExisting(): void {
  if (duplicateModel.value) emit('open', duplicateModel.value.id)
}

async function repullExisting(): Promise<void> {
  if (!duplicateModel.value) return
  try {
    const { taskId } = await pullBaseModel(duplicateModel.value.id, {
      source: source.value === 'hf' ? 'hf' : 'modelscope',
      repoId: repoId.value.trim(),
      revision: revision.value.trim() || undefined,
      pullerNodeId: pullerNodeId.value === 'auto' ? undefined : pullerNodeId.value
    })
    emit('pulled', taskId)
  } catch (e) {
    toast.error((e as Error).message || tt('baseModel.registerError', '注册失败'))
  }
}

watch(pullerNodeId, (v) => { try { localStorage.setItem('maas.modelPuller.default', v) } catch { /* ignore */ } })

/** 来源切换：补默认镜像并按需加载版本。 */
watch(source, (s) => {
  if (!mirrorEndpoint.value.trim()) {
    mirrorEndpoint.value = s === 'hf' ? 'https://hf-mirror.com' : (s === 'modelscope' ? 'https://modelscope.cn' : '')
  }
  revisions.value = []
  duplicateModel.value = null
  metaLoaded.value = false
})

async function loadRefs(): Promise<void> {
  if (!needsRepo.value || !repoId.value.trim()) return
  loadingRefs.value = true
  try { revisions.value = await querySourceRefs(source.value, repoId.value.trim()) } catch { revisions.value = [] } finally { loadingRefs.value = false }
}

const FAMILY_KEYS: Array<[RegExp, string]> = [
  [/qwen/i, 'Qwen'], [/llama/i, 'Llama'], [/deepseek/i, 'DeepSeek'], [/chatglm|glm/i, 'GLM'],
  [/mistral|mixtral/i, 'Mistral'], [/gemma/i, 'Gemma']
]
/** 从模型 ID/名称提取系列，未匹配返回 Other。 */
function extractFamily(text: string): string {
  for (const [re, name] of FAMILY_KEYS) { if (re.test(text)) return name }
  return 'Other'
}

const parameterScales = ['0.5B-', '0.5B', '1B', '1.5B', '3B', '7B', '8B', '13B', '14B', '32B', '70B', '72B', '110B', '500B+']

/** 源地址（只读，按来源 + 仓库 ID 拼接）。 */
const sourceUrl = computed(() => {
  const repo = repoId.value.trim()
  if (!repo) return ''
  if (source.value === 'hf') return `https://huggingface.co/${repo}`
  if (source.value === 'modelscope') return `https://modelscope.cn/models/${repo}`
  return ''
})

/** 依据文件大小与量化位估算参数档位。 */
function computeScale(size: number | undefined, bits: string): string {
  if (!size) return ''
  const bytesPerParam = bits && bits !== 'none' ? Number(bits) / 8 : 2
  const params = size / (bytesPerParam || 2)
  if (params < 0.5e9) return '0.5B-'
  if (params >= 500e9) return '500B+'
  const bands = [0.5, 1, 1.5, 3, 7, 8, 13, 14, 32, 70, 72, 110]
  let best = '0.5B'
  let bestDiff = Infinity
  for (const b of bands) {
    const diff = Math.abs(params - b * 1e9)
    if (diff < bestDiff) { bestDiff = diff; best = b + 'B' }
  }
  return best
}
function maybeAutoScale(): void {
  if (parameterScale.value || !sizeBytes.value) return
  parameterScale.value = computeScale(sizeBytes.value, quantBits.value)
}
watch([sizeBytes, quantBits], maybeAutoScale)

/** 模型 ID 变更：同步名称（未手改）并提取系列（未手选）。 */
watch(revision, () => {
  duplicateModel.value = null
  if (needsRepo.value && isRepoShape(repoId.value)) void checkExisting()
})

watch(repoId, (v) => {
  if (!nameEdited.value) name.value = v
  if (!familyEdited.value) family.value = v ? extractFamily(v) : ''
  duplicateModel.value = null
  metaLoaded.value = false
  if (metaTimer) clearTimeout(metaTimer)
  if (!needsRepo.value || !isRepoShape(v)) return
  metaTimer = setTimeout(() => {
    void onQuerySource(true)
    void checkExisting()
  }, 600)
})

onBeforeUnmount(() => { if (metaTimer) clearTimeout(metaTimer) })

/** 参数档位与文件大小的启发式一致性提示。 */
const scaleWarning = computed(() => {
  if (!sizeBytes.value || !parameterScale.value) return ''
  const m = /^(\d+(?:\.\d+)?)\s*B/i.exec(parameterScale.value)
  if (!m) return ''
  const billion = Number(m[1])
  if (!billion) return ''
  const expected = billion * 2 * 1024 * 1024 * 1024
  if (sizeBytes.value < expected * 0.15) return tt('baseModel.scaleTooSmall', '文件大小明显小于该参数档位的预期')
  if (sizeBytes.value > expected * 4) return tt('baseModel.scaleTooLarge', '文件大小明显大于该参数档位的预期')
  return ''
})

/** GGUF 需指定量化。 */
const quantRequired = computed(() => weightFormat.value === 'gguf' && quantFormat.value === 'none')
const quantError = computed(() => touched.value && quantRequired.value ? tt('baseModel.quantRequired', 'GGUF 需选择量化方法') : '')

async function submit(pullAfter = false): Promise<void> {
  touched.value = true
  if (needsRepo.value) {
    await checkExisting()
    if (duplicateModel.value) return
  }
  if (!valid.value) return
  submitting.value = true
  try {
    const model = await createBaseModel({
      name: name.value.trim(),
      family: family.value || undefined,
      provider: provider.value.trim() || undefined,
      parameterScale: parameterScale.value.trim() || undefined,
      source: source.value,
      sourceRepoId: needsRepo.value ? repoId.value.trim() : undefined,
      sourceRevision: revision.value.trim() || undefined,
      weightFormat: weightFormat.value || undefined,
      quantFormat: quantFormat.value || undefined,
      quantBits: quantBits.value !== 'none' ? quantBits.value : undefined,
      sizeBytes: sizeBytes.value || undefined,
      licenseType: licenseType.value || undefined,
      licenseCommercialOk: commercialOk.value,
      contextLength: contextLength.value || undefined,
      mirrorEndpoint: mirrorEndpoint.value.trim() || undefined,
      tags: tags.value.length ? tags.value : undefined,
      modality: autoModality.value || undefined,
      taskType: autoTaskType.value || undefined,
      description: description.value.trim() || undefined,
      parameterCount: parameterCount.value || undefined,
      numLayers: numLayers.value || undefined,
      numKvHeads: numKvHeads.value || undefined,
      headDim: headDim.value || undefined,
      hiddenSize: hiddenSize.value || undefined,
      tokenizer: tokenizer.value.trim() || undefined
    })
    draft.clear()
    toast.success(tt('baseModel.registerSuccess', '基座模型注册成功'))
    if (pullAfter && needsRepo.value) {
      try {
        const { taskId } = await pullBaseModel(model.id, {
          source: source.value === 'hf' ? 'hf' : 'modelscope',
          repoId: repoId.value.trim(),
          revision: revision.value.trim() || undefined,
          pullerNodeId: pullerNodeId.value === 'auto' ? undefined : pullerNodeId.value
        })
        emit('success', model, taskId)
        return
      } catch (e) {
        toast.error((e as Error).message || tt('baseModel.pullCreateFailed', '模型已注册，但拉取任务创建失败'))
      }
    }
    emit('success', model)
  } catch (e) {
    toast.error((e as Error).message || tt('baseModel.registerError', '注册失败'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('baseModel.create', '注册基座模型')" :busy="submitting" width="620px" @close="emit('close')">
          <div class="dialog__body">
            <section class="form-block">
              <h4 class="section-title">{{ tt('baseModel.secBasic', '基础信息') }}</h4>
              <div class="grid2">
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.source', '模型源仓') }}</span>
                  <div class="role-row">
                    <component :is="currentSource.icon" :size="18" />
                    <select v-model="source" class="field__control">
                      <option v-for="s in sources" :key="s.value" :value="s.value">{{ s.label }}</option>
                    </select>
                  </div>
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.querySource', '查询源站') }}</span>
                  <button type="button" class="field__control btn-query" :disabled="querying || !needsRepo" @click="onQuerySource()">
                    {{ querying ? tt('baseModel.querying', '查询中…') : tt('baseModel.querySource', '查询源站') }}
                  </button>
                </label>
              </div>
              <div class="grid2">
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.repoLabel', '模型 ID') }}<template v-if="needsRepo"> *</template></span>
                  <input v-model="repoId" class="field__control" :class="{ 'is-error': repoError }" placeholder="deepseek-ai/DeepSeek-V4.1-Flash" @blur="touched = true; loadRefs(); checkExisting()" />
                  <span v-if="repoError" class="field__error">{{ repoError }}</span>
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.version', '版本') }}</span>
                  <select v-if="revisions.length" v-model="revision" class="field__control">
                    <option v-for="r in revisions" :key="r" :value="r">{{ r }}</option>
                  </select>
                  <input v-else v-model="revision" class="field__control" placeholder="main" />
                  <span v-if="loadingRefs" class="field__note">{{ tt('baseModel.loadingRefs', '加载版本…') }}</span>
                </label>
              </div>
              <div class="grid2">
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.name', '模型名称') }} *</span>
                  <input ref="nameInput" v-model="name" class="field__control" :class="{ 'is-error': nameError }" placeholder="deepseek-ai/DeepSeek-V4.1-Flash" @input="nameEdited = true" @blur="touched = true" />
                  <span v-if="nameError" class="field__error">{{ nameError }}</span>
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.family', '模型系列') }} <em>{{ tt('baseModel.optional', '选填') }}</em></span>
                  <select v-model="family" class="field__control" @change="familyEdited = true">
                    <option value="">—</option>
                    <option v-for="f in families" :key="f" :value="f">{{ f }}</option>
                  </select>
                </label>
              </div>
              <label class="field">
                <span class="field__label">{{ tt('baseModel.provider', '提供方') }} <em>{{ tt('baseModel.optional', '选填') }}</em></span>
                <input v-model="provider" class="field__control" placeholder="deepseek-ai" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('baseModel.sourceUrl', '镜像地址') }}</span>
                <input class="field__control" :value="sourceUrl" readonly :placeholder="tt('baseModel.sourceUrlHint', '填写模型 ID 后自动生成')" />
              </label>
              <span v-if="metaNote" class="field__note">{{ metaNote }}</span>
              <div v-if="metaLoaded" class="meta-preview">
                <span>{{ tt('baseModel.parameterScale', '参数档位') }}: <b>{{ parameterScale || '-' }}</b></span>
                <span>{{ tt('baseModel.contextLength', '上下文长度') }}: <b>{{ contextLength || '-' }}</b></span>
                <span>{{ tt('baseModel.weightFormat', '权重格式') }}: <b>{{ weightFormat || '-' }}</b></span>
                <span>{{ tt('baseModel.size', '文件大小') }}: <b>{{ formatSize(sizeBytes) }}</b></span>
                <span v-if="tags.length">{{ tt('baseModel.tags', '标签') }}: <b>{{ tags.slice(0, 3).join(', ') }}</b></span>
              </div>
              <div v-if="duplicateModel" class="duplicate-card">
                <div>
                  <b>{{ tt('baseModel.duplicateTitle', '该来源仓库已注册') }}</b>
                  <p>{{ duplicateModel.name }} · {{ duplicateModel.status }}</p>
                </div>
                <div class="duplicate-card__actions">
                  <button type="button" class="link" @click="openExisting">{{ tt('baseModel.openExisting', '打开已有') }}</button>
                  <button type="button" class="link" @click="repullExisting">{{ tt('baseModel.repullExisting', '重新拉取') }}</button>
                </div>
              </div>
              <span v-else-if="checkingExisting" class="field__note">{{ tt('common.loading', '加载中...') }}</span>
            </section>

            <button type="button" class="advanced__toggle advanced__toggle--inline" @click="advancedOpen = !advancedOpen">
              <PhCaretRight :size="14" :class="{ 'is-open': advancedOpen }" />
              {{ advancedOpen ? tt('baseModel.collapseMore', '收起更多信息') : tt('baseModel.expandMore', '更多规格与合规信息') }}
            </button>

            <section v-show="advancedOpen" class="form-block">
              <h4 class="section-title">{{ tt('baseModel.secSpec', '模型规格') }}</h4>
              <div class="grid2">
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.parameterScale', '参数档位') }}</span>
                  <input v-model="parameterScale" class="field__control" list="param-scales" placeholder="7B" />
                  <datalist id="param-scales"><option v-for="s in parameterScales" :key="s" :value="s" /></datalist>
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.size', '文件大小') }}</span>
                  <input class="field__control" :value="formatSize(sizeBytes)" readonly />
                </label>
              </div>
              <label class="field">
                <span class="field__label">{{ tt('baseModel.contextLength', '上下文长度') }}</span>
                <input v-model.number="contextLength" class="field__control" type="number" min="1" placeholder="32768" />
              </label>
              <span v-if="scaleWarning" class="field__warn">{{ scaleWarning }}</span>
            </section>

            <section v-show="advancedOpen" class="form-block">
              <h4 class="section-title">{{ tt('baseModel.secFormat', '格式与量化') }}</h4>
              <div class="grid2">
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.quantization', '量化方法') }}</span>
                  <select v-model="quantFormat" class="field__control" :class="{ 'is-error': quantError }">
                    <option v-for="q in quantOptions" :key="q.value" :value="q.value">{{ q.label }}</option>
                  </select>
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.quantBits', '量化位') }}</span>
                  <select v-model="quantBits" class="field__control">
                    <option v-for="q in quantBitOptions" :key="q.value" :value="q.value">{{ q.label }}</option>
                  </select>
                </label>
              </div>
              <div class="grid2">
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.weightFormat', '权重格式') }}</span>
                  <select v-model="weightFormat" class="field__control">
                    <option v-for="w in weightOptions" :key="w.value" :value="w.value">{{ w.label }}</option>
                  </select>
                </label>
                <label v-if="needsRepo" class="field">
                  <span class="field__label">{{ tt('baseModel.puller', '基模拉取器') }}</span>
                  <select v-model="pullerNodeId" class="field__control">
                    <option value="auto">{{ tt('baseModel.pullerAuto', '自动分配') }}</option>
                    <option v-for="p in pullers" :key="p.nodeId" :value="p.nodeId">{{ p.nodeId }}{{ p.online ? '' : ' (离线)' }}</option>
                  </select>
                </label>
              </div>
              <span v-if="quantError" class="field__error">{{ quantError }}</span>
            </section>

            <section v-show="advancedOpen" class="form-block">
              <h4 class="section-title">{{ tt('baseModel.secMeta', '元数据与合规') }}</h4>
              <div class="grid2">
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.license', '许可证') }}</span>
                  <select v-model="licenseType" class="field__control">
                    <option v-for="l in licenseOptions" :key="l.value" :value="l.value">{{ l.label }}</option>
                  </select>
                </label>
                <label class="checkbox">
                  <input v-model="commercialOk" type="checkbox" />
                  {{ tt('baseModel.commercialOk', '可商用') }}
                </label>
              </div>
              <label class="field">
                <span class="field__label">{{ tt('baseModel.tags', '标签') }} <em>{{ tt('baseModel.optional', '选填') }}</em></span>
                <TagInput v-model="tags" :suggestions="tagsSuggestions" :placeholder="tt('baseModel.tagsPlaceholder', '输入后回车添加')" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('baseModel.description', '描述') }} <em>{{ tt('baseModel.optional', '选填') }}</em></span>
                <textarea v-model="description" class="field__control field__control--area" rows="2" />
              </label>
            </section>

            <div class="advanced">
              <button type="button" class="advanced__toggle" @click="advancedOpen = !advancedOpen">
                <PhCaretRight :size="14" :class="{ 'is-open': advancedOpen }" />
                {{ tt('baseModel.advancedOptions', '高级选项') }}
              </button>
              <div v-if="advancedOpen" class="advanced__body">
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.mirror', '镜像端点') }} <em>{{ tt('baseModel.optional', '选填') }}</em></span>
                  <input v-model="mirrorEndpoint" class="field__control" placeholder="https://hf-mirror.com" />
                </label>
                <div class="grid2">
                  <label class="field"><span class="field__label">{{ tt('baseModel.paramCount', '精确参数量') }}</span><input v-model.number="parameterCount" class="field__control" type="number" min="1" /></label>
                  <label class="field"><span class="field__label">{{ tt('baseModel.numLayers', '层数') }}</span><input v-model.number="numLayers" class="field__control" type="number" min="1" /></label>
                  <label class="field"><span class="field__label">{{ tt('baseModel.numKvHeads', 'KV 头数') }}</span><input v-model.number="numKvHeads" class="field__control" type="number" min="1" /></label>
                  <label class="field"><span class="field__label">{{ tt('baseModel.headDim', '头维度') }}</span><input v-model.number="headDim" class="field__control" type="number" min="1" /></label>
                  <label class="field"><span class="field__label">{{ tt('baseModel.hiddenSize', '隐藏维') }}</span><input v-model.number="hiddenSize" class="field__control" type="number" min="1" /></label>
                  <label class="field"><span class="field__label">Tokenizer</span><input v-model="tokenizer" class="field__control" /></label>
                </div>
              </div>
            </div>
          </div>

          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button type="button" class="btn" :disabled="submitting || !valid" @click="submit(false)">
              {{ tt('baseModel.registerOnly', '仅注册') }}
            </button>
            <button v-if="needsRepo" type="button" class="btn btn--primary" :disabled="submitting || !valid" @click="submit(true)">
              {{ submitting ? tt('common.loading', '加载中...') : tt('baseModel.registerAndPull', '注册并拉取') }}
            </button>
            <button v-else type="button" class="btn btn--primary" :disabled="submitting || !valid" @click="submit(false)">
              {{ tt('baseModel.create', '注册基座模型') }}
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
  width: 620px;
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
.meta-preview { display: flex; flex-wrap: wrap; gap: var(--space-2) var(--space-4); margin-top: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.duplicate-card { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-top: var(--space-3); padding: var(--space-3); border: 1px solid var(--color-warning); border-radius: var(--radius-md); background: var(--color-warning-soft); }
.duplicate-card p { margin: 2px 0 0; color: var(--text-secondary); font-size: var(--fs-small); }
.duplicate-card__actions { display: flex; gap: var(--space-3); white-space: nowrap; }
.advanced__toggle--inline { margin: var(--space-2) 0 var(--space-3); }
.dialog__body {
  padding: var(--space-5);
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}
.role-row { display: flex; align-items: center; gap: var(--space-2); color: var(--text-primary); }
.btn-query { cursor: pointer; background: var(--bg-surface); color: var(--color-primary); border: 1px solid var(--color-primary); }
.btn-query:disabled { opacity: 0.5; cursor: not-allowed; }
.repo-row { display: flex; gap: var(--space-2); align-items: center; }
.repo-row .field__control { flex: 1; }
.btn--inline { height: var(--control-height); white-space: nowrap; }
.field__note { color: var(--color-danger); font-size: var(--fs-small); }
.form-block { border-top: 1px solid var(--border); padding-top: var(--space-3); display: flex; flex-direction: column; gap: var(--space-3); }
.form-block:first-child { border-top: none; padding-top: 0; }
.section-title { margin: 0; font-size: var(--fs-small); font-weight: 600; color: var(--text-secondary); background: var(--bg-subtle, var(--bg-surface)); padding: 4px var(--space-2); border-radius: var(--radius-sm); }
.field__label em { font-style: normal; color: var(--text-tertiary); font-size: var(--fs-small); }
.field__warn { color: var(--color-warning, #d97706); font-size: var(--fs-small); }
.dialog__footer { position: sticky; bottom: 0; background: var(--bg-elevated); }
.grid3 { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: var(--space-3); }
.grid2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-3);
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
  font-family: inherit;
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
.checkbox {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--text-secondary);
  font-size: var(--fs-body);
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
  margin-top: var(--space-3);
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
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
</style>
