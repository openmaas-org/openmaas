<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 鉴权图片加载（缩略图优先）与放大预览。 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { fetchMediaBlob } from '@/api/chat'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ attachmentId: string; alt?: string }>()
const thumbUrl = ref('')
const fullUrl = ref('')
const loading = ref(false)
const error = ref('')
const expanded = ref(false)
let currentThumb = ''
let currentFull = ''

onMounted(() => { void loadThumb() })
watch(() => props.attachmentId, () => { void loadThumb() })
onBeforeUnmount(() => {
  if (currentThumb) URL.revokeObjectURL(currentThumb)
  if (currentFull) URL.revokeObjectURL(currentFull)
})

async function loadThumb(): Promise<void> {
  loading.value = true
  error.value = ''
  expanded.value = false
  try {
    if (currentThumb) URL.revokeObjectURL(currentThumb)
    if (currentFull) URL.revokeObjectURL(currentFull)
    currentFull = ''
    fullUrl.value = ''
    const blob = await fetchMediaBlob(props.attachmentId, true)
    currentThumb = URL.createObjectURL(blob)
    thumbUrl.value = currentThumb
  } catch (err) {
    error.value = err instanceof Error ? err.message : tt('chatImage.loadFailed', '图片加载失败')
  } finally {
    loading.value = false
  }
}

async function openFull(): Promise<void> {
  if (!currentFull) {
    try {
      const blob = await fetchMediaBlob(props.attachmentId)
      currentFull = URL.createObjectURL(blob)
      fullUrl.value = currentFull
    } catch {
      fullUrl.value = thumbUrl.value
    }
  }
  expanded.value = true
}
</script>

<template>
  <div class="chat-image">
    <div v-if="loading" class="placeholder">{{ tt('chatImage.loading', '图片加载中…') }}</div>
    <div v-else-if="error" class="placeholder error">{{ error }}</div>
    <img v-else :src="thumbUrl" :alt="alt || tt('chatImage.image', '图片')" class="thumb" @click="openFull" />
    <div v-if="expanded" class="overlay" @click="expanded = false">
      <img :src="fullUrl || thumbUrl" :alt="alt || tt('chatImage.image', '图片')" class="full" />
    </div>
  </div>
</template>

<style scoped>
.chat-image { width: 100%; }
.thumb {
  display: block;
  width: 100%;
  max-height: 420px;
  object-fit: contain;
  border-radius: var(--radius-md);
  background: var(--bg-muted);
  cursor: zoom-in;
}
.placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 180px;
  border: 1px dashed var(--border);
  border-radius: var(--radius-md);
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.placeholder.error { color: var(--color-danger); }
.overlay {
  position: fixed;
  inset: 0;
  z-index: 2000;
  background: rgba(0, 0, 0, 0.78);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--space-5);
  cursor: zoom-out;
}
.full { max-width: 92vw; max-height: 92vh; object-fit: contain; border-radius: var(--radius-md); }
</style>
