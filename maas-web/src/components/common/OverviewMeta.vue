<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 概览卡（公共）：标题 + kv 槽 + 附加槽。 */
import { tt } from '@/utils/i18nText'
withDefaults(defineProps<{ title?: string }>(), { title: '' })
</script>

<template>
  <section class="panel">
    <h3 class="panel__title">{{ title || tt('images.overview', '概览') }}</h3>
    <slot name="before" />
    <dl class="kv"><slot /></dl>
    <slot name="extra" />
  </section>
</template>

<style scoped>
.panel { border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); background: var(--bg-surface); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); }
.kv { display: grid; grid-template-columns: 120px 1fr; gap: var(--space-1) var(--space-3); margin: 0; }
.kv :deep(dt) { color: var(--text-secondary); }
.kv :deep(dd) { margin: 0; word-break: break-all; }
</style>
