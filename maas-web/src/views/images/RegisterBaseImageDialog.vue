<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 注册基础镜像：拉取并本地化到本地仓库。 */
import { ref, watch } from 'vue'
import { registerBaseImage } from '@/api/images'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'saved'): void }>()
const toast = useToast()
const sourceRef = ref('')
const description = ref('')
const saving = ref(false)
const DRAFT_KEY = 'maas.draft.register-baseimage'
function saveDraft(): void { try { sessionStorage.setItem(DRAFT_KEY, JSON.stringify({ sourceRef: sourceRef.value, description: description.value })) } catch { /* ignore */ } }
function restoreDraft(): void {
  try {
    const raw = sessionStorage.getItem(DRAFT_KEY)
    if (raw) { const d = JSON.parse(raw); sourceRef.value = d.sourceRef || ''; description.value = d.description || '' }
    else { sourceRef.value = ''; description.value = '' }
  } catch { sourceRef.value = ''; description.value = '' }
}
watch([sourceRef, description], saveDraft)

watch(() => props.visible, (open) => { if (open) restoreDraft() })

async function submit(): Promise<void> {
  if (!sourceRef.value.trim()) {
    toast.error(tt('images.sourceRefRequired', '请填写源端镜像'))
    return
  }
  saving.value = true
  try {
    await registerBaseImage({ sourceRef: sourceRef.value.trim(), description: description.value || undefined })
    try { sessionStorage.removeItem(DRAFT_KEY) } catch { /* ignore */ }
    toast.success(tt('images.registered', '已注册并本地化'))
    emit('saved')
    emit('close')
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}
import { FormDialog } from '@/components/common'
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
      <FormDialog :title="tt('images.register', '注册基础镜像')" :busy="saving" @close="emit('close')">
        <div class="dialog__body">
          <label class="field">
            <span>{{ tt('images.sourceRef', '源端路径') }}</span>
            <input v-model="sourceRef" class="input" placeholder="docker.io/library/alpine:3.20" />
          </label>
          <label class="field">
            <span>{{ tt('images.description', '说明') }}</span>
            <input v-model="description" class="input" />
          </label>
          <p class="muted">{{ tt('images.registerHint', '将拉取并推送到本地仓库，随后自动结构检视。') }}</p>
        </div>
        <template #footer>
          <button class="btn" type="button" @click="emit('close')">{{ tt('baseModel.cancel', '取消') }}</button>
          <button class="btn btn--primary" type="button" :disabled="saving" @click="submit">{{ tt('common.confirm', '确定') }}</button>
        </template>
      </FormDialog>
    </div>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; background: rgba(0,0,0,0.4); display: flex; align-items: center; justify-content: center; z-index: 1000; }
.dialog { width: min(560px, 92vw); background: var(--bg-surface); border-radius: var(--radius-lg); border: 1px solid var(--border); }
.dialog__header { display: flex; justify-content: space-between; align-items: center; padding: var(--space-3) var(--space-4); border-bottom: 1px solid var(--border); }
.dialog__title { margin: 0; font-size: var(--fs-h4); }
.dialog__close { border: none; background: none; cursor: pointer; color: var(--text-secondary); }
.dialog__body { padding: var(--space-4); display: flex; flex-direction: column; gap: var(--space-3); }
.field { display: flex; flex-direction: column; gap: 4px; font-size: var(--fs-small); }
.input { padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: inherit; }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-2); padding: var(--space-3) var(--space-4); border-top: 1px solid var(--border); }
.muted { color: var(--text-secondary); font-size: var(--fs-small); }
</style>
