<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 模型服务详情：元数据、参数默认值、复制 curl 示例与客户端入口。 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhChatCircleDots, PhCopy, PhImage, PhTerminalWindow } from '@phosphor-icons/vue'
import { ErrorState, PageHeader, StatusTag } from '@/components/common'
import { listModelServices, type ModelService, type ModelServiceStatus } from '@/api/modelServices'
import { useToast } from '@/composables/useToast'
import { copyText } from '@/utils/clipboard'
import { tt } from '@/utils/i18nText'
import { serviceDisplayName } from '@/utils/modelServiceMeta'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const service = ref<ModelService | null>(null)
const loading = ref(true)
const failed = ref(false)

const serviceId = computed(() => String(route.params.serviceId))

onMounted(async () => {
  try {
    const list = await listModelServices()
    service.value = list.find((item) => item.serviceId === serviceId.value) ?? null
    if (!service.value) {
      toast.error(tt('playground.serviceNotFound', '服务不存在或当前租户不可见'))
      await router.replace('/playground')
    }
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
})

/** 状态映射到现有状态标签。 */
function statusForTag(value: ModelServiceStatus): string {
  if (value === 'ready') return 'running'
  if (value === 'starting') return 'deploying'
  if (value === 'draining') return 'stopping'
  if (value === 'draft') return 'creating'
  if (value === 'disabled') return 'stopped'
  return value
}

/** 能力名称。 */
const capabilityLabel = computed(() => {
  if (service.value?.capability === 'chat') return tt('playground.capability.chat', '对话')
  if (service.value?.capability === 'speech') {
    return service.value.metadata.speechMode === 'tts'
      ? tt('playground.capability.tts', '语音合成')
      : tt('playground.capability.asr', '语音转写')
  }
  return tt('playground.capability.mediaGen', '图片生成')
})

/** 参数示例。 */
const parameterExample = computed(() => {
  if (!service.value) return '{}'
  const values: Record<string, unknown> = {}
  for (const control of service.value.controls) {
    if (control.default !== undefined) values[control.key] = control.default
  }
  return JSON.stringify(values, null, 2)
})

/** 生成可复制的 curl 示例。 */
const curlExample = computed(() => {
  const item = service.value
  if (!item) return ''
  const base = '$MAAS_URL/api/v1'
  if (item.capability === 'chat') {
    const endpointId = item.metadata.endpointId || '<endpointId>'
    return `curl -X POST "${base}/inference/console/chat" \\
  -H "Authorization: Bearer $MAAS_TOKEN" \\
  -H "Content-Type: application/json" \\
  -d '{
    "endpointId": "${endpointId}",
    "messages": [{"role": "user", "content": "${tt('playground.sample.userText', '你好')}"}],
    "stream": true
  }'`
  }
  if (item.capability === 'speech') {
    if (item.metadata.speechMode === 'tts') {
      return `curl -X POST "${base}/speech/tts/jobs" \\
  -H "Authorization: Bearer $MAAS_TOKEN" \\
  -H "Content-Type: application/json" \\
  -d '{"text":"${tt('playground.sample.ttsText', '人工智能模型服务平台')}","voiceId":"zf_001","speed":1.0}'`
    }
    return `curl -X POST "${base}/speech/asr/jobs" \\
  -H "Authorization: Bearer $MAAS_TOKEN" \\
  -F "file=@meeting.wav" -F "language=zh-CN"`
  }
  return `curl -X POST "${base}/imagegen/generations" \\
  -H "Authorization: Bearer $MAAS_TOKEN" \\
  -H "Idempotency-Key: $(uuidgen)" \\
  -H "Content-Type: application/json" \\
  -d '{
    "modelId": "${item.name}",
    "prompt": "${tt('playground.sample.imagePrompt', '一座未来城市，电影感，细节丰富')}",
    "width": 1024,
    "height": 1024,
    "steps": 30,
    "cfg": 7,
    "scheduler": "dpmpp-2m-karras"
  }'`
})

/** 复制文本。 */
async function copy(text: string, label: string): Promise<void> {
  const ok = await copyText(text)
  if (ok) toast.success(tt('common.copied', '已复制{label}', { label }))
  else toast.error(tt('common.copyFailed', '复制失败'))
}

/** 进入客户端。 */
function openClient(): void {
  const item = service.value
  if (!item) return
  if (item.capability === 'chat' && item.metadata.endpointId) {
    void router.push({ name: 'playgroundChat', params: { id: item.metadata.endpointId }, query: { name: serviceDisplayName(item) } })
    return
  }
  if (item.capability === 'speech') {
    void router.push(`/playground/speech/${encodeURIComponent(item.serviceId)}`)
    return
  }
  void router.push(`/playground/media-gen/${item.serviceId}`)
}

/** 进入管理页。 */
function openManage(): void {
  const item = service.value
  if (!item) return
  if (item.capability === 'chat' && item.metadata.endpointId) {
    void router.push(`/inference/${item.metadata.endpointId}`)
    return
  }
  void router.push('/imagegen')
}
</script>

<template>
  <div>
    <PageHeader :title="service ? serviceDisplayName(service) : tt('playground.serviceDetail', '服务详情')"
      :subtitle="service ? `${capabilityLabel} · ${service.serviceId}` : ''">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/playground')">
          <PhArrowLeft :size="15" />{{ tt('playground.backToCatalog', '返回模型体验') }}
        </button>
        <button v-if="service" class="btn btn--primary" type="button" @click="openClient">
          <component :is="service.capability === 'chat' ? PhChatCircleDots : PhImage" :size="15" />
          {{ service.capability === 'chat' ? tt('playground.openChat', '开始对话')
            : service.capability === 'speech'
              ? (service.metadata.speechMode === 'tts' ? tt('playground.openTts', '开始合成') : tt('playground.openAsr', '开始转写'))
              : tt('playground.openGenerate', '开始生成') }}
        </button>
        <button v-if="service" class="btn" type="button" @click="router.push(`/playground/debug/${service.serviceId}`)">
          <PhTerminalWindow :size="15" />{{ tt('playground.debug', 'API 调试') }}
        </button>
        <button v-if="service" class="btn" type="button" @click="openManage">{{ tt('playground.manageService', '管理服务') }}</button>
      </template>
    </PageHeader>

    <ErrorState v-if="failed" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => router.go(0)" />
    <p v-else-if="loading" class="muted">{{ tt('common.loading', '加载中...') }}</p>

    <template v-else-if="service">
      <div class="service-detail-grid">
        <section class="panel">
          <h3 class="panel__title">{{ tt('playground.overview', '概览') }}</h3>
          <dl class="kv">
            <dt>{{ tt('common.status', '状态') }}</dt>
            <dd><StatusTag :status="statusForTag(service.status)" type="inference" /></dd>
            <dt>{{ tt('playground.capabilityLabel', '能力') }}</dt><dd>{{ capabilityLabel }}</dd>
            <dt>{{ tt('playground.maturityLabel', '成熟度') }}</dt><dd>{{ service.maturity }}</dd>
            <dt>{{ tt('playground.interface', '接口') }}</dt><dd class="mono">{{ service.interface }}</dd>
            <dt>{{ tt('playground.revision', '修订') }}</dt><dd class="mono">{{ service.revisionId }}</dd>
            <dt>{{ tt('playground.baseModel', '基座模型') }}</dt>
            <dd>{{ service.metadata.baseModelName || service.metadata.baseModelId || '—' }}</dd>
            <template v-if="service.capability === 'chat'">
              <dt>{{ tt('playground.engine', '引擎') }}</dt><dd>{{ service.metadata.engine || '—' }}</dd>
              <dt>{{ tt('playground.context', '上下文') }}</dt><dd>{{ service.metadata.contextLength || '—' }} tokens</dd>
            </template>
            <template v-else>
              <dt>{{ tt('playground.workers', 'Worker') }}</dt><dd>{{ service.metadata.workerCount ?? '—' }}</dd>
              <dt>{{ tt('playground.maxResolution', '最大边长') }}</dt><dd>{{ service.metadata.maxResolution || '—' }} px</dd>
            </template>
          </dl>
        </section>

        <section class="panel">
          <div class="panel__head">
            <h3 class="panel__title">{{ tt('playground.parameters', '参数默认值') }}</h3>
            <button class="link" type="button" @click="copy(parameterExample, tt('common.copy', '复制'))">
              <PhCopy :size="13" />{{ tt('common.copy', '复制') }}
            </button>
          </div>
          <table class="tbl">
            <tbody>
              <tr v-for="control in service.controls" :key="control.key">
                <td class="mono key">{{ control.key }}</td>
                <td>{{ control.label }}</td>
                <td class="mono">{{ control.default ?? '—' }}</td>
              </tr>
              <tr v-if="!service.controls.length"><td colspan="3" class="muted">—</td></tr>
            </tbody>
          </table>
        </section>

        <section class="panel panel--wide">
          <div class="panel__head">
            <h3 class="panel__title"><PhTerminalWindow :size="18" />{{ tt('playground.apiExample', 'API 示例') }}</h3>
            <button class="link" type="button" @click="copy(curlExample, tt('playground.apiExample', 'API 示例'))">
              <PhCopy :size="13" />{{ tt('common.copy', '复制 curl') }}
            </button>
          </div>
          <pre class="code">{{ curlExample }}</pre>
          <p class="hint">{{ tt('playground.apiHint', '平台会话使用登录 JWT；外部系统请使用端点 API Key 调用 /api/v1/inference/chat。') }}</p>
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.service-detail-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-4); align-items: start; }
.panel { padding: var(--space-4); background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); }
.panel--wide { grid-column: 1 / -1; }
.panel__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-3); }
.panel__title { display: flex; align-items: center; gap: var(--space-2); margin: 0 0 var(--space-3); font-size: var(--fs-body); }
.panel__head .panel__title { margin: 0; }
.kv { display: grid; grid-template-columns: 120px 1fr; gap: var(--space-1) var(--space-3); margin: 0; }
.kv dt { color: var(--text-secondary); }
.kv dd { margin: 0; word-break: break-all; }
.mono { font-family: var(--font-mono); }
.muted { color: var(--text-secondary); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl td { padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); text-align: left; }
.key { width: 180px; color: var(--text-secondary); }
.code { margin: 0; padding: var(--space-3); overflow: auto; background: var(--bg-subtle); border: 1px solid var(--border); border-radius: var(--radius-md); font-family: var(--font-mono); font-size: var(--fs-small); line-height: 1.55; white-space: pre-wrap; }
.hint { margin: var(--space-2) 0 0; color: var(--text-tertiary); font-size: var(--fs-small); }
@media (max-width: 1100px) { .service-detail-grid { grid-template-columns: 1fr; } }
</style>
