<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 生成派生版本向导：选择操作（解压/规范化/转换/去重/脱敏/split）与参数。 */
import { computed, reactive, ref } from 'vue'
import { Modal } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { triggerDatasetTransform, type DatasetTransformOp } from '@/api/datasets'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ datasetId: string }>()
const visible = defineModel<boolean>('visible', { default: false })
const emit = defineEmits<{ done: [] }>()
const toast = useToast()

const form = reactive({
  decompress: false,
  normalize: true,
  convert: false,
  target: 'jsonl' as 'jsonl' | 'csv',
  dedup: true,
  pii: false,
  split: false,
  train: 0.9,
  val: 0.05,
  test: 0.05
})
const busy = ref(false)

const ops = computed<DatasetTransformOp[]>(() => {
  const list: DatasetTransformOp[] = []
  if (form.decompress) list.push({ type: 'decompress' })
  if (form.normalize) list.push({ type: 'normalize' })
  if (form.convert) list.push({ type: 'convert', target: form.target })
  if (form.dedup) list.push({ type: 'dedup' })
  if (form.pii) list.push({ type: 'pii' })
  if (form.split) list.push({ type: 'split', ratios: { train: form.train, val: form.val, test: form.test } })
  return list
})

async function submit(): Promise<void> {
  if (!ops.value.length) {
    toast.error(tt('datasetTransform.needOp', '请至少选择一项操作'))
    return
  }
  busy.value = true
  try {
    await triggerDatasetTransform(props.datasetId, ops.value)
    toast.success(tt('datasetTransform.started', '已提交派生处理'))
    visible.value = false
    emit('done')
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <Modal v-model:visible="visible" :title="tt('datasetTransform.title', '生成派生版本')" size="md">
    <p class="hint muted">{{ tt('datasetTransform.hint', '原始数据不可变，将产出新的数据集版本') }}</p>
    <div class="ops">
      <label><input v-model="form.decompress" type="checkbox" /> {{ tt('datasetTransform.decompress', '解压压缩包') }}</label>
      <label><input v-model="form.normalize" type="checkbox" /> {{ tt('datasetTransform.normalize', '编码/换行规范化') }}</label>
      <label><input v-model="form.convert" type="checkbox" /> {{ tt('datasetTransform.convert', '格式转换') }}
        <select v-model="form.target" :disabled="!form.convert">
          <option value="jsonl">JSONL</option>
          <option value="csv">CSV</option>
        </select>
      </label>
      <label><input v-model="form.dedup" type="checkbox" /> {{ tt('datasetTransform.dedup', '精确去重') }}</label>
      <label><input v-model="form.pii" type="checkbox" /> {{ tt('datasetTransform.pii', 'PII 脱敏') }}</label>
      <label><input v-model="form.split" type="checkbox" /> {{ tt('datasetTransform.split', '切分 train/val/test') }}</label>
    </div>
    <div v-if="form.split" class="ratios">
      <label>train <input v-model.number="form.train" type="number" step="0.05" min="0" max="1" /></label>
      <label>val <input v-model.number="form.val" type="number" step="0.05" min="0" max="1" /></label>
      <label>test <input v-model.number="form.test" type="number" step="0.05" min="0" max="1" /></label>
    </div>
    <template #footer>
      <button class="btn" type="button" :disabled="busy" @click="submit">{{ tt('datasetTransform.submit', '开始派生') }}</button>
    </template>
  </Modal>
</template>

<style scoped>
.hint { font-size: var(--fs-small); margin: 0 0 var(--space-3); }
.ops { display: flex; flex-direction: column; gap: var(--space-2); }
.ops label { display: flex; align-items: center; gap: var(--space-2); font-size: var(--fs-small); }
.ops select { border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); }
.ratios { display: flex; gap: var(--space-3); margin-top: var(--space-3); font-size: var(--fs-small); }
.ratios input { width: 72px; }
.btn { display: inline-flex; align-items: center; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--color-primary); border-radius: var(--radius-md); background: var(--color-primary); color: var(--color-text-inverse); cursor: pointer; }
</style>
