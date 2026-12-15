<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU break-glass：管理员限时启用静态预留预算。 */
import { ref, watch } from 'vue'
import { closeGpuBreakGlass, getGpuBreakGlass, openGpuBreakGlass, type GpuBreakGlass } from '@/api/gpu'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import { FormDialog } from '@/components/common'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{ (e: 'update:visible', v: boolean): void; (e: 'saved'): void }>()

const toast = useToast()
const loading = ref(false)
const saving = ref(false)
const current = ref<GpuBreakGlass | null>(null)
const reason = ref('')
const budgetMb = ref(4096)
const durationSeconds = ref(900)

/** 加载当前窗口。 */
async function load(): Promise<void> {
  loading.value = true
  try {
    current.value = await getGpuBreakGlass()
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

watch(() => props.visible, (visible) => {
  if (visible) {
    reason.value = ''
    void load()
  }
})

function close(): void {
  emit('update:visible', false)
}

function remaining(iso: string): string {
  const seconds = Math.max(0, Math.round((new Date(iso).getTime() - Date.now()) / 1000))
  return seconds < 60 ? `${seconds}s` : `${Math.ceil(seconds / 60)}m`
}

/** 开启窗口。 */
async function openWindow(): Promise<void> {
  if (!reason.value.trim()) {
    toast.error(tt('gpu.breakGlass.reasonRequired', '请填写开启原因'))
    return
  }
  saving.value = true
  try {
    current.value = await openGpuBreakGlass({
      reason: reason.value.trim(),
      budgetMb: Math.max(1, Math.floor(budgetMb.value || 0)),
      durationSeconds: Math.max(1, Math.min(900, Math.floor(durationSeconds.value || 0)))
    })
    toast.success(tt('gpu.breakGlass.opened', 'break-glass 已开启'))
    emit('saved')
  } catch (error) {
    toast.error((error as Error).message)
  } finally {
    saving.value = false
  }
}

/** 提前关闭。 */
async function closeWindow(): Promise<void> {
  if (!window.confirm(tt('gpu.breakGlass.closeConfirm', '确认提前关闭 break-glass？'))) return
  saving.value = true
  try {
    await closeGpuBreakGlass('manual')
    current.value = null
    toast.success(tt('gpu.breakGlass.closed', 'break-glass 已关闭'))
    emit('saved')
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
        <FormDialog :title="tt('gpu.breakGlass.title', 'GPU break-glass')" :busy="saving" width="480px" @close="close">
          <div class="dialog__body">
            <p v-if="loading" class="muted">{{ tt('common.loading', '加载中...') }}</p>
            <template v-else-if="current">
              <div class="alert">
                <strong>{{ tt('gpu.breakGlass.active', '窗口生效中') }}</strong>
                <span>{{ current.actor }} · {{ current.reason }}</span>
              </div>
              <div class="kv">
                <span>{{ tt('gpu.breakGlass.budget', '静态预算') }}</span>
                <strong>{{ current.usedMb }} / {{ current.budgetMb }} MiB</strong>
                <span>{{ tt('gpu.breakGlass.expires', '剩余') }}</span>
                <strong>{{ remaining(current.expiresAt) }}</strong>
              </div>
              <p class="hint">{{ tt('gpu.breakGlass.activeHint', '窗口内新租约仍校验实际 free，只允许使用静态预留预算。') }}</p>
              <button class="btn btn--danger" type="button" :disabled="saving" @click="closeWindow">
                {{ tt('gpu.breakGlass.close', '提前关闭') }}
              </button>
            </template>
            <template v-else>
              <p class="hint">{{ tt('gpu.breakGlass.hint', '仅在明确故障场景使用；窗口最多 15 分钟，所有操作写入审计。') }}</p>
              <label class="field">
                <span class="field__label">{{ tt('gpu.breakGlass.reason', '原因') }}</span>
                <input v-model="reason" class="field__control" :placeholder="tt('gpu.breakGlass.reasonPlaceholder', '例如：GPU Governor 故障演练')" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('gpu.breakGlass.budgetMb', '静态预算（MiB）') }}</span>
                <input v-model.number="budgetMb" class="field__control" type="number" min="1" max="8192" step="512" />
              </label>
              <label class="field">
                <span class="field__label">{{ tt('gpu.breakGlass.duration', '有效时长') }}</span>
                <select v-model.number="durationSeconds" class="field__control">
                  <option :value="300">5 {{ tt('gpu.breakGlass.minutes', '分钟') }}</option>
                  <option :value="600">10 {{ tt('gpu.breakGlass.minutes', '分钟') }}</option>
                  <option :value="900">15 {{ tt('gpu.breakGlass.minutes', '分钟') }}</option>
                </select>
              </label>
              <button class="btn btn--primary" type="button" :disabled="saving" @click="openWindow">
                {{ tt('gpu.breakGlass.open', '开启窗口') }}
              </button>
            </template>
          </div>
          <template #footer>
            <button class="btn" type="button" @click="close">{{ tt('common.close', '关闭') }}</button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog { width: 480px; max-width: calc(100vw - var(--space-8)); background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); box-shadow: var(--shadow-lg); }
.dialog__header { padding: var(--space-4) var(--space-5); border-bottom: 1px solid var(--border); }
.dialog__title { margin: 0; font-size: var(--fs-h3); }
.dialog__body { padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-3); }
.dialog__footer { display: flex; justify-content: flex-end; padding: var(--space-4) var(--space-5); border-top: 1px solid var(--border); }
.alert { display: flex; flex-direction: column; gap: var(--space-1); padding: var(--space-2) var(--space-3); border: 1px solid var(--color-danger); border-radius: var(--radius-md); color: var(--color-danger); }
.kv { display: grid; grid-template-columns: 1fr auto; gap: var(--space-2); font-size: var(--fs-small); }
.hint { margin: 0; color: var(--text-secondary); font-size: var(--fs-small); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: var(--control-height); padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.btn--danger { color: var(--color-danger); border-color: var(--color-danger); }
</style>
