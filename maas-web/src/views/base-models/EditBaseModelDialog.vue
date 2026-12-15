<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * EditBaseModelDialog 基座模型元数据补填/编辑。
 *
 * 来源、仓库、版本、权重格式与量化在注册后锁定；其余描述性字段可修改。
 */
import { computed, ref, watch } from 'vue'
import { FormDialog } from '@/components/common'
import TagInput from '@/components/common/TagInput.vue'
import { updateBaseModel } from '@/api/baseModels'
import { useToast } from '@/composables/useToast'
import type { BaseModel } from '@/api/types'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; model: BaseModel | null }>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success', model: BaseModel): void
}>()

const toast = useToast()
const name = ref('')
const family = ref('')
const provider = ref('')
const parameterScale = ref('')
const parameterCount = ref<number | undefined>(undefined)
const contextLength = ref<number | undefined>(undefined)
const numLayers = ref<number | undefined>(undefined)
const numKvHeads = ref<number | undefined>(undefined)
const headDim = ref<number | undefined>(undefined)
const hiddenSize = ref<number | undefined>(undefined)
const tokenizer = ref('')
const modality = ref('text')
const taskType = ref('')
const licenseType = ref('')
const commercialOk = ref(false)
const tags = ref<string[]>([])
const description = ref('')
const chatTemplate = ref('')
const submitting = ref(false)
const touched = ref(false)

const families = ['Qwen', 'Llama', 'DeepSeek', 'GLM', 'Mistral', 'Gemma', 'Other']
const modalities = [
  ['text', '文本'], ['image', '图像'], ['audio', '音频'], ['video', '视频'], ['multimodal', '多模态']
]
const licenses = ['apache', 'mit', 'llama', 'qwen', 'commercial', 'custom']

const nameError = computed(() => {
  if (!touched.value) return ''
  if (!name.value.trim()) return tt('baseModel.nameRequired', '请输入名称')
  if (name.value.trim().length > 128) return tt('baseModel.nameTooLong', '名称不超过 128 字符')
  return ''
})
const valid = computed(() => !!name.value.trim() && !nameError.value)

watch(
  () => props.visible,
  (open) => {
    if (!open || !props.model) return
    const m = props.model
    name.value = m.name || ''
    family.value = m.family || ''
    provider.value = m.provider || ''
    parameterScale.value = m.parameterScale || ''
    parameterCount.value = m.parameterCount
    contextLength.value = m.contextLength
    numLayers.value = m.numLayers
    numKvHeads.value = m.numKvHeads
    headDim.value = m.headDim
    hiddenSize.value = m.hiddenSize
    tokenizer.value = m.tokenizer || ''
    modality.value = m.modality || 'text'
    taskType.value = m.taskType || ''
    licenseType.value = m.license || ''
    commercialOk.value = !!m.commercialOk
    tags.value = [...(m.tags || [])]
    description.value = m.description || ''
    chatTemplate.value = m.chatTemplate || ''
    touched.value = false
    submitting.value = false
  }
)

