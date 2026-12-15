<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/**
 * 本地探测徽标：本地可用（检测中/可用/不可用）+ 支持架构 chips。
 * 作为 <dl> 片段使用（渲染 dt/dd 两行）。
 */
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{
  available?: boolean | null
  platforms?: string[]
  loading?: boolean
}>(), { platforms: () => [], loading: false })

const loading = () => props.loading || props.available == null
</script>

<template>
  <dt>{{ tt('images.localAvailable', '本地可用') }}</dt>
  <dd>
    <span v-if="loading()" class="rp__pull">{{ tt('images.checking', '检测中') }}</span>
    <span v-else class="rp__pull" :class="props.available ? 'rp--ok' : 'rp--bad'">
      {{ props.available ? tt('images.available', '可用') : tt('images.unavailable', '不可用') }}
    </span>
  </dd>
  <dt>{{ tt('images.localPlatforms', '支持架构') }}</dt>
  <dd>
    <span v-for="p in (props.platforms || [])" :key="p" class="rp__chip">{{ p }}</span>
    <span v-if="loading()" class="muted">…</span>
    <span v-else-if="!(props.platforms || []).length" class="muted">—</span>
  </dd>
</template>

<style scoped>
.rp__pull { display: inline-flex; align-items: center; padding: 0 6px; border-radius: 999px; border: 1px solid var(--border); font-size: var(--fs-small); color: var(--text-secondary); }
.rp--ok { color: var(--color-success); border-color: var(--color-success); }
.rp--bad { color: var(--color-danger); border-color: var(--color-danger); }
.rp__chip { display: inline-block; margin: 0 4px 4px 0; padding: 0 6px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); }
.muted { color: var(--text-secondary); }
</style>
