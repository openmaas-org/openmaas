<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 手动朗读：SSE 逐段生成私有 TTS 附件，首段即可由 VoicePlayer 播放。 */
import { computed, onBeforeUnmount, ref } from 'vue'
import { PhSpeakerHigh, PhStop } from '@phosphor-icons/vue'
import { streamMessageTts, type TtsSegment } from '@/api/chat'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{
  conversationId: string
  messageId: string
  text: string
  voiceId: string
  speed?: number
}>(), {
  speed: 1
})

const emit = defineEmits<{
  start: []
  segment: [segment: TtsSegment]
  finished: []
  error: [message: string]
}>()

const loading = ref(false)
const title = computed(() => loading.value ? tt('chatReadAloud.stop', '停止朗读') : tt('chatReadAloud.read', '朗读'))
let controller: AbortController | null = null

onBeforeUnmount(() => controller?.abort())

/** 开始/停止流式朗读。 */
async function toggle(): Promise<void> {
  if (loading.value) {
    controller?.abort()
    return
  }
  if (!props.text.trim()) return
  if (!props.voiceId) {
    emit('error', tt('chatReadAloud.noVoice', '该语言暂无朗读音色'))
    return
  }
  loading.value = true
  controller = new AbortController()
  emit('start')
  try {
    await streamMessageTts(
      props.conversationId,
      props.messageId,
      props.text,
      props.voiceId,
      props.speed,
      {
        onSegment: (segment) => emit('segment', segment),
        onSegmentFailed: (_index, message) => emit('error', message)
      },
      controller.signal
    )
  } catch (error) {
    if (!controller.signal.aborted) {
      emit('error', error instanceof Error ? error.message : tt('chatReadAloud.failed', '朗读失败'))
    }
  } finally {
    emit('finished')
    loading.value = false
    controller = null
  }
}
</script>

<template>
  <button
    class="read-aloud"
    :class="{ active: loading }"
    type="button"
    :title="title"
    @click.stop="toggle"
  >
    <PhStop v-if="loading" :size="13" weight="fill" />
    <PhSpeakerHigh v-else :size="13" />
    {{ loading ? tt('chatReadAloud.stopShort', '停止') : tt('chatReadAloud.read', '朗读') }}
  </button>
</template>

<style scoped>
.read-aloud {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  height: 20px;
  padding: 0 5px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-tertiary);
  font: inherit;
  font-size: 11px;
  cursor: pointer;
}
.read-aloud.active { color: var(--color-primary); border-color: var(--color-primary); }
</style>
