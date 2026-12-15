<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * QuotaForm 配额设置：单位标注、校验、保存/重置默认。
 */
import { watch } from 'vue'
import { ref } from 'vue'
import { getAdminQuotaDefaults, type AdminQuota } from '@/api/admin'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ quota: AdminQuota | null; saving?: boolean }>()
const emit = defineEmits<{
  (e: 'save', v: { monthlyCostYuan: number; monthlyTokens: number; monthlyGpuHours: number }): void
  (e: 'reset'): void
}>()

const toast = useToast()
const costYuan = ref(0)
const tokens = ref(0)
const gpuHours = ref(0)

watch(
  () => props.quota,
  (q) => {
    if (!q) return
    costYuan.value = Number(q.quota.monthlyCostYuan)
    tokens.value = q.quota.monthlyTokens
    gpuHours.value = q.quota.monthlyGpuHours
  },
  { immediate: true }
)

function submit(): void {
  if (costYuan.value < 0 || tokens.value < 0 || gpuHours.value < 0) {
    toast.error(tt('quota.invalid', '数值需 ≥ 0'))
    return
  }
  emit('save', {
    monthlyCostYuan: costYuan.value,
    monthlyTokens: Math.floor(tokens.value),
    monthlyGpuHours: Math.floor(gpuHours.value)
  })
}

async function reset(): Promise<void> {
  const defaults = await getAdminQuotaDefaults().catch(() => ({
    monthlyCostYuan: 0, monthlyTokens: 0, monthlyGpuHours: 0
  }))
  costYuan.value = defaults.monthlyCostYuan
  tokens.value = defaults.monthlyTokens
  gpuHours.value = defaults.monthlyGpuHours
  emit('reset')
}
</script>

<template>
  <div class="panel">
    <h4 class="panel__title">{{ tt('quota.title', '配额设置') }}</h4>
    <div class="grid3">
      <label class="field">
        <span>{{ tt('quota.metric.cost', '本月成本') }}（{{ tt('quota.unitYuan', '元') }}）</span>
        <input v-model.number="costYuan" type="number" min="0" step="0.01" class="control" />
      </label>
      <label class="field">
        <span>{{ tt('quota.metric.tokens', 'Token') }}（{{ tt('quota.unitTokens', '个') }}）</span>
        <input v-model.number="tokens" type="number" min="0" class="control" />
      </label>
      <label class="field">
        <span>{{ tt('quota.metric.gpuHours', 'GPU 小时') }}（{{ tt('quota.unitHours', '小时') }}）</span>
        <input v-model.number="gpuHours" type="number" min="0" class="control" />
      </label>
    </div>
    <div class="actions">
      <button class="btn" type="button" @click="reset">{{ tt('quota.resetDefault', '重置默认') }}</button>
      <button class="btn btn--primary" type="button" :disabled="saving" @click="submit">
        {{ saving ? tt('quota.refreshing', '处理中...') : tt('quota.save', '保存') }}
      </button>
    </div>
  </div>
</template>

<style scoped>
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h3); }
.grid3 { display: grid; grid-template-columns: repeat(3, 1fr); gap: var(--space-3); }
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.actions { display: flex; gap: var(--space-2); margin-top: var(--space-3); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.6; cursor: not-allowed; }
</style>
