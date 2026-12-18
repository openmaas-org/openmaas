<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * OpenAI 兼容接入管理页。
 *
 * 统一管理租户级模型别名与推理 API Key，并提供 /v1 接口调用示例。
 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  PhArrowClockwise,
  PhArrowLeft,
  PhArrowsLeftRight,
  PhKey,
  PhPencil,
  PhPlus,
  PhTrash
} from '@phosphor-icons/vue'
import {
  ConfirmDialog,
  CopyButton,
  DataTable,
  ErrorState,
  PageHeader,
  StatusTag
} from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useResourceList } from '@/composables/useResourceList'
import { listInferences } from '@/api/inference'
import { listInferenceRoutes, type InferenceRoute } from '@/api/inferenceRoutes'
import { getRuntimeConfig } from '@/config/runtimeConfig'
import {
  deleteInferenceModelAlias,
  listInferenceModelAliases,
  listInferenceTenantApiKeys,
  revokeInferenceTenantApiKey,
  rotateInferenceTenantApiKey,
  updateInferenceModelAlias,
  type InferenceModelAlias,
  type InferenceTenantApiKey
} from '@/api/inferenceOpenAi'
import type { InferenceInstance } from '@/api/types'
import type { ColumnDef } from '@/types/ui'
import { cachedLookup } from '@/utils/lookupCache'
import { tt } from '@/utils/i18nText'
import InferenceModelAliasDialog from './InferenceModelAliasDialog.vue'
import InferenceOpenAiKeyDialog from './InferenceOpenAiKeyDialog.vue'
import InferenceApiKeyDialog from './InferenceApiKeyDialog.vue'

type TabKey = 'aliases' | 'keys' | 'guide'
type ConfirmAction = 'delete-alias' | 'rotate-key' | 'revoke-key'

const router = useRouter()
const toast = useToast()
const { formatDate } = useLocale()

const tab = ref<TabKey>('aliases')
const aliases = ref<InferenceModelAlias[]>([])
const keys = ref<InferenceTenantApiKey[]>([])
const endpoints = ref<InferenceInstance[]>([])
const routes = ref<InferenceRoute[]>([])
const aliasLoading = ref(false)
const aliasFailed = ref(false)
const keyLoading = ref(false)
const keyFailed = ref(false)
const aliasDialogVisible = ref(false)
const editingAlias = ref<InferenceModelAlias | null>(null)
const keyCreateVisible = ref(false)
const secretVisible = ref(false)
const secretKey = ref('')
const secretKeyName = ref('')
const confirm = ref<{ visible: boolean; action: ConfirmAction; id: string; name: string }>({
  visible: false, action: 'delete-alias', id: '', name: ''
})

let lastAliasSilent = false
let lastKeySilent = false

const tabs: Array<{ key: TabKey; label: string }> = [
  { key: 'aliases', label: tt('inferenceOpenAi.tabAliases', '模型别名') },
  { key: 'keys', label: tt('inferenceOpenAi.tabKeys', '推理 API Key') },
  { key: 'guide', label: tt('inferenceOpenAi.tabGuide', '接入说明') }
]

const activeLoading = computed(() => tab.value === 'aliases' ? aliasLoading.value
  : tab.value === 'keys' ? keyLoading.value : false)

const aliasColumns: ColumnDef<InferenceModelAlias>[] = [
  { key: 'alias', label: tt('inferenceOpenAi.alias', '模型别名'), width: 220, fixed: 'left' },
  { key: 'targetType', label: tt('inferenceOpenAi.targetType', '目标类型'), width: 110, align: 'center' },
  { key: 'targetId', label: tt('inferenceOpenAi.target', '目标对象'), width: 230 },
  { key: 'enabled', label: tt('inferenceOpenAi.status', '状态'), width: 90, align: 'center' },
  { key: 'description', label: tt('inferenceOpenAi.description', '说明'), width: 220 },
  { key: 'updatedAt', label: tt('inferenceOpenAi.updatedAt', '更新时间'), width: 150, align: 'center' },
  { key: 'actions', label: tt('inferenceOpenAi.actions', '操作'), width: 220, fixed: 'right', align: 'right' }
]

