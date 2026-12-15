<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 治理容器：资源 / 租约 / 事件统一入口。 */
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import GpuClusterView from './GpuClusterView.vue'
import GpuLeasesView from './GpuLeasesView.vue'
import GpuEventsView from './GpuEventsView.vue'

const route = useRoute()
const section = computed(() => {
  const value = String(route.query.section || 'resources')
  return value === 'leases' || value === 'events' ? value : 'resources'
})
const current = computed(() => section.value === 'leases'
  ? GpuLeasesView
  : section.value === 'events' ? GpuEventsView : GpuClusterView)
</script>

<template>
  <component :is="current" />
</template>
