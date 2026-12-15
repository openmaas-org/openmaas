<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * RegisterEvalSetDialog 注册金标集 —— 对照评测模块 第 2 步
 *
 * 金标集为 JSONL（每行 {input,expected}），存于 MinIO/对象存储，注册其 s3 地址与元数据。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { FormDialog } from '@/components/common'
import { createEvalSet } from '@/api/eval'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import { useDraftFields } from '@/composables/useDraftForm'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success'): void
}>()

const toast = useToast()

const code = ref('')
const name = ref('')
const taskType = ref('')
const version = ref(1)
const rowCount = ref<number | undefined>(undefined)
const datasetId = ref('')
const storageUri = ref('')
const checksum = ref('')
const submitting = ref(false)
const touched = ref(false)
const draft = useDraftFields('register-evalset', { code, name, taskType, version, datasetId, storageUri, checksum })

const taskTypes = ['sft', 'dpo', 'qa']

const codeError = computed(() => {
  if (!touched.value) return ''
  return code.value.trim() ? '' : tt('registerEvalSet.codeRequired', '请输入编码')
})
const nameError = computed(() => {
  if (!touched.value) return ''
  return name.value.trim() ? '' : tt('registerEvalSet.nameRequired', '请输入名称')
})
const uriError = computed(() => {
  if (!touched.value || datasetId.value.trim()) return ''
  return storageUri.value.trim() ? '' : tt('registerEvalSet.uriRequired', '请输入 JSONL 的 s3 地址或平台数据集 ID')
})
const valid = computed(
  () => !!code.value.trim() && !!name.value.trim()
    && (!!datasetId.value.trim() || !!storageUri.value.trim())
    && !codeError.value && !nameError.value && !uriError.value
)

watch(
  () => props.visible,
  (open) => {
    if (open) {
      code.value = ''
      name.value = ''
      taskType.value = ''
      version.value = 1
      rowCount.value = undefined
      datasetId.value = ''
      storageUri.value = ''
      checksum.value = ''
      touched.value = false
      submitting.value = false
      draft.restore()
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

async function submit(): Promise<void> {
  touched.value = true
  if (!valid.value) return
  submitting.value = true
  try {
    await createEvalSet({
      code: code.value.trim(),
      name: name.value.trim(),
      taskType: taskType.value || undefined,
      version: version.value,
      rowCount: rowCount.value,
      datasetId: datasetId.value.trim() || undefined,
      storageUri: storageUri.value.trim() || undefined,
      checksum: checksum.value.trim() || undefined
    })
    draft.clear()
    toast.success(tt('registerEvalSet.success', '金标集已注册'))
    emit('success')
  } catch (e) {
    toast.error((e as Error).message || tt('registerEvalSet.error', '注册失败'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('registerEvalSet.title', '注册金标集')" :busy="submitting" width="580px" @close="emit('close')">
          <div class="dialog__body">
            <div class="grid2">
              <label class="field">
                <span class="field__label">{{ tt('registerEvalSet.code', '编码') }} *</span>
                <input v-model="code" class="field__control" :class="{ 'is-error': codeError }" placeholder="finance-qa" @blur="touched = true" />
                <span v-if="codeError" class="field__error">{{ codeError }}</span>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('registerEvalSet.name', '名称') }} *</span>
                <input v-model="name" class="field__control" :class="{ 'is-error': nameError }" placeholder="金融问答金标集" @blur="touched = true" />
                <span v-if="nameError" class="field__error">{{ nameError }}</span>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('registerEvalSet.taskType', '任务类型') }}</span>
                <select v-model="taskType" class="field__control">
                  <option value="">{{ tt('common.none', '无') }}</option>
                  <option v-for="t in taskTypes" :key="t" :value="t">{{ t }}</option>
                </select>
              </label>
              <label class="field">
                <span class="field__label">{{ tt('registerEvalSet.version', '版本号') }}</span>
                <input v-model.number="version" class="field__control" type="number" min="1" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('registerEvalSet.rowCount', '样本数') }}</span>
                <input v-model.number="rowCount" class="field__control" type="number" min="0" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('registerEvalSet.checksum', 'sha256 校验和') }}</span>
                <input v-model="checksum" class="field__control" placeholder="可选" />
              </label>
            </div>

            <label class="field">
              <span class="field__label">{{ tt('registerEvalSet.datasetId', '平台数据集 ID') }}</span>
              <input v-model="datasetId" class="field__control" placeholder="优先绑定平台数据集；旧数据可留空" />
              <span class="field__hint">{{ tt('registerEvalSet.datasetIdHint', '外部数据必须先通过数据集功能导入，再填写 dataset ID') }}</span>
            </label>

            <label class="field">
              <span class="field__label">{{ tt('registerEvalSet.storageUri', 'JSONL 的 s3 地址') }}</span>
              <input v-model="storageUri" class="field__control" :class="{ 'is-error': uriError }" placeholder="s3://maas-datasets/evals/finance.jsonl" @blur="touched = true" />
              <span v-if="uriError" class="field__error">{{ uriError }}</span>
            </label>
          </div>
          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button type="button" class="btn btn--primary" :disabled="submitting || !valid" @click="submit">
              {{ submitting ? tt('common.loading', '加载中...') : tt('registerEvalSet.submit', '注册') }}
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
  width: 580px;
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
