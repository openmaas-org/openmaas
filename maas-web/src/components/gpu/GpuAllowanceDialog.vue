<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 设备级未纳管基线设置。 */
import { ref, watch } from 'vue'
import { setGpuAllowance } from '@/api/gpu'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import { FormDialog } from '@/components/common'

const props = defineProps<{
  visible: boolean
  nodeId: string
  deviceIndex: number
  currentMb: number
}>()
const emit = defineEmits<{ (e: 'update:visible', v: boolean): void; (e: 'saved'): void }>()

const toast = useToast()
const allowanceMb = ref(0)
const reason = ref('')
const saving = ref(false)

watch(() => props.visible, (visible) => {
  if (visible) {
    allowanceMb.value = Number(props.currentMb || 0)
    reason.value = ''
  }
})

function close(): void {
  emit('update:visible', false)
}

async function save(): Promise<void> {
  if (!reason.value.trim()) {
    toast.error(tt('gpu.allowance.reasonRequired', '请填写设置原因'))
    return
  }
  saving.value = true
  try {
    await setGpuAllowance(props.nodeId, props.deviceIndex, allowanceMb.value, reason.value.trim())
    toast.success(tt('gpu.allowance.saved', '设备基线已更新'))
    emit('saved')
    close()
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="close">
        <FormDialog :title="tt('gpu.allowance.title', '设备未纳管基线')" :busy="saving" width="460px" @close="close">
          <div class="dialog__body">
            <p class="hint">
              {{ tt('gpu.allowance.hint', '仅用于管理员确认的 iGPU/系统保留；不会隐藏容器级未纳管进程。设为 0 可清除。') }}
            </p>
            <label class="field">
              <span class="field__label">{{ tt('gpu.allowance.mb', '基线（MiB）') }}</span>
              <input v-model.number="allowanceMb" class="field__control" type="number" min="0" step="256" />
            </label>
            <label class="field">
              <span class="field__label">{{ tt('gpu.allowance.reason', '原因') }}</span>
              <input v-model="reason" class="field__control" :placeholder="tt('gpu.allowance.reasonPlaceholder', '例如：Jetson iGPU 系统保留')" />
            </label>
            <div class="current">
              {{ tt('gpu.allowance.current', '当前') }}：{{ currentMb }} MiB · {{ nodeId }} / GPU {{ deviceIndex }}
            </div>
          </div>
          <template #footer>
            <button class="btn" type="button" @click="close">{{ tt('common.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" :disabled="saving" @click="save">
              {{ tt('common.save', '保存') }}
            </button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; z-index: 1400; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog { width: 460px; max-width: calc(100vw - var(--space-8)); background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); box-shadow: var(--shadow-lg); }
.dialog__header { padding: var(--space-4) var(--space-5); border-bottom: 1px solid var(--border); }
.dialog__title { margin: 0; font-size: var(--fs-h3); }
.dialog__body { padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-3); }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-3); padding: var(--space-4) var(--space-5); border-top: 1px solid var(--border); }
.hint { margin: 0; color: var(--text-secondary); font-size: var(--fs-small); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { color: var(--text-secondary); font-size: var(--fs-small); }
.field__control { height: var(--control-height); padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.current { color: var(--text-tertiary); font-size: var(--fs-caption); }
</style>
