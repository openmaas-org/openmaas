<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 配方 schema 驱动的超参表单（ADR-0014 / D6）。 */
import { computed } from 'vue'
import type { HyperparamSpec } from '@/api/training'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  schema: Record<string, HyperparamSpec>
  modelValue: Record<string, unknown>
  method: string
}>()
const emit = defineEmits<{ (e: 'update:modelValue', v: Record<string, unknown>): void }>()

const GROUPS: Array<{ key: string; label: string }> = [
  { key: 'basic', label: '基础' },
  { key: 'optimizer', label: '优化器' },
  { key: 'peft', label: 'PEFT' },
  { key: 'evaluation', label: '评估' },
  { key: 'compression', label: '压缩' },
  { key: 'advanced', label: '高级' }
]

function applicable(spec: HyperparamSpec): boolean {
  const vw = spec.visibleWhen
  if (!vw || vw.field !== 'method') return true
  if ('equals' in vw) return String(vw.equals) === props.method
  if (Array.isArray(vw.in)) return vw.in.map(String).includes(String(props.method))
  return true
}
function label(key: string, spec: HyperparamSpec): string {
  return spec.i18nKey ? tt(spec.i18nKey, spec.label || key) : (spec.label || key)
}

const grouped = computed(() => {
  const map: Record<string, Array<[string, HyperparamSpec]>> = {}
  for (const [key, spec] of Object.entries(props.schema)) {
    if (!applicable(spec)) continue
    const g = spec.advanced ? 'advanced' : (spec.group || 'basic')
    ;(map[g] ||= []).push([key, spec])
  }
  return GROUPS.filter((g) => map[g.key]?.length).map((g) => ({ ...g, items: map[g.key] }))
})

function setVal(key: string, v: unknown): void {
  emit('update:modelValue', { ...props.modelValue, [key]: v })
}
function numVal(key: string): string {
  const v = props.modelValue[key]
  return v === undefined || v === null ? '' : String(v)
}
function boolVal(key: string): boolean {
  return props.modelValue[key] === true
}
function enumVal(key: string): string {
  const v = props.modelValue[key]
  return v === undefined || v === null ? '' : String(v)
}
function arrVal(key: string): string {
  const v = props.modelValue[key]
  return Array.isArray(v) ? v.join(', ') : ''
}
function onArr(key: string, text: string): void {
  setVal(key, text.split(',').map((s) => s.trim()).filter(Boolean))
}
</script>

<template>
  <div v-if="grouped.length" class="hp">
    <div v-for="g in grouped" :key="g.key" class="hp__group">
      <div class="hp__group-title">{{ tt(`trainingWizard.hpGroup.${g.key}`, g.label) }}</div>
      <div class="hp__grid">
        <label v-for="[key, spec] in g.items" :key="key" class="hp__field" :title="spec.description || ''">
          <span class="hp__label">
            {{ label(key, spec) }}
            <span v-if="spec.required" class="hp__req">*</span>
            <span v-if="spec.unit" class="hp__unit">({{ spec.unit }})</span>
          </span>
          <template v-if="spec.type === 'boolean'">
            <input type="checkbox" :checked="boolVal(key)" @change="setVal(key, ($event.target as HTMLInputElement).checked)" />
          </template>
          <template v-else-if="spec.type === 'enum'">
            <select class="hp__control" :value="enumVal(key)" @change="setVal(key, ($event.target as HTMLSelectElement).value)">
              <option value="">—</option>
              <option v-for="o in spec.enum || []" :key="String(o)" :value="String(o)">{{ String(o) }}</option>
            </select>
          </template>
          <template v-else-if="spec.type === 'array'">
            <input class="hp__control" :value="arrVal(key)" placeholder="逗号分隔" @input="onArr(key, ($event.target as HTMLInputElement).value)" />
          </template>
          <template v-else-if="spec.type === 'number' || spec.type === 'integer'">
            <input
              class="hp__control"
              type="number"
              :value="numVal(key)"
              :min="spec.minimum"
              :max="spec.maximum"
              :step="spec.type === 'integer' ? 1 : 'any'"
              @input="setVal(key, ($event.target as HTMLInputElement).value === '' ? null : Number(($event.target as HTMLInputElement).value))"
            />
          </template>
          <template v-else>
            <input class="hp__control" :value="String(modelValue[key] ?? '')" @input="setVal(key, ($event.target as HTMLInputElement).value)" />
          </template>
        </label>
      </div>
    </div>
  </div>
  <p v-else class="hp__empty muted">{{ tt('trainingWizard.hpEmpty', '该配方无可调超参（自由透传）') }}</p>
</template>

<style scoped>
.hp__group { margin-bottom: var(--space-3); }
.hp__group-title { font-size: var(--fs-small); color: var(--text-tertiary); margin-bottom: var(--space-2); }
.hp__grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-2) var(--space-4); }
@media (max-width: 900px) { .hp__grid { grid-template-columns: 1fr; } }
.hp__field { display: flex; flex-direction: column; gap: 4px; font-size: var(--fs-small); }
.hp__label { color: var(--text-secondary); }
.hp__req { color: var(--color-danger); }
.hp__unit { color: var(--text-tertiary); }
.hp__control { height: 30px; padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); }
.hp__empty { font-size: var(--fs-small); }
</style>
