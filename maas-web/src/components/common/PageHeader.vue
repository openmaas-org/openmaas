<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * PageHeader 页头 —— 对照规划文档 §0.1 信息层级、§1.4 骨架、§8 组件清单
 *
 * 标题 + 副标题 + 可选面包屑，右侧 actions 插槽放主操作。
 */
import { RouterLink } from 'vue-router'
import { tt } from '@/utils/i18nText'

interface BreadcrumbItem {
  label: string
  to?: string
}

withDefaults(
  defineProps<{
    title: string
    subtitle?: string
    breadcrumb?: BreadcrumbItem[]
    /** 滚动时吸顶（标题栏固定，内容区滚动）。 */
    sticky?: boolean
    /** 标题与按钮上下两行：导航行 + 业务操作行。 */
    twoRow?: boolean
  }>(),
  { subtitle: '', breadcrumb: () => [], sticky: false, twoRow: false }
)

const homeLabel = tt('nav.home', '首页')
</script>

<template>
  <header class="page-header" :class="{ 'is-sticky': sticky }">
    <nav v-if="breadcrumb.length" class="page-header__breadcrumb" aria-label="breadcrumb">
      <RouterLink to="/" class="page-header__crumb-link">{{ homeLabel }}</RouterLink>
      <template v-for="item in breadcrumb" :key="item.label">
        <span class="page-header__sep">/</span>
        <RouterLink v-if="item.to" :to="item.to" class="page-header__crumb-link">
          {{ item.label }}
        </RouterLink>
        <span v-else class="page-header__crumb-current">{{ item.label }}</span>
      </template>
    </nav>
    <div class="page-header__main" :class="{ 'is-two-row': twoRow }">
      <div class="page-header__titles">
        <h1 class="page-header__title">{{ title }}</h1>
        <p v-if="subtitle" class="page-header__subtitle">{{ subtitle }}</p>
      </div>
      <div v-if="!twoRow" class="page-header__actions">
        <slot name="actions" />
        <div v-if="$slots.tail" class="page-header__tail">
          <slot name="tail" />
        </div>
      </div>
    </div>
    <div v-if="twoRow" class="page-header__action-rows">
      <div v-if="$slots.nav" class="page-header__nav-row">
        <slot name="nav" />
      </div>
      <div class="page-header__action-row">
        <slot name="actions" />
      </div>
    </div>
  </header>
</template>

<style scoped>
.page-header {
  margin-bottom: var(--space-4);
}
.page-header__breadcrumb {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
  font-size: var(--fs-small);
  color: var(--text-tertiary);
}
.page-header__crumb-link {
  color: var(--text-tertiary);
}
.page-header__crumb-link:hover {
  color: var(--color-primary);
}
.page-header__crumb-current {
  color: var(--text-secondary);
}
.page-header__separator,
.page-header__sep {
  color: var(--text-tertiary);
}
.page-header__main {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
}
.page-header__title {
  margin: 0;
  font-size: var(--fs-h1);
  line-height: var(--lh-h1);
  font-weight: var(--fw-semibold);
  color: var(--text-primary);
}
.page-header__subtitle {
  margin: var(--space-1) 0 0;
  font-size: var(--fs-body);
  line-height: var(--lh-body);
  color: var(--text-secondary);
}
.page-header__main.is-two-row {
  display: block;
}
.page-header__main.is-two-row .page-header__titles {
  max-width: 100%;
}
.page-header__actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
  flex: 0 1 auto;
  min-width: 0;
  max-width: 100%;
}
.page-header__action-rows {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin-top: var(--space-3);
}
.page-header__nav-row,
.page-header__action-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-2);
}
.page-header__action-row {
  justify-content: flex-start;
}
.page-header__tail {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  flex: none;
  margin-left: var(--space-1);
}
.page-header.is-sticky { position: sticky; top: 0; z-index: 20; background: var(--bg-page); padding-bottom: var(--space-2); }
@media (max-width: 960px) {
  .page-header__main:not(.is-two-row) {
    flex-direction: column;
  }
  .page-header__main:not(.is-two-row) .page-header__actions {
    width: 100%;
    justify-content: flex-start;
  }
}
</style>
