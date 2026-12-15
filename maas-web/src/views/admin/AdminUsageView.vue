<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AdminUsageView 计量与配额（容器）：租户选择 + 概览 + 配额 + 告警 + 明细 + 智伴入口。
 */
import { computed, onMounted, ref } from 'vue'
import { PhRobot } from '@phosphor-icons/vue'
import {
  ackAdminAlert, getAdminQuota, getAdminUsage, listAdminAlerts, refreshAdminUsage, updateAdminQuota,
  type AdminAlert, type AdminQuota, type AdminUsage
} from '@/api/admin'
import TenantSelector from '@/components/admin/TenantSelector.vue'
import QuotaOverview from '@/components/admin/QuotaOverview.vue'
import QuotaForm from '@/components/admin/QuotaForm.vue'
import AlertList from '@/components/admin/AlertList.vue'
import UsageTable from '@/components/admin/UsageTable.vue'
import { useToast } from '@/composables/useToast'
import { useAssistantStore } from '@/stores/assistant'
import { useAssistantContext } from '@/composables/useAssistantContext'
import { pageFacts } from '@/components/assistant/contextSchema'
import { tt } from '@/utils/i18nText'

const toast = useToast()
const assistant = useAssistantStore()
const tenantId = ref('0')
const quota = ref<AdminQuota | null>(null)
const usage = ref<AdminUsage | null>(null)
const alerts = ref<AdminAlert[]>([])
const saving = ref(false)
const refreshing = ref(false)

const overCount = computed(() => {
  const p = quota.value?.percent
  if (!p) return 0
  return [p.cost, p.tokens, p.gpuHours].filter((x) => x > 100).length
})

async function load(): Promise<void> {
  try {
    const [q, u, a] = await Promise.all([
      getAdminQuota(tenantId.value),
      getAdminUsage(tenantId.value),
      listAdminAlerts(tenantId.value, true)
    ])
    quota.value = q
    usage.value = u
    alerts.value = a
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function saveQuota(v: { monthlyCostYuan: number; monthlyTokens: number; monthlyGpuHours: number }): Promise<void> {
  saving.value = true
  try {
    quota.value = await updateAdminQuota(tenantId.value, v)
    toast.success(tt('quota.save', '保存'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

async function refresh(): Promise<void> {
  refreshing.value = true
  try {
    await refreshAdminUsage()
    toast.success(tt('quota.refreshed', '已刷新'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    refreshing.value = false
  }
}

async function ack(ids: string[]): Promise<void> {
  try {
    await Promise.all(ids.map((id) => ackAdminAlert(id)))
    await load()
  } catch {
    toast.error(tt('alert.partial', '部分确认失败'))
  }
}

function toggleAssistant(): void {
  if (assistant.visible) assistant.close()
  else assistant.open()
}

useAssistantContext('quota', () => {
  const p = quota.value
  return pageFacts('/admin/usage', '计量与配额', 'quota', 'list', [
    { key: 'cost_yuan', value: p?.usage.costYuan ?? 0, label: '本月成本(元)' },
    { key: 'tokens', value: p?.usage.tokens ?? 0, label: 'Token' },
    { key: 'gpu_hours', value: p?.usage.gpuHours ?? 0, label: 'GPU 小时' },
    { key: 'over_count', value: overCount.value, label: '超配项' }
  ], { overCount: overCount.value })
})

onMounted(load)
</script>

<template>
  <div>
    <div class="head">
      <TenantSelector v-model="tenantId" @change="load" />
      <span class="period">{{ tt('quota.period', '账期') }}: {{ quota?.period || '—' }}</span>
      <button class="btn" type="button" :disabled="refreshing" @click="refresh">
        {{ refreshing ? tt('quota.refreshing', '刷新中...') : tt('quota.refresh', '刷新统计') }}
      </button>
      <button class="btn btn--ghost" type="button" :title="tt('assistant.title', '智伴')" @click="toggleAssistant">
        <PhRobot :size="16" /> {{ tt('assistant.title', '智伴') }}
      </button>
    </div>

    <p v-if="overCount > 0" class="banner">
      {{ tt('alert.banner', '本租户已有 {count} 项超配', { count: overCount }) }}
    </p>

    <QuotaOverview :quota="quota" :usage="usage" />
    <QuotaForm :quota="quota" :saving="saving" @save="saveQuota" @reset="() => toast.success(tt('quota.resetDefault', '重置默认'))" />
    <AlertList :alerts="alerts" @ack="ack" @ack-all="ack(alerts.map((a) => a.id))" />
    <UsageTable :rows="usage?.records ?? []" />
  </div>
</template>

<style scoped>
.head { display: flex; align-items: flex-end; gap: var(--space-3); margin-bottom: var(--space-3); flex-wrap: wrap; }
.period { font-size: var(--fs-small); color: var(--text-tertiary); margin-left: auto; }
.banner { margin: 0 0 var(--space-3); padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--color-danger-soft); color: var(--color-danger); font-size: var(--fs-small); }
.btn { display: inline-flex; align-items: center; gap: var(--space-1); height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--ghost { color: var(--color-primary); border-color: var(--color-primary); }
.btn:disabled { opacity: 0.6; cursor: not-allowed; }
</style>
