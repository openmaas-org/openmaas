<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * GpuPolicyDialog GPU 空闲卸载策略配置弹窗（M2）
 *
 * 作用域：global（全局默认；runtime/endpoint 可覆盖）。字段：idle_ttl_seconds /
 * wake_on_request / max_concurrent_wakeups，含校验与说明文案。
 */
import { ref, watch } from 'vue'
import { getGpuPolicy, updateGpuPolicy } from '@/api/gpu'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import { FormDialog } from '@/components/common'
import { useDraftFields } from '@/composables/useDraftForm'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{ (e: 'update:visible', v: boolean): void; (e: 'saved'): void }>()

const toast = useToast()
const loading = ref(false)
const saving = ref(false)
const idleTtl = ref(300)
const wakeOnRequest = ref(false)
const maxWakeups = ref(2)
const draft = useDraftFields('gpu-policy', { idleTtl, wakeOnRequest, maxWakeups })

/** 加载全局策略（无记录时后端返回内置默认）。 */
async function load(): Promise<void> {
  loading.value = true
  try {
    const p = await getGpuPolicy('global')
    idleTtl.value = p.idleTtlSeconds ?? 0
    wakeOnRequest.value = !!p.wakeOnRequest
    maxWakeups.value = p.maxConcurrentWakeups ?? 2
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

watch(
  () => props.visible,
  (v) => {
    if (v) void load().then(() => draft.restore())
  }
)

function close(): void {
  emit('update:visible', false)
}

async function save(): Promise<void> {
  const ttl = Math.max(0, Math.floor(idleTtl.value || 0))
  const max = Math.max(1, Math.floor(maxWakeups.value || 1))
  saving.value = true
  try {
    await updateGpuPolicy('global', {
      idleTtlSeconds: ttl,
      wakeOnRequest: wakeOnRequest.value,
      maxConcurrentWakeups: max
    })
    draft.clear()
    toast.success(tt('gpu.policy.saveSuccess', '策略已下发（随服务重启生效）'))
    emit('saved')
    close()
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
      <div v-if="visible" class="dialog-overlay" @mousedown.self="close">
        <FormDialog :title="tt('gpu.policy.title', 'GPU 空闲卸载策略（全局）')" :busy="loading || saving" width="460px" @close="close">
          <div class="dialog__body">
            <p v-if="loading" class="muted">{{ tt('common.loading', '加载中...') }}</p>
            <template v-else>
              <label class="field">
                <span class="field__label">
                  {{ tt('gpu.policy.idleTtl', '空闲卸载阈值') }}
                  <small class="muted">({{ tt('gpu.policy.idleTtlUnit', '秒') }})</small>
                </span>
                <input v-model.number="idleTtl" class="field__control" type="number" min="0" step="1" />
                <span class="field__hint">{{ tt('gpu.policy.idleTtlHint', '任务无请求超过此阈值后将自动卸载，释放显存') }}</span>
              </label>
              <label class="field field--row">
                <input v-model="wakeOnRequest" type="checkbox" />
                <span>{{ tt('gpu.policy.wakeOnRequest', '请求到达自动唤醒') }}</span>
              </label>
              <span class="field__hint field__hint--indent">
                {{ tt('gpu.policy.wakeOnRequestHint', '开启后请求到达时将自动唤醒 cold 端点，预计冷启动耗时 60-90 秒') }}
              </span>
              <label class="field">
                <span class="field__label">{{ tt('gpu.policy.maxConcurrentWakeups', '并发冷启动上限') }}</span>
                <input v-model.number="maxWakeups" class="field__control" type="number" min="1" step="1" />
                <span class="field__hint">{{ tt('gpu.policy.maxConcurrentWakeupsHint', '同时最多允许 N 个端点冷启动，防止显存瞬间打满') }}</span>
              </label>
            </template>
          </div>
          <template #footer>
            <button class="btn" type="button" @click="close">{{ tt('gpu.action.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" :disabled="loading || saving" @click="save">
              {{ tt('common.save', '保存') }}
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
  width: 460px;
  max-width: calc(100vw - var(--space-8));
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.dialog__header {
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--border);
}
.dialog__title {
  margin: 0;
  font-size: var(--fs-h3);
}
.dialog__body {
  padding: var(--space-5);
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
.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}
.field--row {
  flex-direction: row;
  align-items: center;
  gap: var(--space-2);
}
.field__label {
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.field__hint {
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
}
.field__hint--indent {
  margin-left: 22px;
}
.field__control {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
}
.muted {
  color: var(--text-tertiary);
}
.btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  cursor: pointer;
}
.btn--primary {
  background: var(--color-primary);
  border-color: var(--color-primary);
  color: var(--color-text-inverse);
}
.btn--primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
</style>
