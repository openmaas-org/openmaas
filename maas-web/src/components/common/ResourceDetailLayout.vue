<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 资源详情骨架：吸顶标题 + 操作槽 + 上下翻页 + 内容槽 + 底部翻页。 */
import PageHeader from './PageHeader.vue'
import RecordNav from './RecordNav.vue'

interface BreadcrumbItem {
  label: string
  to?: string
}

withDefaults(defineProps<{
  title: string
  subtitle?: string
  breadcrumb?: BreadcrumbItem[]
  hasPrev?: boolean
  hasNext?: boolean
  sticky?: boolean
  twoRow?: boolean
}>(), { subtitle: '', breadcrumb: () => [], hasPrev: false, hasNext: false, sticky: true, twoRow: true })

defineEmits<{ (e: 'prev'): void; (e: 'next'): void }>()
</script>

<template>
  <div class="rd">
    <PageHeader :title="title" :subtitle="subtitle" :breadcrumb="breadcrumb" :sticky="sticky" :two-row="twoRow">
      <template #nav>
        <RecordNav icon-only direction="horizontal" :has-prev="hasPrev" :has-next="hasNext" @prev="$emit('prev')" @next="$emit('next')" />
        <slot name="back" />
      </template>
      <template #actions>
        <slot name="actions" />
      </template>
    </PageHeader>
    <slot name="overview" />
    <slot name="panels" />
    <slot />
    <div class="rd__bottom">
      <RecordNav :has-prev="hasPrev" :has-next="hasNext" @prev="$emit('prev')" @next="$emit('next')" />
    </div>
  </div>
</template>

<style scoped>
.rd__bottom { display: flex; justify-content: center; margin: var(--space-3) 0; }
</style>
