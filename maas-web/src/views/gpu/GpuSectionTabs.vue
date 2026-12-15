<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 治理二级导航：资源 / 租约 / 事件。 */
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const section = computed(() => {
  const value = String(route.query.section || 'resources')
  return value === 'leases' || value === 'events' ? value : 'resources'
})

function target(next: string): Record<string, unknown> {
  return { path: '/gpu', query: { ...route.query, section: next } }
}
</script>

<template>
  <nav class="gpu-tabs" :aria-label="tt('gpu.nav', 'GPU 治理导航')">
    <RouterLink :to="target('resources')" class="gpu-tabs__item" :class="{ 'is-active': section === 'resources' }">
      {{ tt('gpu.resourcesTab', '资源') }}
    </RouterLink>
    <RouterLink :to="target('leases')" class="gpu-tabs__item" :class="{ 'is-active': section === 'leases' }">
      {{ tt('gpu.leasesTab', '租约') }}
    </RouterLink>
    <RouterLink :to="target('events')" class="gpu-tabs__item" :class="{ 'is-active': section === 'events' }">
      {{ tt('gpu.eventsTab', '事件') }}
    </RouterLink>
  </nav>
</template>

<style scoped>
.gpu-tabs {
  display: flex;
  gap: var(--space-1);
  margin: 0 0 var(--space-4);
  border-bottom: 1px solid var(--border);
}
.gpu-tabs__item {
  padding: var(--space-2) var(--space-3);
  border-bottom: 2px solid transparent;
  color: var(--text-secondary);
  font-size: var(--fs-small);
  font-weight: var(--fw-medium);
  text-decoration: none;
}
.gpu-tabs__item:hover { color: var(--text-primary); background: var(--bg-hover); }
.gpu-tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); }
</style>
