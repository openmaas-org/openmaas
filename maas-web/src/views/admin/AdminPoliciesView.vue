<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AdminPoliciesView GPU 策略（代理 scheduler-service）。
 */
import { onMounted, ref } from 'vue'
import { getAdminGpuPolicy, updateAdminGpuPolicy } from '@/api/admin'
import { useToast } from '@/composables/useToast'
import { isPlatformAdmin } from '@/utils/authRole'
import { tt } from '@/utils/i18nText'

const toast = useToast()
const scopes = ['global', 'runtime', 'endpoint']
const scope = ref('global')
const scopeKey = ref('model-server')
const tenantId = ref('0')
const idleTtlSeconds = ref(0)
const wakeOnRequest = ref(false)
const maxConcurrentWakeups = ref(2)
const unfreeTraining = ref(false)
const loading = ref(false)

async function load(): Promise<void> {
  loading.value = true
  try {
    const p = await getAdminGpuPolicy(scope.value, scope.value === 'global' ? undefined : scopeKey.value, tenantId.value)
    idleTtlSeconds.value = p.idleTtlSeconds ?? 0
    wakeOnRequest.value = !!p.wakeOnRequest
    maxConcurrentWakeups.value = p.maxConcurrentWakeups ?? 2
    unfreeTraining.value = !!p.unfreeTraining
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

async function save(): Promise<void> {
  try {
    await updateAdminGpuPolicy(scope.value, {
      scopeKey: scope.value === 'global' ? undefined : scopeKey.value,
      idleTtlSeconds: Math.max(0, Math.floor(idleTtlSeconds.value)),
      wakeOnRequest: wakeOnRequest.value,
      maxConcurrentWakeups: Math.max(1, Math.floor(maxConcurrentWakeups.value)),
      unfreeTraining: unfreeTraining.value
    }, tenantId.value)
    toast.success(tt('common.save', '保存'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

onMounted(load)
</script>

<template>
  <div class="form">
    <div class="grid2">
      <label class="field">
        <span>{{ tt('admin.policy.scope', '作用域') }}</span>
        <select v-model="scope" class="control" @change="load">
          <option v-for="s in scopes" :key="s" :value="s">{{ s }}</option>
        </select>
      </label>
      <label v-if="scope !== 'global'" class="field">
        <span>{{ tt('admin.policy.scopeKey', '范围键') }}</span>
        <input v-model="scopeKey" class="control" @change="load" />
      </label>
    </div>
    <label v-if="isPlatformAdmin()" class="field"><span>{{ tt('admin.assistant.tenantId', '租户 ID') }}</span><input v-model="tenantId" class="control" @change="load" /></label>
    <label class="field"><span>{{ tt('admin.policy.idleTtl', '空闲卸载阈值（秒）') }}</span><input v-model.number="idleTtlSeconds" type="number" min="0" class="control" /></label>
    <label class="field checkbox"><input v-model="wakeOnRequest" type="checkbox" /> {{ tt('admin.policy.wakeOnRequest', '请求到达自动唤醒') }}</label>
    <label class="field"><span>{{ tt('admin.policy.maxWakeups', '并发冷启动上限') }}</span><input v-model.number="maxConcurrentWakeups" type="number" min="1" class="control" /></label>
    <label class="field checkbox"><input v-model="unfreeTraining" type="checkbox" /> {{ tt('admin.policy.unfreeTraining', '允许释放训练显存') }}</label>
    <div class="actions">
      <button class="btn btn--primary" type="button" :disabled="loading" @click="save">{{ tt('common.save', '保存') }}</button>
    </div>
  </div>
</template>

<style scoped>
.form { display: flex; flex-direction: column; gap: var(--space-4); max-width: 520px; }
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.field.checkbox { flex-direction: row; align-items: center; gap: var(--space-2); color: var(--text-primary); }
.grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-4); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.actions { display: flex; gap: var(--space-3); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
</style>
