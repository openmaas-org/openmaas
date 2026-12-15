<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AdminLayout 管理面板布局：左侧二级导航 + 右侧内容。
 */
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { PageHeader } from '@/components/common'
import { isPlatformAdmin } from '@/utils/authRole'
import { tt } from '@/utils/i18nText'

const route = useRoute()

interface AdminNav {
  path: string
  key: string
  label: string
  platformOnly?: boolean
}

interface AdminNavGroup {
  /** 分组标题 i18n 键（首页组无） */
  key?: string
  label?: string
  items: AdminNav[]
}

const groups = computed<AdminNavGroup[]>(() => {
  const all: AdminNavGroup[] = [
    {
      items: [
        { path: '/admin/overview', key: 'admin.nav.overview', label: '概览' }
      ]
    },
    {
      key: 'admin.navGroup.accounts',
      label: '账号与权限',
      items: [
        { path: '/admin/tenants', key: 'admin.nav.tenants', label: '租户管理', platformOnly: true },
        { path: '/admin/users', key: 'admin.nav.users', label: '用户管理' },
        { path: '/admin/roles', key: 'admin.nav.roles', label: '角色管理' }
      ]
    },
    {
      key: 'admin.navGroup.model',
      label: '模型与策略',
      items: [
        { path: '/admin/assistant', key: 'admin.nav.assistant', label: '智伴模型' },
        { path: '/admin/policies', key: 'admin.nav.policies', label: 'GPU 策略' }
      ]
    },
    {
      key: 'admin.navGroup.metering',
      label: '计量与审计',
      items: [
        { path: '/admin/usage', key: 'admin.nav.usage', label: '计量与配额' },
        { path: '/admin/audit', key: 'admin.nav.audit', label: '审计日志' },
        { path: '/admin/model-audit', key: 'admin.nav.modelAudit', label: '体验审计' }
      ]
    }
  ]
  // 过滤无权限项与空分组
  return all
    .map((g) => ({ ...g, items: g.items.filter((i) => !i.platformOnly || isPlatformAdmin()) }))
    .filter((g) => g.items.length > 0)
})
</script>

<template>
  <div>
    <PageHeader :title="tt('admin.title', '管理面板')" :subtitle="tt('admin.subtitle', '租户 / 用户 / 模型 / 策略 / 审计')" />
    <div class="admin">
      <aside class="admin__nav">
        <template v-for="(g, gi) in groups" :key="g.key || `g${gi}`">
          <div v-if="g.key" class="admin__nav-group" :class="{ 'admin__nav-group--first': gi === 0 }">
            {{ tt(g.key, g.label || '') }}
          </div>
          <RouterLink
            v-for="i in g.items"
            :key="i.path"
            :to="i.path"
            class="admin__nav-item"
            :class="{ 'is-active': route.path.startsWith(i.path) }"
          >
            {{ tt(i.key, i.label) }}
          </RouterLink>
        </template>
      </aside>
      <section class="admin__body">
        <RouterView />
      </section>
    </div>
  </div>
</template>

<style scoped>
.admin {
  display: grid;
  grid-template-columns: 180px 1fr;
  gap: var(--space-4);
}
.admin__nav {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-2);
  align-self: start;
}
.admin__nav-item {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  color: var(--text-secondary);
  text-decoration: none;
  font-size: var(--fs-small);
}
.admin__nav-group {
  margin-top: var(--space-2);
  padding: var(--space-2) var(--space-3) var(--space-1);
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
  letter-spacing: 0.02em;
}
.admin__nav-group--first { margin-top: 0; }
.admin__nav-item:hover {
  background: var(--bg-hover);
}
.admin__nav-item.is-active {
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-weight: var(--fw-medium);
}
.admin__body {
  min-width: 0;
}
</style>
