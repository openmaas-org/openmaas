<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * SideNav 左侧单栏导航 —— 对照规划文档 §1.1（左侧单栏）、§1.4 骨架
 *
 * 可折叠（240px ↔ 64px）；当前项高亮；阶段二菜单灰显；底部语言/主题/用户。
 * 窄屏（<1024）折叠为图标栏，展开时以浮层覆盖内容区。
 */
import { computed, nextTick, onBeforeUnmount, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import type { Component } from 'vue'
import {
  PhBarbell,
  PhCaretDown,
  PhChatCircleDots,
  PhCircleHalf,
  PhClipboardText,
  PhDatabase,
  PhDesktop,
  PhGear,
  PhGitBranch,
  PhGraphicsCard,
  PhImage,
  PhList,
  PhMicrophone,
  PhMoon,
  PhPackage,
  PhRocket,
  PhShieldCheck,
  PhSquaresFour,
  PhStack,
  PhSun,
  PhTranslate,
  PhSignOut,
  PhUser,
  PhWrench
, PhCube} from '@phosphor-icons/vue'
import { useAppStore, LOCALE_OPTIONS } from '@/stores/app'
import { canManage } from '@/utils/authRole'
import { useAuthStore } from '@/stores/auth'
import { useTheme, type ThemeMode } from '@/composables/useTheme'
import { tt } from '@/utils/i18nText'

interface NavItem {
  path: string
  key: string
  label: string
  icon: Component
  /** 高亮的附加匹配前缀（同分组多路由），可空 */
  match?: string[]
  disabled?: boolean
}

interface NavGroup {
  /** 分组标题 i18n 键（概览组无） */
  key?: string
  label?: string
  items: NavItem[]
}

const appStore = useAppStore()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const theme = useTheme()

/** 退出登录：清凭据并回登录页。 */
function logout(): void {
  auth.logout()
  void router.push('/login')
}

/** 主菜单分组（按生命周期：数据/训练/交付/基础设施）。 */
const navGroups: NavGroup[] = [
  {
    items: [
      { path: '/', key: 'nav.dashboard', label: '仪表盘', icon: PhSquaresFour }
    ]
  },
  {
    key: 'nav.group.data',
    label: '数据与资产',
    items: [
      { path: '/base-models', key: 'nav.baseModel', label: '基座模型', icon: PhStack,
        match: ['/base-models', '/pull-tasks'] },
      { path: '/datasets', key: 'nav.dataset', label: '数据集', icon: PhDatabase },
      { path: '/images', key: 'nav.images', label: '容器镜像', icon: PhCube }
    ]
  },
  {
    key: 'nav.group.train',
    label: '模型研发',
    items: [
      { path: '/pipeline', key: 'nav.pipeline', label: '训推流水线', icon: PhGitBranch },
      { path: '/training', key: 'nav.training', label: '模型训练', icon: PhBarbell },
      { path: '/compress', key: 'nav.compress', label: '模型压缩', icon: PhWrench },
      { path: '/artifacts', key: 'nav.artifacts', label: '模型制品', icon: PhPackage },
      { path: '/eval', key: 'nav.eval', label: '模型评测', icon: PhClipboardText }
    ]
  },
  {
    key: 'nav.group.deliver',
    label: '交付与运行',
    items: [
      { path: '/inference', key: 'nav.inference', label: '推理服务', icon: PhRocket },
      { path: '/components', key: 'page.components', label: '运行组件', icon: PhCube },
      { path: '/playground', key: 'nav.playground', label: '模型体验', icon: PhChatCircleDots }
    ]
  },
  {
    key: 'nav.group.apps',
    label: '应用中心',
    items: [
      { path: '/apps/chat', key: 'nav.chat', label: '元境对话', icon: PhChatCircleDots },
      { path: '/imagegen', key: 'nav.imagegen', label: '图像生成', icon: PhImage },
      { path: '/speech', key: 'nav.speech', label: '语音中心', icon: PhMicrophone },
      { path: '/translation', key: 'nav.translation', label: '翻译', icon: PhTranslate }
    ]
  },
  {
    key: 'nav.group.infra',
    label: '基础设施',
    items: [
      { path: '/nodes', key: 'nav.nodes', label: '计算节点', icon: PhDesktop },
      { path: '/gpu', key: 'nav.gpuGovernance', label: 'GPU 治理', icon: PhGraphicsCard }
    ]
  }
]

const storageItem: NavItem = {
  path: '/settings/storage', key: 'nav.storageGovernance', label: '存储治理', icon: PhDatabase
}

/** 存储治理仅管理员可见，归入基础设施。 */
const visibleNavGroups = computed<NavGroup[]>(() => navGroups.map((group) => {
  if (group.key !== 'nav.group.infra' || !canManage()) return group
  return { ...group, items: [...group.items, storageItem] }
}))

const collapsed = computed(() => appStore.sidebarCollapsed)
const isMobile = computed(() => appStore.isMobile)
/** 窄屏展开时以浮层呈现 */
const overlay = computed(() => isMobile.value && !collapsed.value)

/** 当前项高亮：'/' 精确匹配，其余前缀匹配（含 match 附加前缀）。 */
function isActive(item: NavItem): boolean {
  const paths = item.match ?? [item.path]
  return paths.some((p) => (p === '/' ? route.path === '/' : route.path.startsWith(p)))
}

const modeIcon = computed<Component>(() => {
  if (appStore.themeMode === 'light') return PhSun
  if (appStore.themeMode === 'dark') return PhMoon
  return PhCircleHalf
})

/** 主题循环：system → light → dark → system */
function cycleTheme(): void {
  const order: ThemeMode[] = ['system', 'light', 'dark']
  const idx = order.indexOf(theme.mode.value)
  theme.setMode(order[(idx + 1) % order.length])
}

/* 语言下拉 */
const localeOpen = ref(false)
const localeLabel = computed(
  () => LOCALE_OPTIONS.find((o) => o.value === appStore.locale)?.label ?? appStore.locale
)
const accountOpen = ref(false)

function pickLocale(value: string): void {
  appStore.setLocale(value)
  localeOpen.value = false
}

/** 打开语言面板并滚动到当前语言。 */
function toggleLocale(): void {
  localeOpen.value = !localeOpen.value
  accountOpen.value = false
  if (localeOpen.value) {
    void nextTick(() => document.querySelector('.sidenav__locale-panel li.is-active')
      ?.scrollIntoView({ block: 'nearest' }))
  }
}

/** 打开用户菜单。 */
function toggleAccount(): void {
  accountOpen.value = !accountOpen.value
  localeOpen.value = false
}

function onDocumentClick(e: MouseEvent): void {
  const target = e.target as HTMLElement
  if (!target.closest('.sidenav__locale')) localeOpen.value = false
  if (!target.closest('.sidenav__account')) accountOpen.value = false
}
document.addEventListener('mousedown', onDocumentClick)
onBeforeUnmount(() => document.removeEventListener('mousedown', onDocumentClick))
</script>

<template>
  <aside class="sidenav" :class="{ collapsed, overlay }">
    <header class="sidenav__brand">
      <span class="sidenav__logo">AI</span>
      <span v-if="!collapsed" class="sidenav__name">AI-MaaS</span>
      <button
        class="sidenav__toggle"
        type="button"
        :aria-label="collapsed ? 'expand' : 'collapse'"
        @click="appStore.toggleSidebar()"
      >
        <PhList :size="18" weight="bold" />
      </button>
    </header>

    <nav class="sidenav__nav">
      <template v-for="(group, gi) in visibleNavGroups" :key="group.key || `g${gi}`">
        <div v-if="group.key && !collapsed" class="sidenav__group">{{ tt(group.key, group.label || '') }}</div>
        <div v-else-if="group.key" class="sidenav__divider" />
        <RouterLink
          v-for="item in group.items"
          :key="item.path"
          :to="item.path"
          class="sidenav__item"
          :class="{ 'is-active': isActive(item) }"
          :title="collapsed ? tt(item.key, item.label) : undefined"
        >
          <component :is="item.icon" :size="18" class="sidenav__icon" />
          <span v-if="!collapsed" class="sidenav__label">{{ tt(item.key, item.label) }}</span>
        </RouterLink>
      </template>

    </nav>

    <footer class="sidenav__footer">
      <div class="sidenav__locale">
        <button
          class="sidenav__foot-btn"
          type="button"
          :title="tt('nav.language', '语言')"
          @click="toggleLocale"
        >
          <PhCircleHalf :size="16" />
          <span v-if="!collapsed">{{ localeLabel }}</span>
          <PhCaretDown v-if="!collapsed" :size="12" />
        </button>
        <ul v-if="localeOpen && !collapsed" class="sidenav__locale-panel">
          <li
            v-for="opt in LOCALE_OPTIONS"
            :key="opt.value"
            :class="{ 'is-active': opt.value === appStore.locale }"
            @click="pickLocale(opt.value)"
          >
            {{ opt.label }}
          </li>
        </ul>
      </div>

      <button
        class="sidenav__foot-btn"
        type="button"
        :title="tt('nav.themeLabel', '主题')"
        @click="cycleTheme"
      >
        <component :is="modeIcon" :size="16" />
        <span v-if="!collapsed">{{ tt(`nav.theme.${appStore.themeMode}`, appStore.themeMode) }}</span>
      </button>

      <div class="sidenav__account">
        <button class="sidenav__foot-btn" type="button" :title="auth.username || 'admin'" @click="toggleAccount">
          <PhUser :size="16" />
          <span v-if="!collapsed">{{ auth.username || 'admin' }}</span>
          <PhCaretDown v-if="!collapsed" :size="12" />
        </button>
        <ul v-if="accountOpen && !collapsed" class="sidenav__account-panel">
          <li><RouterLink to="/settings"><PhGear :size="15" />{{ tt('nav.settings', '设置') }}</RouterLink></li>
          <li v-if="canManage()"><RouterLink to="/admin"><PhShieldCheck :size="15" />{{ tt('nav.admin', '管理面板') }}</RouterLink></li>
          <li><button type="button" @click="logout"><PhSignOut :size="15" />{{ tt('auth.logout', '退出登录') }}</button></li>
        </ul>
      </div>
    </footer>
  </aside>

  <div v-if="overlay" class="sidenav__backdrop" @click="appStore.setSidebar(true)" />
</template>

<style scoped>
.sidenav {
  display: flex;
  flex-direction: column;
  width: var(--sidebar-width);
  flex: none;
  height: 100vh;
  background: var(--bg-surface);
  border-inline-end: 1px solid var(--border);
  transition: width var(--transition-normal);
  overflow: hidden;
}
.sidenav.collapsed {
  width: var(--sidebar-collapsed-width);
}
.sidenav.overlay {
  position: fixed;
  top: 0;
  inset-inline-start: 0;
  z-index: 60;
  box-shadow: var(--shadow-lg);
}
.sidenav__backdrop {
  position: fixed;
  inset: 0;
  z-index: 50;
  background: var(--overlay);
}

/* 品牌区 */
.sidenav__brand {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  height: var(--header-height);
  padding: 0 var(--space-4);
  border-bottom: 1px solid var(--border);
}
.sidenav__logo {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-text-inverse);
  font-weight: var(--fw-semibold);
  font-size: var(--fs-small);
  flex: none;
}
.sidenav__name {
  flex: 1;
  font-weight: var(--fw-semibold);
  color: var(--text-primary);
  white-space: nowrap;
}
.sidenav__toggle {
  margin-inline-start: auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
}
.sidenav__toggle:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}