const keyColumns: ColumnDef<InferenceTenantApiKey>[] = [
  { key: 'name', label: tt('inferenceOpenAi.keyName', '名称'), width: 220, fixed: 'left' },
  { key: 'keyPrefix', label: tt('inferenceOpenAi.keyPrefix', 'Key 前缀'), width: 170 },
  { key: 'allowedModels', label: tt('inferenceOpenAi.keyAllowedModels', '允许模型'), width: 260 },
  { key: 'status', label: tt('inferenceOpenAi.keyStatus', '状态'), width: 100, align: 'center' },
  { key: 'expiresAt', label: tt('inferenceOpenAi.keyExpiresAt', '过期时间'), width: 160, align: 'center' },
  { key: 'createdAt', label: tt('inferenceOpenAi.keyCreatedAt', '创建时间'), width: 160, align: 'center' },
  { key: 'actions', label: tt('inferenceOpenAi.actions', '操作'), width: 180, fixed: 'right', align: 'right' }
]

const aliasList = useResourceList<InferenceModelAlias>({
  namespace: 'inferenceOpenAiAliases:v1',
  keyParts: () => 'all',
  fetch: async () => {
    aliasFailed.value = false
    const items = await listInferenceModelAliases()
    return { items, total: items.length }
  },
  apply: (items) => { aliases.value = items },
  hasRows: () => aliases.value.length > 0,
  setLoading: (value) => { aliasLoading.value = value },
  onError: (e) => {
    if (lastAliasSilent) {
      if (import.meta.env.DEV) console.warn('[Polling] aliases fetch failed:', e)
    } else {
      aliasFailed.value = true
      toast.error((e as Error).message)
    }
  }
})

const keyList = useResourceList<InferenceTenantApiKey>({
  namespace: 'inferenceOpenAiKeys:v1',
  keyParts: () => 'all',
  fetch: async () => {
    keyFailed.value = false
    const items = await listInferenceTenantApiKeys()
    return { items, total: items.length }
  },
  apply: (items) => { keys.value = items },
  hasRows: () => keys.value.length > 0,
  setLoading: (value) => { keyLoading.value = value },
  onError: (e) => {
    if (lastKeySilent) {
      if (import.meta.env.DEV) console.warn('[Polling] keys fetch failed:', e)
    } else {
      keyFailed.value = true
      toast.error((e as Error).message)
    }
  }
})

onMounted(() => {
  void loadLookups()
  void refreshAliases(false, true)
  void refreshKeys(false, true)
})

/** 加载端点/路由名称映射。 */
async function loadLookups(): Promise<void> {
  try {
    const [endpointRows, routeRows] = await Promise.all([
      cachedLookup('options:inferences', 60_000, async () => {
        const page = await listInferences({ page: 1, size: 200 })
        return page.items
      }),
      cachedLookup('options:inferenceRoutes', 60_000, listInferenceRoutes)
    ])
    endpoints.value = endpointRows
    routes.value = routeRows
  } catch {
    /* 名称映射失败不影响管理操作 */
  }
}

/** 刷新模型别名列表。 */
async function refreshAliases(silent = false, manual = false): Promise<void> {
  lastAliasSilent = silent
  await aliasList.refresh(silent, manual)
}

/** 刷新推理 Key 列表。 */
async function refreshKeys(silent = false, manual = false): Promise<void> {
  lastKeySilent = silent
  await keyList.refresh(silent, manual)
}

/** 刷新当前 Tab。 */
function refreshCurrent(): void {
  if (tab.value === 'aliases') void refreshAliases(false, true)
  else if (tab.value === 'keys') void refreshKeys(false, true)
  else {
    void refreshAliases(false, true)
    void refreshKeys(false, true)
  }
  void loadLookups()
}

