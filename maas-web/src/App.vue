<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
// 应用根：首次进入强制校验登录（即使有旧 token 也校验一次），随后挂载路由视图。
// 对照规划文档 §9.5 鉴权 + 本次“强制登录/记住我/租户选择”需求。
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import { useSessionKeepAlive } from '@/composables/useSessionKeepAlive'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const appStore = useAppStore()
const auth = useAuthStore()
useSessionKeepAlive()
const ready = ref(false)

onMounted(async () => {
  appStore.init()
  // 首次进入：若存在旧 token，强制向后端校验一次；网络异常/超时不再阻塞首屏。
  if (auth.token) {
    const valid = auth.validate()
    const timeout = new Promise<boolean>((resolve) => setTimeout(() => resolve(true), 2500))
    const ok = await Promise.race([valid, timeout])
    if (!ok) {
      await router.replace({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
    }
  }
  ready.value = true
})
</script>

<template>
  <router-view v-if="ready" />
  <div v-else class="app-splash">
    <span class="app-splash__logo">AI</span>
    <span class="app-splash__text">{{ tt('auth.validating', '正在校验登录状态...') }}</span>
  </div>
</template>

<style>
/* 设计令牌与主题（顺序：基础令牌 → 浅色 → 深色） */
@import './styles/tokens.css';
@import './styles/controls.css';
@import './styles/themes/light.css';
@import './styles/themes/dark.css';

/* 全局基础样式 */
* {
  box-sizing: border-box;
}

html,
body,
#app {
  height: 100%;
  margin: 0;
  padding: 0;
}

body {
  background: var(--bg-page);
  color: var(--text-primary);
  font-family: system-ui, -apple-system, 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', sans-serif;
  font-size: var(--fs-body);
  line-height: var(--lh-body);
  -webkit-font-smoothing: antialiased;
  transition: background-color var(--transition-normal), color var(--transition-normal);
}

a {
  color: var(--color-primary);
  text-decoration: none;
}

:focus-visible {
  outline: 2px solid var(--color-primary);
  outline-offset: 2px;
}

/* 临时占位页（第七步替换为真实页面） */
.page-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 320px;
  border: 1px dashed var(--border);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--fs-h2);
}

/* 首次进入校验启动屏 */
.app-splash {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-3);
  height: 100vh;
  color: var(--text-secondary);
}
.app-splash__logo {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-text-inverse);
  font-weight: var(--fw-semibold);
}
</style>
