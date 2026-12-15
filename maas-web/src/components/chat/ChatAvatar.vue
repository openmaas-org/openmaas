<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 头像：支持外部 URL、鉴权参与者头像和首字母兜底。 */
import { onBeforeUnmount, ref, watch } from 'vue'
import { fetchAvatarBlob } from '@/api/chat'

const props = withDefaults(defineProps<{
  src?: string
  participantId?: string
  name?: string
  size?: 'sm' | 'md' | 'lg'
  reloadKey?: number
}>(), { size: 'md' })

const failed = ref(false)
const objectUrl = ref('')
let requestSeq = 0

function initial(value?: string): string {
  return (value?.trim() || '?').slice(0, 1).toUpperCase()
}

function load(): void {
  failed.value = false
  if (objectUrl.value) URL.revokeObjectURL(objectUrl.value)
  objectUrl.value = ''
  if (props.src) return
  if (!props.participantId) return
  const seq = ++requestSeq
  void fetchAvatarBlob(props.participantId)
    .then((blob) => {
      if (seq !== requestSeq) return
      objectUrl.value = URL.createObjectURL(blob)
    })
    .catch(() => { if (seq === requestSeq) failed.value = true })
}

function imageSrc(): string {
  return props.src || objectUrl.value
}

onBeforeUnmount(() => {
  requestSeq += 1
  if (objectUrl.value) URL.revokeObjectURL(objectUrl.value)
})

watch(() => [props.src, props.participantId, props.reloadKey], load, { immediate: true })
</script>

<template>
  <span class="chat-avatar" :class="`chat-avatar--${size}`">
    <img
      v-if="imageSrc() && !failed"
      :src="imageSrc()"
      :alt="name || '头像'"
      loading="lazy"
      @error="failed = true"
    />
    <span v-else>{{ initial(name) }}</span>
  </span>
</template>

<style scoped>
.chat-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 32px;
  width: 32px;
  height: 32px;
  overflow: hidden;
  border-radius: 50%;
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-size: var(--fs-small);
  font-weight: var(--fw-semibold);
}
.chat-avatar img { width: 100%; height: 100%; object-fit: cover; }
.chat-avatar--sm { flex-basis: 26px; width: 26px; height: 26px; font-size: var(--fs-tiny); }
.chat-avatar--lg { flex-basis: 38px; width: 38px; height: 38px; font-size: var(--fs-body); }
</style>