/** 目标对象名称。 */
function targetName(row: InferenceModelAlias): string {
  if (row.targetType === 'endpoint') {
    return endpoints.value.find((item) => String(item.id) === row.targetId)?.name ?? `#${row.targetId}`
  }
  return routes.value.find((item) => String(item.id) === row.targetId)?.name ?? `#${row.targetId}`
}

/** 目标对象状态。 */
function targetStatus(row: InferenceModelAlias): string {
  if (row.targetType === 'endpoint') {
    return endpoints.value.find((item) => String(item.id) === row.targetId)?.status ?? ''
  }
  return routes.value.find((item) => String(item.id) === row.targetId)?.status ?? ''
}

/** Key 状态。 */
function keyStatus(key: InferenceTenantApiKey): { label: string; className: string } {
  if (key.revokedAt) {
    return { label: tt('inferenceOpenAi.keyRevoked', '已撤销'), className: 'pill--danger' }
  }
  if (key.expiresAt && new Date(key.expiresAt).getTime() <= Date.now()) {
    return { label: tt('inferenceOpenAi.keyExpired', '已过期'), className: 'pill--warning' }
  }
  return { label: tt('inferenceOpenAi.keyActive', '有效'), className: 'pill--success' }
}

/** 打开创建别名。 */
function openCreateAlias(): void {
  editingAlias.value = null
  aliasDialogVisible.value = true
}

/** 打开编辑别名。 */
function openEditAlias(row: InferenceModelAlias): void {
  editingAlias.value = row
  aliasDialogVisible.value = true
}

/** 别名保存成功。 */
function onAliasSaved(): void {
  aliasDialogVisible.value = false
  editingAlias.value = null
  void refreshAliases(false, true)
}

