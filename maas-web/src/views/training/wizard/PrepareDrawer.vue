<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 前置准备抽屉：缺基模/数据集时内嵌简化注册表单，完成后回填。 */
import { ref, watch } from 'vue'
import { PhX } from '@phosphor-icons/vue'
import { createBaseModel } from '@/api/baseModels'
import { registerDataset } from '@/api/datasets'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; kind: 'base-model' | 'dataset' }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'created', id: string): void }>()
const toast = useToast()

const name = ref('')
const source = ref('hf')
const repoId = ref('')
const license = ref('apache')
const modality = ref('text')
const format = ref('jsonl')
const origin = ref('local')
const busy = ref(false)

watch(() => props.visible, (v) => {
  if (v) { name.value = ''; repoId.value = ''; source.value = 'hf'; license.value = 'apache'; modality.value = 'text'; format.value = 'jsonl'; origin.value = 'local' }
})

async function submit(): Promise<void> {
  if (!name.value.trim()) { toast.error(tt('trainingWizard.nameRequired', '请输入名称')); return }
  busy.value = true
  try {
    if (props.kind === 'base-model') {
      const m = await createBaseModel({ name: name.value.trim(), source: source.value, sourceRepoId: repoId.value.trim() || undefined, licenseType: license.value })
      toast.success(tt('trainingWizard.registered', '已注册'))
      emit('created', String(m.id))
    } else {
      const d = await registerDataset({ name: name.value.trim(), modality: modality.value, format: format.value, origin: origin.value, sourceRepoId: repoId.value.trim() || undefined })
      toast.success(tt('trainingWizard.registered', '已注册'))
      emit('created', String(d.id))
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="drawer-overlay" @mousedown.self="emit('close')">
      <aside class="drawer" role="dialog" aria-modal="true">
        <header class="drawer__head">
          <h3 class="drawer__title">
            {{ kind === 'base-model'
              ? tt('trainingWizard.prepareBaseModel', '注册基座模型')
              : tt('trainingWizard.prepareDataset', '创建数据集') }}
          </h3>
          <button class="icon-btn" type="button" :aria-label="tt('common.close', '关闭')" @click="emit('close')"><PhX :size="16" weight="bold" /></button>
        </header>
        <div class="drawer__body">
          <label class="field">
            <span class="field__label">{{ tt('common.name', '名称') }} *</span>
            <input v-model="name" class="field__control" :placeholder="kind === 'base-model' ? 'openai/clip-vit-base-patch32' : 'finance-qa'" />
          </label>
          <template v-if="kind === 'base-model'">
            <label class="field">
              <span class="field__label">{{ tt('baseModel.source', '来源') }}</span>
              <select v-model="source" class="field__control">
                <option value="hf">HuggingFace</option>
                <option value="modelscope">ModelScope</option>
                <option value="local">本地</option>
              </select>
            </label>
            <label class="field">
              <span class="field__label">{{ tt('dataset.repoId', '仓库 ID') }}</span>
              <input v-model="repoId" class="field__control" placeholder="Org/Model" />
            </label>
            <label class="field">
              <span class="field__label">License</span>
              <select v-model="license" class="field__control">
                <option value="apache">Apache-2.0</option>
                <option value="mit">MIT</option>
                <option value="llama">Llama</option>
                <option value="commercial">Commercial</option>
                <option value="custom">Custom</option>
              </select>
            </label>
          </template>
          <template v-else>
            <label class="field">
              <span class="field__label">{{ tt('datasetDetail.dataType', '数据类型') }}</span>
              <select v-model="modality" class="field__control">
                <option value="text">text</option><option value="image">image</option>
                <option value="audio">audio</option><option value="video">video</option>
              </select>
            </label>
            <label class="field">
              <span class="field__label">{{ tt('datasetDetail.format', '格式') }}</span>
              <select v-model="format" class="field__control">
                <option value="jsonl">jsonl</option><option value="csv">csv</option><option value="parquet">parquet</option>
              </select>
            </label>
            <label class="field">
              <span class="field__label">{{ tt('common.source', '来源') }}</span>
              <select v-model="origin" class="field__control">
                <option value="local">本地</option><option value="hf">HuggingFace</option><option value="modelscope">ModelScope</option>
              </select>
            </label>
            <label class="field">
              <span class="field__label">{{ tt('dataset.repoId', '仓库 ID') }}</span>
              <input v-model="repoId" class="field__control" placeholder="Org/Dataset" />
            </label>
          </template>
        </div>
        <footer class="drawer__foot">
          <button class="btn" type="button" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
          <button class="btn btn--primary" type="button" :disabled="busy" @click="submit">
            {{ busy ? tt('common.loading', '处理中…') : tt('trainingWizard.register', '注册') }}
          </button>
        </footer>
      </aside>
    </div>
  </Teleport>
</template>

<style scoped>
.drawer-overlay { position: fixed; inset: 0; background: rgba(0, 0, 0, 0.35); z-index: 1000; display: flex; justify-content: flex-end; }
.drawer { width: 420px; max-width: 92vw; height: 100%; background: var(--bg-surface); border-inline-start: 1px solid var(--border); display: flex; flex-direction: column; }
.drawer__head { display: flex; align-items: center; justify-content: space-between; padding: var(--space-4); border-bottom: 1px solid var(--border); }
.drawer__title { margin: 0; font-size: var(--fs-h3); }
.drawer__body { flex: 1; overflow-y: auto; padding: var(--space-4); display: flex; flex-direction: column; gap: var(--space-3); }
.drawer__foot { display: flex; justify-content: flex-end; gap: var(--space-3); padding: var(--space-4); border-top: 1px solid var(--border); }
.field { display: flex; flex-direction: column; gap: 4px; }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: 32px; padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); }
.icon-btn { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border: none; background: transparent; color: var(--text-secondary); cursor: pointer; }
</style>