/* 菜单 */
.sidenav__nav {
  flex: 1;
  padding: var(--space-3) var(--space-2);
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}
.sidenav__item {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  height: 40px;
  padding: 0 var(--space-3);
  border-radius: var(--radius-md);
  color: var(--text-secondary);
  font-size: var(--fs-body);
  cursor: pointer;
  border-inline-start: 3px solid transparent;
  transition: background-color var(--transition-fast), color var(--transition-fast);
  white-space: nowrap;
}
.sidenav__item:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}
.sidenav__item.is-active {
  background: var(--color-primary-soft);
  color: var(--color-primary);
  border-inline-start-color: var(--color-primary);
  font-weight: var(--fw-medium);
}
.sidenav__item.is-disabled {
  color: var(--text-tertiary);
  cursor: not-allowed;
}
.sidenav__item.is-disabled:hover {
  background: transparent;
  color: var(--text-tertiary);
}
.sidenav__icon {
  flex: none;
}
.sidenav__group {
  margin: var(--space-2) var(--space-3) var(--space-1);
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
  letter-spacing: 0.02em;
}
.sidenav__group:first-child {
  margin-top: 0;
}
.sidenav__divider {
  height: 1px;
  margin: var(--space-2) var(--space-3);
  background: var(--border);
}
.sidenav.collapsed .sidenav__item {
  justify-content: center;
  padding: 0;
  gap: 0;
}

