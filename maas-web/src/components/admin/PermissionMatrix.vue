<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * PermissionMatrix 权限矩阵：模块 × 操作 复选，v-model 为权限 JSON 字符串。
 */
import { computed, onMounted, ref, watch } from 'vue'
import { getPermissionCatalog } from '@/api/admin'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ modelValue: string; readonly?: boolean }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: string): void }>()

const catalog = ref<Record<string, string[]>>({})
const selected = ref<Record<string, string[]>>({})

function parse(value: string): Record<string, string[]> {
  try {
    const parsed = JSON.parse(value || '{}')
    return parsed && typeof parsed === 'object' ? parsed : {}
  } catch {
    return {}
  }
}

watch(
  () => props.modelValue,
  (v) => {
    selected.value = parse(v)
  },
  { immediate: true }
)

onMounted(async () => {
  catalog.value = await getPermissionCatalog().catch(() => ({}))
})

function toggle(module: string, action: string): void {
  const list = selected.value[module] ?? []
  const next = list.includes(action) ? list.filter((a) => a !== action) : [...list, action]
  const updated = { ...selected.value, [module]: next }
  selected.value = updated
  emit('update:modelValue', JSON.stringify(updated))
}

const has = (module: string, action: string): boolean => (selected.value[module] ?? []).includes(action)
const modules = computed(() => Object.entries(catalog.value))
</script>

<template>
  <div class="matrix">
    <div v-for="[module, actions] in modules" :key="module" class="matrix__row">
      <span class="matrix__module">{{ tt(`admin.permission.${module}`, module) }}</span>
      <label v-for="a in actions" :key="a" class="matrix__item">
        <input type="checkbox" :checked="has(module, a)" :disabled="readonly" @change="toggle(module, a)" />
        {{ tt(`admin.permission.action.${a}`, a) }}
      </label>
    </div>
  </div>
</template>

<style scoped>
.matrix { display: flex; flex-direction: column; gap: var(--space-2); max-height: 320px; overflow-y: auto; }
.matrix__row { display: flex; align-items: center; gap: var(--space-3); flex-wrap: wrap; }
.matrix__module { width: 96px; font-size: var(--fs-small); color: var(--text-secondary); }
.matrix__item { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-caption); color: var(--text-primary); }
</style>
