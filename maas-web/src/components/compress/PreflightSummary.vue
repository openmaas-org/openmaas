<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 共享预检摘要：结构化展示阻断/警告。 */
import { computed } from 'vue'
import { tt } from '@/utils/i18nText'

interface Issue {
  code?: string
  message: string
  severity: 'error' | 'warning'
  stepKey?: string
  edgeKey?: string
}

const props = withDefaults(defineProps<{
  issues: Issue[]
  valid?: boolean
  checking?: boolean
  checked?: boolean
  compact?: boolean
}>(), { valid: true, checking: false, checked: false, compact: false })

const emit = defineEmits<{ (e: 'focus', issue: Issue): void }>()
const errors = computed(() => props.issues.filter((i) => i.severity === 'error').length)
const warnings = computed(() => props.issues.filter((i) => i.severity === 'warning').length)
</script>

<template>
  <section class="preflight-summary" :class="{ 'is-compact': compact }" aria-live="polite">
    <div class="preflight-summary__head">
      <strong>{{ tt('compressPreflight.title', '预检') }}</strong>
      <span v-if="checking" class="hint">{{ tt('compressPreflight.checking', '检查中...') }}</span>
      <span v-else-if="checked && valid && !issues.length" class="ok">{{ tt('compressPreflight.ok', '可执行') }}</span>
      <span v-else-if="errors" class="bad">{{ tt('compressPreflight.errors', '{count} 个阻断项', { count: errors }) }}</span>
      <span v-else-if="warnings" class="warn">{{ tt('compressPreflight.warnings', '{count} 个警告', { count: warnings }) }}</span>
    </div>
    <button v-for="(issue, index) in issues" :key="`${issue.code || 'issue'}-${index}`"
      class="preflight-summary__issue" type="button" @click="emit('focus', issue)">
      <span :class="['dot', `is-${issue.severity}`]"></span>
      <span>{{ issue.message }}</span>
      <span v-if="issue.stepKey" class="target">{{ issue.stepKey }}</span>
      <span v-if="issue.edgeKey" class="target">{{ issue.edgeKey }}</span>
    </button>
  </section>
</template>

<style scoped>
.preflight-summary { border: 1px solid var(--border); border-radius: var(--radius-md); padding: 8px 10px; background: var(--bg-surface); }
.preflight-summary.is-compact { padding: 6px 8px; }
.preflight-summary__head { display: flex; align-items: center; gap: 8px; }
.preflight-summary__issue { display: flex; width: 100%; align-items: center; gap: 6px; margin-top: 6px; padding: 0; border: 0; background: transparent; color: var(--text-primary); text-align: left; cursor: pointer; font-size: var(--fs-small); }
.dot { width: 7px; height: 7px; border-radius: 50%; background: var(--color-warning); flex: none; }
.dot.is-error { background: var(--color-danger); }
.hint, .target { color: var(--text-tertiary); font-size: var(--fs-caption); }
.target { margin-left: auto; font-family: ui-monospace, monospace; }
.ok { color: var(--color-success); font-size: var(--fs-small); }
.bad { color: var(--color-danger); font-size: var(--fs-small); }
.warn { color: var(--color-warning); font-size: var(--fs-small); }
</style>
