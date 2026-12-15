<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 全页 ChatClient：复用现有推理对话组件，服务来源由统一入口进入。 */
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhGearSix } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import InferenceChatView from '@/views/inference/InferenceChatView.vue'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()

const id = computed(() => String(route.params.id))
const title = computed(() => (typeof route.query.name === 'string' && route.query.name) || tt('playground.chatTitle', '模型对话'))

/** 切换端点时保持全页客户端并更新地址。 */
function changeEndpoint(endpointId: string): void {
  void router.replace({ name: 'playgroundChat', params: { id: endpointId } })
}
</script>

<template>
  <div class="chat-page">
    <PageHeader :title="title" :subtitle="tt('playground.chatSubtitle', '对话客户端 · 由统一模型体验入口进入')">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/playground')">
          <PhArrowLeft :size="15" />{{ tt('playground.backToCatalog', '返回模型体验') }}
        </button>
        <button class="btn" type="button" @click="router.push(`/inference/${id}`)">
          <PhGearSix :size="15" />{{ tt('playground.manageService', '管理服务') }}
        </button>
      </template>
    </PageHeader>
    <div class="chat-page__body">
      <InferenceChatView console :endpoint-id="id" @change-endpoint="changeEndpoint" />
    </div>
  </div>
</template>

<style scoped>
.chat-page { display: flex; flex-direction: column; height: calc(100vh - 2 * var(--space-6)); min-height: 560px; }
.chat-page__body { flex: 1; min-height: 0; overflow: hidden; border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); }
.chat-page__body :deep(.chat) { height: 100%; }
</style>
