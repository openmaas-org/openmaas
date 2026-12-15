<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 数据集元数据补填/修改：身份字段（name/source/repoId/version）锁定。 */
import { computed, ref, watch } from 'vue'
import { FormDialog } from '@/components/common'
import TagInput from '@/components/common/TagInput.vue'
import { updateDataset } from '@/api/datasets'
import { useToast } from '@/composables/useToast'
import type { Dataset } from '@/api/types'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; dataset: Dataset | null }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'success', dataset: Dataset): void }>()
const toast = useToast()

const displayName = ref('')
const description = ref('')
const taskType = ref('')
const dataType = ref('text')
const format = ref('')
const leakageGroup = ref('')
const license = ref('')
const tags = ref<string[]>([])
const schemaJson = ref('')
const saving = ref(false)

const canSave = computed(() => !saving.value)

watch(() => props.visible, (open) => {
  if (!open || !props.dataset) return
  const dataset = props.dataset
  displayName.value = dataset.displayName || ''
  description.value = dataset.description || ''
  taskType.value = dataset.taskType || ''
  dataType.value = dataset.dataType || 'text'
  format.value = dataset.format || ''
  leakageGroup.value = dataset.leakageGroup || ''
  license.value = dataset.license || ''
  tags.value = [...(dataset.tags || [])]
  schemaJson.value = ''
  saving.value = false
})

async function submit(): Promise<void> {
  if (!props.dataset || !canSave.value) return
  saving.value = true
  try {
    const updated = await updateDataset(props.dataset.id, {
      displayName: displayName.value.trim(),
      description: description.value.trim(),
      taskType: taskType.value || null,
      modality: dataType.value || null,
      format: format.value.trim() || null,
      leakageGroup: leakageGroup.value.trim(),
      licenseJson: license.value.trim() ? JSON.stringify({ license: license.value.trim() }) : '',
      tags: tags.value,
      schemaJson: schemaJson.value.trim() || null
    })
    toast.success(tt('dataset.metadataUpdated', '元数据已更新'))
    emit('success', updated)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('dataset.editTitle', '编辑数据集信息')" :subtitle="dataset?.name || ''" :busy="saving" @close="emit('close')">
          <div class="dialog__body">
            <label class="field">
              <span class="field__label">{{ tt('dataset.displayName', '显示名称') }}</span>
              <input v-model="displayName" class="field__control" />
            </label>
            <div class="grid2">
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
            </div>
            <div class="grid2">
              <label class="field">
                <span class="field__label">{{ tt('dataset.format', '文件格式') }}</span>
                <input v-model="format" class="field__control" placeholder="jsonl / parquet / csv" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('dataset.leakageGroup', '泄漏分组') }}</span>
                <input v-model="leakageGroup" class="field__control" />
              </label>
            </div>
            <div class="grid2">
              <label class="field">
                <span class="field__label">{{ tt('dataset.license', '许可证') }}</span>
                <input v-model="license" class="field__control" placeholder="Apache-2.0 / MIT" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('dataset.tags', '标签') }}</span>
                <TagInput v-model="tags" :suggestions="[]" :placeholder="tt('dataset.tagsPlaceholder', '输入后回车添加')" />
              </label>
            </div>
            <label class="field">
              <span class="field__label">{{ tt('common.description', '描述') }}</span>
              <textarea v-model="description" class="field__control field__control--area" rows="3" />
            </label>
            <label class="field">
              <span class="field__label">{{ tt('dataset.schema', 'Schema（JSON，可选）') }}</span>
              <textarea v-model="schemaJson" class="field__control field__control--area" rows="2" placeholder='{"instruction":"string"}' />
            </label>
          </div>
          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button type="button" class="btn btn--primary" :disabled="!canSave" @click="submit">{{ saving ? tt('common.loading', '保存中…') : tt('common.save', '保存') }}</button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog__body { padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-4); }
.grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-4); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.field__control--area { height: auto; padding: var(--space-2) var(--space-3); resize: vertical; }
.field__control:focus { outline: none; border-color: var(--color-primary); box-shadow: 0 0 0 3px var(--focus-ring); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--ghost { background: var(--bg-surface); }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
@media (max-width: 640px) { .grid2 { grid-template-columns: 1fr; } }
</style>