/** 切换别名启用状态。 */
async function toggleAlias(row: InferenceModelAlias): Promise<void> {
  try {
    await updateInferenceModelAlias(row.id, { enabled: !row.enabled })
    toast.success(tt('inferenceOpenAi.toggleSuccess', '模型别名状态已更新'))
    await refreshAliases(false, true)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 打开创建 Key。 */
function openCreateKey(): void {
  keyCreateVisible.value = true
}

/** Key 创建成功，展示一次性明文。 */
function onKeyCreated(key: InferenceTenantApiKey): void {
  secretKeyName.value = key.name
  secretKey.value = key.apiKeyOnce ?? ''
  secretVisible.value = !!secretKey.value
  void refreshKeys(false, true)
}

/** 关闭一次性明文弹窗并清空内存明文。 */
function clearSecret(): void {
  secretVisible.value = false
  secretKey.value = ''
  secretKeyName.value = ''
}

/** 打开确认框。 */
function askConfirm(action: ConfirmAction, id: string, name: string): void {
  confirm.value = { visible: true, action, id, name }
}

const confirmTitle = computed(() => {
  if (confirm.value.action === 'delete-alias') return tt('inferenceOpenAi.deleteTitle', '删除模型别名')
  if (confirm.value.action === 'rotate-key') return tt('inferenceOpenAi.keyRotateTitle', '轮换 API Key')
  return tt('inferenceOpenAi.keyRevokeTitle', '撤销 API Key')
})

const confirmMessage = computed(() => {
  if (confirm.value.action === 'delete-alias') {
    return tt('inferenceOpenAi.deleteConfirm',
      '确定删除模型别名「{alias}」？删除后客户端请求将返回 model_not_found。',
      { alias: confirm.value.name })
  }
  if (confirm.value.action === 'rotate-key') {
    return tt('inferenceOpenAi.keyRotateConfirm',
      '轮换后旧 Key 立即失效；新 Key 明文仅显示一次。')
  }
  return tt('inferenceOpenAi.keyRevokeConfirm',
    '确定撤销「{name}」？撤销后使用该 Key 的客户端将立即认证失败。',
    { name: confirm.value.name })
})

/** 执行确认动作。 */
async function onConfirm(): Promise<void> {
  const { action, id, name } = confirm.value
  confirm.value.visible = false
  try {
    if (action === 'delete-alias') {
      await deleteInferenceModelAlias(id)
      toast.success(tt('inferenceOpenAi.deleteSuccess', '模型别名已删除'))
      await refreshAliases(false, true)
      return
    }
    if (action === 'rotate-key') {
      const result = await rotateInferenceTenantApiKey(id)
      toast.success(tt('inferenceOpenAi.keyRotateSuccess', 'API Key 已轮换'))
      secretKeyName.value = result.name || name
      secretKey.value = result.apiKeyOnce ?? ''
      secretVisible.value = !!secretKey.value
      await refreshKeys(false, true)
      return
    }
    await revokeInferenceTenantApiKey(id)
    toast.success(tt('inferenceOpenAi.keyRevokeSuccess', 'API Key 已撤销'))
    await refreshKeys(false, true)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 接入基础地址。 */
const baseUrl = computed(() => {
  try {
    const gateway = getRuntimeConfig().gatewayBaseUrl.replace(/\/+$/, '')
    return `${gateway}/v1`
  } catch {
    return `${window.location.origin}/v1`
  }
})

/** 示例中使用的模型别名。 */
const sampleAlias = computed(() => aliases.value.find((item) => item.enabled)?.alias ?? 'your-model-alias')
const sampleKey = 'sk-maas_...'

const curlSnippet = computed(() => `curl ${baseUrl.value}/chat/completions \\
  -H "Authorization: Bearer ${sampleKey}" \\
  -H "Content-Type: application/json" \\
  -d '{
    "model": "${sampleAlias.value}",
    "messages": [{"role": "user", "content": "你好"}],
    "stream": false
  }'`)

const pythonSnippet = computed(() => `from openai import OpenAI

client = OpenAI(
    base_url="${baseUrl.value}",
    api_key="${sampleKey}"
)

resp = client.chat.completions.create(
    model="${sampleAlias.value}",
    messages=[{"role": "user", "content": "你好"}]
)`)

/** 返回推理列表。 */
function backToList(): void {
  void router.push('/inference')
}
</script>

<template>
  <div class="openai-page">
    <PageHeader
      :title="tt('inferenceOpenAi.title', 'OpenAI 兼容接入')"
      :subtitle="tt('inferenceOpenAi.subtitle', '使用租户级推理 API Key 与模型别名调用标准 /v1 接口')"
      :breadcrumb="[
        { label: tt('nav.inference', '推理服务'), to: '/inference' },
        { label: tt('inferenceOpenAi.title', 'OpenAI 兼容接入') }
      ]"
    >
      <template #actions>
        <button class="btn" type="button" @click="refreshCurrent">
          <PhArrowClockwise :size="15" :class="{ spin: activeLoading }" />
          {{ tt('common.refresh', '刷新') }}
        </button>
        <button v-if="tab === 'aliases'" class="btn btn--primary" type="button" @click="openCreateAlias">
          <PhPlus :size="15" weight="bold" />
          {{ tt('inferenceOpenAi.aliasCreate', '创建模型别名') }}
        </button>
        <button v-if="tab === 'keys'" class="btn btn--primary" type="button" @click="openCreateKey">
          <PhPlus :size="15" weight="bold" />
          {{ tt('inferenceOpenAi.keyCreate', '创建推理 API Key') }}
        </button>
        <button class="btn" type="button" @click="backToList">
          <PhArrowLeft :size="15" />
          {{ tt('inferenceOpenAi.backToList', '推理服务') }}
        </button>
      </template>
    </PageHeader>

    <div class="tabs" role="tablist">
      <button
        v-for="item in tabs"
        :key="item.key"
        class="tab"
        :class="{ 'is-active': tab === item.key }"
        type="button"
        role="tab"
        :aria-selected="tab === item.key"
        @click="tab = item.key"
      >
        <PhKey v-if="item.key === 'keys'" :size="15" />
        <PhArrowsLeftRight v-else :size="15" />
        {{ item.label }}
      </button>
    </div>

    <template v-if="tab === 'aliases'">
      <ErrorState v-if="aliasFailed && !aliasLoading" :message="tt('common.loadFailed', '数据加载失败')"
        @retry="() => refreshAliases(false, true)" />
      <DataTable
        v-else
        :columns="aliasColumns"
        :rows="aliases"
        :loading="aliasLoading"
        :empty-title="tt('inferenceOpenAi.aliasEmptyTitle', '暂无模型别名')"
        :empty-description="tt('inferenceOpenAi.aliasEmptyDesc', '创建别名后，客户端可通过 model 字段调用对应端点或路由')"
        :empty-action-text="tt('inferenceOpenAi.aliasCreate', '创建模型别名')"
        @empty-action="openCreateAlias"
      >
        <template #cell-alias="{ value }">
          <code class="alias-code">{{ value }}</code>
        </template>
        <template #cell-targetType="{ value }">
          <span class="pill pill--info">{{ value === 'route' ? tt('inferenceOpenAi.targetRoute', '推理路由') : tt('inferenceOpenAi.targetEndpoint', '推理端点') }}</span>
        </template>
        <template #cell-targetId="{ row }">
          <span class="target-cell">
            <span class="target-name">{{ targetName(row) }}</span>
            <StatusTag v-if="targetStatus(row)" :status="targetStatus(row)"
              :type="row.targetType === 'endpoint' ? 'inference' : 'route'" />
          </span>
        </template>
        <template #cell-enabled="{ value }">
          <span class="pill" :class="value ? 'pill--success' : 'pill--muted'">
            {{ value ? tt('inferenceOpenAi.statusEnabled', '启用') : tt('inferenceOpenAi.statusDisabled', '停用') }}
          </span>
        </template>
        <template #cell-description="{ value }">
          <span class="ellipsis" :title="String(value || '')">{{ value || '—' }}</span>
        </template>
        <template #cell-updatedAt="{ value }">
          <span class="muted">{{ value ? formatDate(String(value)) : '—' }}</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link" type="button" @click="openEditAlias(row)">
              <PhPencil :size="13" /> {{ tt('inferenceOpenAi.edit', '编辑') }}
            </button>
            <button class="link" type="button" @click="toggleAlias(row)">
              {{ row.enabled ? tt('inferenceOpenAi.disable', '停用') : tt('inferenceOpenAi.enable', '启用') }}
            </button>
            <button class="link link--danger" type="button" @click="askConfirm('delete-alias', row.id, row.alias)">
              <PhTrash :size="13" /> {{ tt('inferenceOpenAi.delete', '删除') }}
            </button>
          </div>
        </template>
      </DataTable>
    </template>

    <template v-else-if="tab === 'keys'">
      <ErrorState v-if="keyFailed && !keyLoading" :message="tt('common.loadFailed', '数据加载失败')"
        @retry="() => refreshKeys(false, true)" />
      <DataTable
        v-else
        :columns="keyColumns"
        :rows="keys"
        :loading="keyLoading"
        :empty-title="tt('inferenceOpenAi.keyEmptyTitle', '暂无推理 API Key')"
        :empty-description="tt('inferenceOpenAi.keyEmptyDesc', '创建租户级 Key 后即可通过 /v1 接口调用模型')"
        :empty-action-text="tt('inferenceOpenAi.keyCreate', '创建推理 API Key')"
        @empty-action="openCreateKey"
      >
        <template #cell-name="{ value }">
          <strong class="key-name">{{ value }}</strong>
        </template>
        <template #cell-keyPrefix="{ value }">
          <code class="alias-code">{{ value }}</code>
        </template>
        <template #cell-allowedModels="{ value }">
          <div v-if="Array.isArray(value) && value.length" class="chips">
            <span v-for="alias in value" :key="String(alias)" class="chip">{{ alias }}</span>
          </div>
          <span v-else class="pill pill--info">{{ tt('inferenceOpenAi.keyAllModels', '全部模型') }}</span>
        </template>
        <template #cell-status="{ row }">
          <span class="pill" :class="keyStatus(row).className">{{ keyStatus(row).label }}</span>
        </template>
        <template #cell-expiresAt="{ value }">
          <span class="muted">{{ value ? formatDate(String(value)) : tt('inferenceOpenAi.keyNeverExpires', '永不过期') }}</span>
        </template>
        <template #cell-createdAt="{ value }">
          <span class="muted">{{ value ? formatDate(String(value)) : '—' }}</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link" type="button" @click="askConfirm('rotate-key', row.id, row.name)">
              {{ tt('inferenceOpenAi.keyRotate', '轮换') }}
            </button>
            <button v-if="!row.revokedAt" class="link link--danger" type="button"
              @click="askConfirm('revoke-key', row.id, row.name)">
              {{ tt('inferenceOpenAi.keyRevoke', '撤销') }}
            </button>
            <span v-else class="muted">{{ tt('inferenceOpenAi.keyRevoked', '已撤销') }}</span>
          </div>
        </template>
      </DataTable>
    </template>

    <section v-else class="guide">
      <div class="panel guide-card">
        <h3 class="guide-title">{{ tt('inferenceOpenAi.guideBaseUrl', 'OpenAI Base URL') }}</h3>
        <div class="code-row">
          <code class="code-value">{{ baseUrl }}</code>
          <CopyButton :text="baseUrl" />
        </div>
        <div class="kv">
          <span>{{ tt('inferenceOpenAi.guideAuth', 'Authorization') }}</span>
          <code>Bearer {{ sampleKey }}</code>
        </div>
        <div class="kv">
          <span>{{ tt('inferenceOpenAi.guideModel', '模型别名') }}</span>
          <code>{{ sampleAlias }}</code>
        </div>
        <p class="guide-hint">{{ tt('inferenceOpenAi.guideHint', 'API Key 仅负责认证与模型范围控制；model 用于选择端点或路由。路由别名支持通过 X-MaaS-Session-Id 或 user 进行 sticky 会话。') }}</p>
        <p v-if="!aliases.some((item) => item.enabled)" class="guide-warning">
          {{ tt('inferenceOpenAi.guideNoAlias', '尚未创建模型别名，示例中的模型名仅为占位符') }}
        </p>
        <p class="guide-hint">{{ tt('inferenceOpenAi.guideStreamHint', '支持非流式 JSON 与流式 SSE；当前兼容 chat/completions 与 models 接口。') }}</p>
      </div>

      <div class="panel guide-card">
        <div class="guide-head">
          <h3 class="guide-title">{{ tt('inferenceOpenAi.guideCurl', 'curl 示例') }}</h3>
          <CopyButton :text="curlSnippet" />
        </div>
        <pre class="code-block">{{ curlSnippet }}</pre>
      </div>

      <div class="panel guide-card">
        <div class="guide-head">
          <h3 class="guide-title">{{ tt('inferenceOpenAi.guidePython', 'OpenAI Python SDK 示例') }}</h3>
          <CopyButton :text="pythonSnippet" />
        </div>
        <pre class="code-block">{{ pythonSnippet }}</pre>
      </div>
    </section>

    <InferenceModelAliasDialog
      :visible="aliasDialogVisible"
      :alias="editingAlias"
      @close="aliasDialogVisible = false; editingAlias = null"
      @success="onAliasSaved"
    />

    <InferenceOpenAiKeyDialog
      :visible="keyCreateVisible"
      :aliases="aliases"
      @close="keyCreateVisible = false"
      @success="onKeyCreated"
    />

    <InferenceApiKeyDialog
      :visible="secretVisible"
      :api-key="secretKey"
      :endpoint-name="secretKeyName"
      @close="clearSecret"
    />

    <ConfirmDialog
      v-model:visible="confirm.visible"
      :title="confirmTitle"
      :message="confirmMessage"
      :danger="confirm.action !== 'rotate-key'"
      @confirm="onConfirm"
    />
  </div>
</template>

<style scoped>
.openai-page { display: flex; flex-direction: column; }
.tabs { display: flex; gap: var(--space-1); margin-bottom: var(--space-4); border-bottom: 1px solid var(--border); }
.tab { display: inline-flex; align-items: center; gap: var(--space-1); height: 36px; padding: 0 var(--space-3); border: none; border-bottom: 2px solid transparent; background: transparent; color: var(--text-secondary); cursor: pointer; font: inherit; font-size: var(--fs-small); }
.tab:hover { color: var(--text-primary); }
.tab.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: var(--fw-semibold); }
.alias-code { font-family: var(--font-mono); font-size: var(--fs-mono); color: var(--text-primary); overflow-wrap: anywhere; }
.target-cell { display: flex; flex-direction: column; align-items: flex-start; gap: 4px; }
.target-name { max-width: 210px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ellipsis { display: block; max-width: 210px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--text-secondary); }
.muted { color: var(--text-secondary); font-size: var(--fs-small); }
.row-actions { display: inline-flex; align-items: center; justify-content: flex-end; gap: var(--space-2); }
.link { display: inline-flex; align-items: center; gap: 4px; border: none; background: none; padding: 0; color: var(--color-primary); cursor: pointer; font-size: var(--fs-small); }
.link--danger { color: var(--color-danger); }
.pill { display: inline-flex; align-items: center; padding: 2px 8px; border-radius: 999px; font-size: var(--fs-caption); white-space: nowrap; }
.pill--success { color: var(--color-success); background: var(--color-success-soft, var(--bg-subtle)); }
.pill--warning { color: var(--color-warning); background: var(--color-warning-soft, var(--bg-subtle)); }
.pill--danger { color: var(--color-danger); background: var(--color-danger-soft, var(--bg-subtle)); }
.pill--info { color: var(--color-primary); background: var(--color-primary-soft, var(--bg-subtle)); }
.pill--muted { color: var(--text-secondary); background: var(--bg-subtle); }
.chips { display: flex; flex-wrap: wrap; gap: 4px; }
.chip { display: inline-block; max-width: 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; padding: 2px 7px; border-radius: var(--radius-sm); background: var(--bg-subtle); color: var(--text-secondary); font-size: var(--fs-caption); }
.key-name { font-weight: var(--fw-medium); }
.guide { display: flex; flex-direction: column; gap: var(--space-3); }
.guide-card { padding: var(--space-4); }
.guide-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); }
.guide-title { margin: 0 0 var(--space-3); font-size: var(--fs-h3); font-weight: var(--fw-semibold); }
.guide-head .guide-title { margin: 0; }
.code-row { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-subtle); }
.code-value { flex: 1; min-width: 0; overflow-wrap: anywhere; font-family: var(--font-mono); font-size: var(--fs-mono); }
.kv { display: flex; align-items: center; gap: var(--space-3); margin-top: var(--space-3); color: var(--text-secondary); font-size: var(--fs-small); }
.kv code { color: var(--text-primary); font-family: var(--font-mono); overflow-wrap: anywhere; }
.guide-hint { margin: var(--space-3) 0 0; color: var(--text-secondary); font-size: var(--fs-small); line-height: 1.6; }
.guide-warning { margin: var(--space-3) 0 0; color: var(--color-warning); font-size: var(--fs-small); }
.code-block { margin: 0; padding: var(--space-3); overflow: auto; border-radius: var(--radius-md); background: var(--bg-subtle); color: var(--text-primary); font-family: var(--font-mono); font-size: var(--fs-mono); line-height: 1.6; white-space: pre; }
.btn { display: inline-flex; align-items: center; gap: var(--space-1); height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.spin { animation: maas-spin 0.9s linear infinite; }
@keyframes maas-spin { from { transform: rotate(0); } to { transform: rotate(360deg); } }
@media (max-width: 720px) {
  .tabs { overflow-x: auto; }
  .tab { flex: none; }
  .row-actions { flex-wrap: wrap; }
}
</style>
