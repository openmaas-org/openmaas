<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 顶部站内通知：未读数轮询、已读与跳转。 */
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhBell } from '@phosphor-icons/vue'
import {
  listNotifications, markAllNotificationsRead, markNotificationRead,
  unreadNotificationCount, type AppNotification
} from '@/api/notifications'
import { tt } from '@/utils/i18nText'
import { notificationContent, notificationTitle } from '@/utils/notification'
import { formatDate } from '@/composables/useLocale'

const router = useRouter()
const open = ref(false)
const unread = ref(0)
const items = ref<AppNotification[]>([])
const loading = ref(false)
const loadError = ref(false)
const root = ref<HTMLElement | null>(null)
let timer: ReturnType<typeof setInterval> | null = null

async function loadUnread(): Promise<void> {
  try {
    const count = await unreadNotificationCount()
    unread.value = Number(count) || 0
  } catch { /* 忽略轮询失败 */ }
}

/** 打开时刷新列表；未读数以 count 接口为准，列表失败不清红点。 */
async function refreshList(): Promise<void> {
  loading.value = true
  loadError.value = false
  try {
    items.value = await listNotifications()
    await loadUnread()
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
  }
}

async function toggle(): Promise<void> {
  open.value = !open.value
  if (open.value) await refreshList()
}

/** 点击外部关闭。 */
function onDocumentPointer(event: MouseEvent): void {
  if (open.value && root.value && !root.value.contains(event.target as Node)) {
    open.value = false
  }
}

/** Escape 关闭。 */
function onKeydown(event: KeyboardEvent): void {
  if (open.value && event.key === 'Escape') open.value = false
}

async function openItem(item: AppNotification): Promise<void> {
  if (!item.read) {
    try { await markNotificationRead(item.id); item.read = true; await loadUnread() } catch { /* ignore */ }
  }
  open.value = false
  if (item.link) void router.push(item.link)
}

async function readAll(): Promise<void> {
  try {
    await markAllNotificationsRead()
    items.value.forEach((item) => { item.read = true })
    unread.value = 0
  } catch { /* ignore */ }
}

onMounted(() => {
  void loadUnread()
  timer = setInterval(loadUnread, 30_000)
  document.addEventListener('mousedown', onDocumentPointer)
  document.addEventListener('keydown', onKeydown)
})
onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
  document.removeEventListener('mousedown', onDocumentPointer)
  document.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <div ref="root" class="notify">
    <button class="notify__bell" type="button" :aria-label="tt('notification.title', '通知')" :aria-expanded="open" aria-haspopup="dialog" @click="toggle">
      <PhBell :size="18" />
      <span v-if="unread" class="notify__badge">{{ unread > 99 ? '99+' : unread }}</span>
    </button>
    <div v-if="open" class="notify__panel" @mousedown.stop>
      <div class="notify__head">
        <strong>{{ tt('notification.title', '通知') }}</strong>
        <button class="link" type="button" @click="readAll">{{ tt('notification.readAll', '全部已读') }}</button>
      </div>
      <button v-for="item in items" :key="item.id" class="notify__item" :class="{ 'is-unread': !item.read }"
        type="button" @click="openItem(item)">
        <strong>{{ notificationTitle(item) }}</strong>
        <span>{{ notificationContent(item) }}</span>
        <small>{{ formatDate(item.createdAt) }}</small>
      </button>
      <p v-if="loading" class="hint">{{ tt('notification.loading', '加载中…') }}</p>
      <div v-else-if="loadError" class="hint">
        <span>{{ tt('notification.loadFailed', '通知加载失败') }}</span>
        <button class="link" type="button" @click="refreshList">{{ tt('common.retry', '重试') }}</button>
      </div>
      <p v-else-if="!items.length && unread" class="hint">
        {{ tt('notification.unavailable', '有 {count} 条未读，列表暂不可用', { count: unread }) }}
        <button class="link" type="button" @click="refreshList">{{ tt('common.refresh', '刷新') }}</button>
      </p>
      <p v-else-if="!items.length" class="hint">{{ tt('notification.empty', '暂无通知') }}</p>
    </div>
  </div>
</template>

<style scoped>
.notify { position: fixed; top: 14px; right: 18px; z-index: 70; }
.notify__bell { position: relative; display: grid; place-items: center; width: 34px; height: 34px; border: 1px solid var(--border); border-radius: 50%; background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.notify__badge { position: absolute; top: -4px; right: -4px; min-width: 16px; height: 16px; padding: 0 4px; border-radius: 8px; background: var(--color-danger); color: #fff; font-size: 10px; line-height: 16px; text-align: center; }
.notify__panel { position: absolute; right: 0; top: 42px; width: min(360px, 90vw); max-height: 420px; overflow: auto; padding: 8px; border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); box-shadow: var(--shadow-lg); }
.notify__head { display: flex; align-items: center; justify-content: space-between; padding: 4px 6px 8px; }
.notify__item { display: flex; width: 100%; flex-direction: column; gap: 2px; padding: 8px 6px; border: 0; border-top: 1px solid var(--border); background: transparent; color: var(--text-primary); text-align: left; cursor: pointer; }
.notify__item.is-unread { background: var(--color-primary-soft); }
.notify__item span, .notify__item small { color: var(--text-secondary); font-size: var(--fs-small); }
.link { border: 0; background: transparent; color: var(--color-primary); cursor: pointer; font-size: var(--fs-small); }
.hint { padding: 8px 6px; color: var(--text-tertiary); font-size: var(--fs-small); }
</style>