async function submit(): Promise<void> {
  touched.value = true
  if (!props.model || !valid.value) return
  submitting.value = true
  try {
    const model = await updateBaseModel(props.model.id, {
      name: name.value.trim(),
      family: family.value || undefined,
      provider: provider.value.trim() || undefined,
      parameterScale: parameterScale.value.trim() || undefined,
      parameterCount: parameterCount.value || undefined,
      contextLength: contextLength.value || undefined,
      numLayers: numLayers.value || undefined,
      numKvHeads: numKvHeads.value || undefined,
      headDim: headDim.value || undefined,
      hiddenSize: hiddenSize.value || undefined,
      tokenizer: tokenizer.value.trim() || undefined,
      modality: modality.value,
      taskType: taskType.value.trim() || undefined,
      licenseType: licenseType.value || undefined,
      licenseCommercialOk: commercialOk.value,
      chatTemplate: chatTemplate.value.trim() || undefined,
      tags: tags.value,
      description: description.value.trim() || undefined
    })
    toast.success(tt('baseModel.metadataUpdated', '基座模型信息已更新'))
    emit('success', model)
  } catch (e) {
    toast.error((e as Error).message || tt('baseModel.updateFailed', '更新失败'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
      <FormDialog :title="tt('baseModel.editTitle', '编辑基座模型')" :subtitle="model?.name || ''" :busy="submitting" width="640px" @close="emit('close')">
        <div class="dialog__body">
          <div class="locked-card">
            <div><span>{{ tt('baseModel.source', '来源') }}</span><b>{{ model?.source || '-' }}</b></div>
            <div><span>{{ tt('baseModel.repoLabel', '仓库 ID') }}</span><b>{{ model?.sourceRepoId || '-' }}</b></div>
            <div><span>{{ tt('baseModel.version', '版本') }}</span><b>{{ model?.version || '-' }}</b></div>
            <div><span>{{ tt('baseModel.weightFormat', '权重格式') }}</span><b>{{ model?.weightFormat || '-' }}</b></div>
            <div><span>{{ tt('baseModel.quantization', '量化') }}</span><b>{{ model?.quantization || '-' }}</b></div>
            <p>{{ tt('baseModel.lockedHint', '来源、仓库、版本与格式在注册后锁定，避免与已拉取文件不一致。') }}</p>
          </div>

          <section class="form-block">
            <h4 class="section-title">{{ tt('baseModel.secBasic', '基础信息') }}</h4>
            <div class="grid2">
              <label class="field"><span class="field__label">{{ tt('baseModel.name', '模型名称') }} *</span><input v-model="name" class="field__control" :class="{ 'is-error': nameError }" @blur="touched = true" /><span v-if="nameError" class="field__error">{{ nameError }}</span></label>
              <label class="field"><span class="field__label">{{ tt('baseModel.family', '模型系列') }}</span><select v-model="family" class="field__control"><option value="">—</option><option v-for="f in families" :key="f" :value="f">{{ f }}</option></select></label>
            </div>
            <div class="grid2">
              <label class="field"><span class="field__label">{{ tt('baseModel.provider', '提供方') }}</span><input v-model="provider" class="field__control" /></label>
              <label class="field"><span class="field__label">{{ tt('baseModel.parameterScale', '参数档位') }}</span><input v-model="parameterScale" class="field__control" placeholder="7B" /></label>
            </div>
            <div class="grid2">
              <label class="field"><span class="field__label">{{ tt('baseModel.modality', '模态') }}</span><select v-model="modality" class="field__control"><option v-for="[v, l] in modalities" :key="v" :value="v">{{ l }}</option></select></label>
              <label class="field"><span class="field__label">{{ tt('baseModel.taskType', '任务类型') }}</span><input v-model="taskType" class="field__control" placeholder="text-generation" /></label>
            </div>
          </section>

          <section class="form-block">
            <h4 class="section-title">{{ tt('baseModel.secSpec', '模型规格') }}</h4>
            <div class="grid2">
              <label class="field"><span class="field__label">{{ tt('baseModel.paramCount', '精确参数量') }}</span><input v-model.number="parameterCount" class="field__control" type="number" min="1" /></label>
              <label class="field"><span class="field__label">{{ tt('baseModel.contextLength', '上下文长度') }}</span><input v-model.number="contextLength" class="field__control" type="number" min="1" /></label>
              <label class="field"><span class="field__label">{{ tt('baseModel.numLayers', '层数') }}</span><input v-model.number="numLayers" class="field__control" type="number" min="1" /></label>
              <label class="field"><span class="field__label">{{ tt('baseModel.numKvHeads', 'KV 头数') }}</span><input v-model.number="numKvHeads" class="field__control" type="number" min="1" /></label>
              <label class="field"><span class="field__label">{{ tt('baseModel.headDim', '头维度') }}</span><input v-model.number="headDim" class="field__control" type="number" min="1" /></label>
              <label class="field"><span class="field__label">{{ tt('baseModel.hiddenSize', '隐藏维') }}</span><input v-model.number="hiddenSize" class="field__control" type="number" min="1" /></label>
              <label class="field"><span class="field__label">Tokenizer</span><input v-model="tokenizer" class="field__control" /></label>
            </div>
          </section>

          <section class="form-block">
            <h4 class="section-title">{{ tt('baseModel.secMeta', '元数据与合规') }}</h4>
            <div class="grid2">
              <label class="field"><span class="field__label">{{ tt('baseModel.license', '许可证') }}</span><select v-model="licenseType" class="field__control"><option value="">—</option><option v-for="l in licenses" :key="l" :value="l">{{ l }}</option></select></label>
              <label class="checkbox"><input v-model="commercialOk" type="checkbox" />{{ tt('baseModel.commercialOk', '可商用') }}</label>
            </div>
            <label class="field"><span class="field__label">{{ tt('baseModel.tags', '标签') }}</span><TagInput v-model="tags" :suggestions="[]" :placeholder="tt('baseModel.tagsPlaceholder', '输入后回车添加')" /></label>
            <label class="field"><span class="field__label">{{ tt('baseModel.description', '描述') }}</span><textarea v-model="description" class="field__control field__control--area" rows="3" /></label>
            <label class="field"><span class="field__label">{{ tt('baseModel.chatTemplate', '对话模板') }}</span><textarea v-model="chatTemplate" class="field__control field__control--area" rows="3" /></label>
          </section>
        </div>
        <template #footer>
          <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
          <button type="button" class="btn btn--primary" :disabled="submitting || !valid" @click="submit">{{ submitting ? tt('common.loading', '加载中...') : tt('common.save', '保存') }}</button>
        </template>
      </FormDialog>
    </div>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.locked-card { padding: var(--space-3); margin-bottom: var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-muted); }
.locked-card > div { display: grid; grid-template-columns: 96px 1fr; gap: var(--space-2); font-size: var(--fs-small); margin-bottom: 4px; }
.locked-card span { color: var(--text-secondary); }
.locked-card p { margin: var(--space-2) 0 0; color: var(--text-secondary); font-size: var(--fs-caption); }

.dialog__body { padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-4); }
.form-block { display: flex; flex-direction: column; gap: var(--space-3); padding-top: var(--space-3); border-top: 1px solid var(--border); }
.form-block:first-child { padding-top: 0; border-top: none; }
.section-title { margin: 0; padding: 4px var(--space-2); border-radius: var(--radius-sm); background: var(--bg-subtle, var(--bg-surface)); color: var(--text-secondary); font-size: var(--fs-small); font-weight: 600; }
.grid2 { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: var(--space-3); }
.field { display: flex; flex-direction: column; gap: var(--space-1); min-width: 0; }
.field__label { color: var(--text-secondary); font-size: var(--fs-small); }
.field__control { width: 100%; height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); font-size: var(--fs-body); }
.field__control--area { height: auto; padding: var(--space-2) var(--space-3); font-family: inherit; resize: vertical; }
.field__control:focus { outline: none; border-color: var(--color-primary); box-shadow: 0 0 0 3px var(--focus-ring); }
.field__control.is-error { border-color: var(--color-danger); }
.field__error { color: var(--color-danger); font-size: var(--fs-small); }
.checkbox { display: inline-flex; align-items: center; gap: var(--space-2); color: var(--text-secondary); }
</style>