/* 底部 */
.sidenav__footer {
  border-top: 1px solid var(--border);
  padding: var(--space-3) var(--space-2);
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}
.sidenav__locale {
  position: relative;
}
.sidenav__foot-btn {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  height: 36px;
  padding: 0 var(--space-3);
  border: none;
  border-radius: var(--radius-md);
  background: transparent;
  color: var(--text-secondary);
  font-size: var(--fs-body);
  cursor: pointer;
}
.sidenav__foot-btn:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}
.sidenav.collapsed .sidenav__foot-btn {
  justify-content: center;
  padding: 0;
}
.sidenav__locale-panel {
  position: absolute;
  bottom: calc(100% + var(--space-1));
  inset-inline-start: 0;
  z-index: 70;
  min-width: 140px;
  max-height: min(60vh, 360px);
  overflow-y: auto;
  margin: 0;
  padding: var(--space-1);
  list-style: none;
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-md);
}
.sidenav__locale-panel li {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  font-size: var(--fs-body);
  color: var(--text-primary);
  cursor: pointer;
}
.sidenav__locale-panel li:hover {
  background: var(--bg-hover);
}
.sidenav__locale-panel li.is-active {
  color: var(--color-primary);
  background: var(--color-primary-soft);
}
.sidenav__account { position: relative; }
.sidenav__account-panel {
  position: absolute;
  bottom: calc(100% + var(--space-1));
  inset-inline-start: 0;
  z-index: 70;
  min-width: 160px;
  margin: 0;
  padding: var(--space-1);
  list-style: none;
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-md);
}
.sidenav__account-panel li, .sidenav__account-panel a, .sidenav__account-panel button {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding: var(--space-2) var(--space-3);
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-primary);
  text-align: start;
  text-decoration: none;
  font-size: var(--fs-body);
  cursor: pointer;
}
.sidenav__account-panel li:hover, .sidenav__account-panel a:hover, .sidenav__account-panel button:hover {
  background: var(--bg-hover);
}
</style>
