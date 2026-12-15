<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ModelTabs 基座模型页内二级导航（基座模型 / 拉取任务）。
 *
 * 两个路由同属「数据与模型」下的基座模型分组，侧栏统一高亮。
 */
import { RouterLink, useRoute } from 'vue-router'
import { tt } from '@/utils/i18nText'

const route = useRoute()

/** 是否为当前分组路径。 */
function active(path: string): boolean {
  return path === '/base-models'
    ? route.path.startsWith('/base-models')
    : route.path.startsWith(path)
}
</script>

<template>
  <nav class="model-tabs">
    <RouterLink to="/base-models" class="model-tabs__item" :class="{ 'is-active': active('/base-models') }">
      {{ tt('nav.baseModel', '基座模型') }}
    </RouterLink>
    <RouterLink to="/pull-tasks" class="model-tabs__item" :class="{ 'is-active': active('/pull-tasks') }">
      {{ tt('nav.pullTask', '拉取任务') }}
    </RouterLink>
  </nav>
</template>

<style scoped>
.model-tabs {
  display: flex;
  gap: var(--space-1);
  margin-bottom: var(--space-3);
  border-bottom: 1px solid var(--border);
}
.model-tabs__item {
  padding: var(--space-2) var(--space-3);
  color: var(--text-secondary);
  text-decoration: none;
  font-size: var(--fs-small);
  border-bottom: 2px solid transparent;
  margin-bottom: -1px;
}
.model-tabs__item:hover {
  color: var(--text-primary);
}
.model-tabs__item.is-active {
  color: var(--color-primary);
  border-bottom-color: var(--color-primary);
  font-weight: var(--fw-medium);
}
</style>
