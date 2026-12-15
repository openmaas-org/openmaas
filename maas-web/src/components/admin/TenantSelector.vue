<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * TenantSelector 租户选择器（平台管理员下拉；租户管理员只读显示本租户名）。
 */
import { onMounted, ref } from 'vue'
import { listTenantOptions, type AdminTenantOption } from '@/api/admin'
import { tt } from '@/utils/i18nText'

defineProps<{ modelValue: string }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: string): void; (e: 'change'): void }>()

const options = ref<AdminTenantOption[]>([])

onMounted(async () => {
  options.value = await listTenantOptions().catch(() => [])
})

function onChange(e: Event): void {
  emit('update:modelValue', (e.target as HTMLSelectElement).value)
  emit('change')
}
</script>

<template>
  <label class="field">
    <span class="field__label">{{ tt('quota.tenant', '租户') }}</span>
    <select v-if="options.length > 1" class="control" :value="modelValue" @change="onChange">
      <option v-for="o in options" :key="o.id" :value="o.id">{{ o.name }}</option>
    </select>
    <span v-else class="control control--static">
      {{ options[0]?.name || tt('quota.tenantSelf', '当前租户') }}
    </span>
  </label>
</template>

<style scoped>
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.field__label { font-size: var(--fs-caption); color: var(--text-tertiary); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); min-width: 200px; }
.control--static { display: inline-flex; align-items: center; background: var(--bg-muted); color: var(--text-secondary); }
</style>
