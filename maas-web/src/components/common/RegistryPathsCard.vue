<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 仓库路径卡：源端/本地/拉取命令 + 本地可用/架构（复用 RegistryProbeBadge）。 */
import CopyButton from './CopyButton.vue'
import RegistryProbeBadge from './RegistryProbeBadge.vue'
import { tt } from '@/utils/i18nText'

withDefaults(defineProps<{
  sourceRef?: string
  localRef?: string
  pullCommand?: string
  available?: boolean | null
  platforms?: string[]
  loading?: boolean
}>(), { platforms: () => [], loading: false })
</script>

<template>
  <section class="panel" id="registry-paths">
    <h3 class="panel__title">{{ tt('images.registryPaths', '仓库路径') }}</h3>
    <dl class="kv">
      <dt>{{ tt('images.sourceRef', '源端路径') }}</dt>
      <dd><span class="mono">{{ sourceRef || '—' }}</span><CopyButton :text="sourceRef" /></dd>
      <dt>{{ tt('images.localRef', '本地仓库路径') }}</dt>
      <dd><span class="mono">{{ localRef || '—' }}</span><CopyButton :text="localRef" /></dd>
      <dt>{{ tt('images.pullCommand', '拉取命令') }}</dt>
      <dd class="cmd"><code class="code">docker pull {{ pullCommand || localRef || '—' }}</code>
        <CopyButton :text="'docker pull ' + (pullCommand || localRef || '')" /></dd>
      <RegistryProbeBadge :available="available" :platforms="platforms" :loading="loading" />
    </dl>
  </section>
</template>

<style scoped>
.panel { border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); background: var(--bg-surface); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); }
.kv { display: grid; grid-template-columns: 120px 1fr; gap: var(--space-1) var(--space-3); margin: 0; }
.kv :deep(dt) { color: var(--text-secondary); }
.kv :deep(dd) { margin: 0; word-break: break-all; }
.mono { font-family: var(--font-mono, monospace); }
.cmd { display: flex; align-items: center; gap: var(--space-2); }
.code { background: var(--bg-subtle, transparent); padding: 0 4px; border-radius: var(--radius-sm); }
</style>
