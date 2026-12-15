<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 数据子集编辑器：新建/编辑命名子集（train/val/test/自定义）+ 划分策略。 */
import { reactive, ref, watch } from 'vue'
import { Modal } from '@/components/common'
import { useToast } from '@/composables/useToast'
import {
  createDatasetSubset, updateDatasetSubset, type DatasetSubset
} from '@/api/datasets'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ datasetId: string; subset?: DatasetSubset | null }>()
const visible = defineModel<boolean>('visible', { default: false })
const emit = defineEmits<{ saved: [] }>()
const toast = useToast()
const busy = ref(false)

const form = reactive({ name: '', kind: 'train', strategy: 'ratio', ratio: 0.9,
  directory: '', files: '' })
const kinds = ['train', 'val', 'test', 'custom']
const strategies = ['ratio', 'directory', 'manual']

watch(() => props.subset, (s) => {
  form.name = s?.name ?? ''
  form.kind = s?.kind ?? 'train'
  form.strategy = s?.strategy ?? 'ratio'
  form.ratio = s?.ratio ?? 0.9
  form.directory = ''
  form.files = ''
  if (s?.selection) {
    try {
      const selection = JSON.parse(s.selection) as { directory?: string; files?: string[] }
      form.directory = selection.directory || ''
      form.files = (selection.files || []).join('\n')
    } catch {
      form.directory = ''
      form.files = ''
    }
  }
}, { immediate: true })

async function submit(): Promise<void> {
  if (!form.name.trim()) {
    toast.error(tt('datasetSubsets.needName', '请填写子集名称'))
    return
  }
  busy.value = true
  try {
    const files = form.files.split('\n').map((v) => v.trim()).filter(Boolean)
    const body = { name: form.name.trim(), kind: form.kind, strategy: form.strategy,
      ratio: form.ratio,
      directory: form.strategy === 'directory' ? form.directory || form.name.trim() : undefined,
      selection: form.strategy === 'manual' ? { strategy: 'manual', files } : undefined }
    if (props.subset?.id) {
      await updateDatasetSubset(props.datasetId, props.subset.id, body)
    } else {
      await createDatasetSubset(props.datasetId, body)
    }
    toast.success(tt('datasetSubsets.saved', '已保存'))
    visible.value = false
    emit('saved')
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <Modal v-model:visible="visible" :title="tt('datasetSubsets.editTitle', '数据子集')" size="sm">
    <div class="form">
      <label>{{ tt('datasetSubsets.name', '名称') }}
        <input v-model="form.name" type="text" :placeholder="tt('datasetSubsets.namePh', '如 train / val / test')" />
      </label>
      <label>{{ tt('datasetSubsets.kindLabel', '类型') }}
        <select v-model="form.kind">
          <option v-for="k in kinds" :key="k" :value="k">{{ tt(`datasetSubsets.kind.${k}`, k) }}</option>
        </select>
      </label>
      <label>{{ tt('datasetSubsets.strategyLabel', '策略') }}
        <select v-model="form.strategy">
          <option v-for="s in strategies" :key="s" :value="s">{{ tt(`datasetSubsets.strategy.${s}`, s) }}</option>
        </select>
      </label>
      <label v-if="form.strategy === 'ratio'">{{ tt('datasetSubsets.ratio', '占比') }}
        <input v-model.number="form.ratio" type="number" step="0.05" min="0" max="1" />
      </label>
      <label v-if="form.strategy === 'directory'">{{ tt('datasetSubsets.directory', '源目录') }}
        <input v-model="form.directory" type="text" :placeholder="tt('datasetSubsets.directoryPh', '如 train / images')" />
      </label>
      <label v-if="form.strategy === 'manual'">{{ tt('datasetSubsets.files', '文件列表') }}
        <textarea v-model="form.files" rows="5" :placeholder="tt('datasetSubsets.filesPh', '每行一个相对路径，如 images/a.jpg')" />
      </label>
    </div>
    <template #footer>
      <button class="btn" type="button" :disabled="busy" @click="submit">{{ tt('common.save', '保存') }}</button>
    </template>
  </Modal>
</template>

<style scoped>
.form { display: flex; flex-direction: column; gap: var(--space-3); }
.form label { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.form textarea, .form input, .form select { border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); height: var(--control-height); padding: 0 var(--space-2); }
.btn { display: inline-flex; align-items: center; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--color-primary); border-radius: var(--radius-md); background: var(--color-primary); color: var(--color-text-inverse); cursor: pointer; }
</style>
