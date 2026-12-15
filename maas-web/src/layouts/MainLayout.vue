<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * MainLayout 主布局 —— 对照规划文档 §1.4 全局骨架
 *
 * 左侧单栏导航 + 右侧内容区（flex: 1，内边距 --space-6）；ToastHost 布局级全局可用。
 * view key = locale + 视图标识：切换语言时重挂载当前页面，确保表头/筛选等 setup 期文案刷新。
 * 视图标识默认取 `route.path`（query 变化不重挂载，避免详情页切 Tab / 深链 query 触发整页重建）；
 * 仅列表页（meta.queryKey=true）取 `route.fullPath`，以便筛选/分页写入 query 后重挂载从 query 恢复。
 */
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import SideNav from '@/components/layout/SideNav.vue'
import NotificationBell from '@/components/layout/NotificationBell.vue'
import { AppFooter, ToastHost } from '@/components/common'
import AssistantWidget from '@/components/assistant/AssistantWidget.vue'
import ChangePasswordDialog from '@/components/admin/ChangePasswordDialog.vue'
import PullQueueDialog from '@/views/images/PullQueueDialog.vue'
import InferenceChatHost from '@/views/inference/InferenceChatHost.vue'
import { usePullQueueStore } from '@/stores/pullQueue'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'

const appStore = useAppStore()
const auth = useAuthStore()
const pullQueue = usePullQueueStore()
const route = useRoute()

/** 视图 key：默认按 path（query 变化不重挂载）；列表页 meta.queryKey=true 时按 fullPath。 */
const viewKey = computed(
  () => `${appStore.locale}|${route.meta.queryKey === true ? route.fullPath : route.path}`
)
</script>

<template>
  <div class="layout">
    <SideNav />
    <NotificationBell />
    <main class="layout__content">
      <div class="layout__inner" :class="{ 'layout__inner--fluid': route.path === '/translation' }">
        <RouterView v-slot="{ Component }">
          <component :is="Component" :key="viewKey" />
        </RouterView>
      </div>
      <AppFooter />
    </main>
    <ToastHost />
    <AssistantWidget />
    <PullQueueDialog :visible="pullQueue.visible" @close="pullQueue.close()" />
    <InferenceChatHost />
    <ChangePasswordDialog :visible="auth.mustChangePassword" forced />
  </div>
</template>

<style scoped>
.layout {
  display: flex;
  height: 100vh;
  overflow: hidden;
}
.layout__content {
  flex: 1;
  min-width: 0;
  height: 100vh;
  overflow-y: auto;
  overflow-x: auto;
  background: var(--bg-page);
}
.layout__inner {
  min-width: 1024px;
  padding: var(--space-6);
  box-sizing: border-box;
}
@media (max-width: 900px) {
  .layout__inner--fluid { min-width: 0; }
}
</style>
