<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 统一模型体验入口：服务发现、能力筛选、收藏、最近使用与客户端跳转。 */
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  PhArrowRight, PhChatCircleDots, PhImage, PhMicrophone, PhSparkle, PhSpeakerHigh,
  PhStar, PhTerminalWindow
} from '@phosphor-icons/vue'
import {
  ErrorState, FilterDropdown, PageHeader, RefreshControl, SearchInput, StatusTag
} from '@/components/common'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useResourceList } from '@/composables/useResourceList'
import { useToast } from '@/composables/useToast'
import { listModelServices, type ModelService, type ModelServiceStatus } from '@/api/modelServices'
import { tt } from '@/utils/i18nText'
import { serviceDescription, serviceDisplayName } from '@/utils/modelServiceMeta'

const router = useRouter()
const toast = useToast()
const FAVORITES_KEY = 'maas.playground.favorites.v1'
const RECENT_KEY = 'maas.playground.recent.v1'

const services = ref<ModelService[]>([])
const loading = ref(false)
const failed = ref(false)
const keyword = ref('')
const capability = ref<string | number | null>(null)
const status = ref<string | number | null>('available')
const favoritesOnly = ref(false)
const favorites = ref<Set<string>>(readFavorites())
const recent = ref<string[]>(readRecent())
let lastSilent = false

const capabilityOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('playground.capability.chat', '对话'), value: 'chat' },
  { label: tt('playground.capability.mediaGen', '图片生成'), value: 'media_gen' },
  { label: tt('playground.capability.speech', '语音'), value: 'speech' }
]
const unavailableCount = computed(() => services.value.filter((service) => !isAvailable(service.status)).length)

const statusOptions = [
  { label: tt('common.all', '全部'), value: null },
  { label: tt('playground.status.available', '可用'), value: 'available' },
  { label: tt('playground.status.stopped', '已停止'), value: 'stopped' },
  { label: tt('playground.status.failed', '异常'), value: 'failed' }
]

/** 读取收藏服务 ID。 */
function readFavorites(): Set<string> {
  try {
    const raw = localStorage.getItem(FAVORITES_KEY)
    return new Set<string>(raw ? JSON.parse(raw) as string[] : [])
  } catch {
    return new Set()
  }
}

/** 读取最近使用服务 ID。 */
function readRecent(): string[] {
  try {
    const raw = localStorage.getItem(RECENT_KEY)
    return raw ? JSON.parse(raw) as string[] : []
  } catch {
    return []
  }
}

/** 持久化收藏。 */
function persistFavorites(): void {
  try { localStorage.setItem(FAVORITES_KEY, JSON.stringify([...favorites.value])) } catch { /* ignore */ }
}

/** 持久化最近使用。 */
function persistRecent(): void {
  try { localStorage.setItem(RECENT_KEY, JSON.stringify(recent.value)) } catch { /* ignore */ }
}

const serviceList = useResourceList<ModelService>({
  namespace: 'model-services:v1',
  keyParts: () => 'all',
  fetch: async () => {
    failed.value = false
    const items = await listModelServices()
    return { items, total: items.length }
  },
  apply: (items, _total, silent) => {
    services.value = items
    if (!silent) failed.value = false
  },
  hasRows: () => services.value.length > 0,
  setLoading: (value) => { loading.value = value },
  onError: (error) => {
    if (!lastSilent) {
      failed.value = true
      toast.error((error as Error).message)
    }
  }
})

/** 拉取目录；silent=后台静默，manual=手动刷新显示加载态。 */
async function fetchList(silent = false, manual = false): Promise<void> {
  lastSilent = silent
  await serviceList.refresh(silent, manual)
}

const auto = useAutoRefresh({
  key: 'model-services',
  fetch: (silent, manual) => fetchList(silent, manual),
  defaultInterval: 10
})

/** 是否可用。 */
function isAvailable(value: ModelServiceStatus): boolean {
  return value === 'ready' || value === 'degraded'
}

/** 服务排序：收藏 > 最近使用 > 可用状态 > 名称。 */
const filtered = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  const recentIndex = new Map(recent.value.map((id, i) => [id, i]))
  const statusRank: Record<ModelServiceStatus, number> = {
    ready: 0, degraded: 1, starting: 2, stopped: 3, draining: 4, failed: 5, disabled: 6, draft: 7
  }
  return services.value.filter((service) => {
    if (capability.value && service.capability !== capability.value) return false
    if (status.value === 'available' && !isAvailable(service.status)) return false
    if (status.value === 'stopped' && !['stopped', 'draining', 'draft'].includes(service.status)) return false
    if (status.value === 'failed' && !['failed', 'disabled'].includes(service.status)) return false
    if (favoritesOnly.value && !favorites.value.has(service.serviceId)) return false
    if (!kw) return true
    return [
      serviceDisplayName(service), service.name, serviceDescription(service),
      service.metadata.baseModelName, service.metadata.engine, ...service.tags
    ].filter(Boolean).some((value) => String(value).toLowerCase().includes(kw))
  }).sort((a, b) => {
    const fav = Number(favorites.value.has(b.serviceId)) - Number(favorites.value.has(a.serviceId))
    if (fav !== 0) return fav
    const ar = recentIndex.get(a.serviceId) ?? Number.MAX_SAFE_INTEGER
    const br = recentIndex.get(b.serviceId) ?? Number.MAX_SAFE_INTEGER
    if (ar !== br) return ar - br
    const sr = statusRank[a.status] - statusRank[b.status]
    if (sr !== 0) return sr
    return a.displayName.localeCompare(b.displayName)
  })
})

/** 能力图标。 */
function capabilityIcon(service: ModelService) {
  if (service.capability === 'chat') return PhChatCircleDots
  if (service.capability === 'speech') {
    return service.metadata.speechMode === 'tts' ? PhSpeakerHigh : PhMicrophone
  }
  return PhImage
}

/** 能力名称。 */
function capabilityLabel(service: ModelService): string {
  if (service.capability === 'chat') return tt('playground.capability.chat', '对话')
  if (service.capability === 'speech') {
    return service.metadata.speechMode === 'tts'
      ? tt('playground.capability.tts', '语音合成')
      : tt('playground.capability.asr', '语音转写')
  }
  return tt('playground.capability.mediaGen', '图片生成')
}

/** 服务状态映射到现有状态标签。 */
function statusForTag(value: ModelServiceStatus): string {
  if (value === 'ready') return 'running'
  if (value === 'starting') return 'deploying'
  if (value === 'draining') return 'stopping'
  if (value === 'draft') return 'creating'
  if (value === 'disabled') return 'stopped'
  return value
}

/** 成熟度标签。 */
function maturityLabel(service: ModelService): string {
  if (service.maturity === 'ga') return tt('playground.maturity.ga', '正式')
  if (service.maturity === 'beta') return tt('playground.maturity.beta', 'Beta')
  return tt('playground.maturity.preview', '预览')
}

/** 卡片元信息。 */
function metaItems(service: ModelService): string[] {
  if (service.capability === 'chat') {
    return [
      service.metadata.baseModelName || (service.metadata.baseModelId ? tt('playground.modelHash', '模型 #{id}', { id: service.metadata.baseModelId }) : ''),
      service.metadata.engine || '',
      service.metadata.contextLength ? `${service.metadata.contextLength} tokens` : ''
    ].filter(Boolean)
  }
  if (service.capability === 'speech') {
    const max = service.metadata.speechMode === 'tts' ? tt('playground.ttsLimit', '200 字') : tt('playground.asrLimit', '5 分钟')
    return [service.metadata.speechMode === 'tts' ? tt('playground.ttsMode', '文本转音频') : tt('playground.asrMode', '文件转文本'), max,
      service.metadata.engine || ''].filter(Boolean)
  }
  return [
    service.metadata.workerCount != null ? `${service.metadata.workerCount} workers` : '',
    service.metadata.maxResolution ? `${service.metadata.maxResolution}px` : '',
    service.capacity?.queueDepth ? `${service.capacity.queueDepth} queued` : ''
  ].filter(Boolean)
}

/** 是否可进入客户端。 */
function canOpen(service: ModelService): boolean {
  if (service.capability === 'media_gen') {
    return service.status === 'ready' && (service.metadata.workerCount ?? 0) > 0
  }
  return isAvailable(service.status)
}

/** 打开服务 API 调试台。 */
function debugService(service: ModelService): void {
  markRecent(service)
  void router.push(`/playground/debug/${encodeURIComponent(service.serviceId)}`)
}

/** 服务详情路径。 */
function detailPath(service: ModelService): string {
  return `/playground/service/${encodeURIComponent(service.serviceId)}`
}

/** 客户端按钮文案。 */
function openLabel(service: ModelService): string {
  if (service.capability === 'chat') return tt('playground.openChat', '开始对话')
  if (service.capability === 'speech') {
    return service.metadata.speechMode === 'tts'
      ? tt('playground.openTts', '开始合成')
      : tt('playground.openAsr', '开始转写')
  }
  return tt('playground.openGenerate', '开始生成')
}

/** 管理页按钮文案。 */
function manageLabel(service: ModelService): string {
  if (service.capability === 'chat') return tt('playground.manageService', '管理服务')
  if (service.capability === 'speech') return tt('playground.serviceDetail', '服务详情')
  return tt('playground.viewTasks', '查看任务')
}

/** 记录最近使用。 */
function markRecent(service: ModelService): void {
  recent.value = [service.serviceId, ...recent.value.filter((id) => id !== service.serviceId)].slice(0, 12)
  persistRecent()
}

/** 切换收藏。 */
function toggleFavorite(service: ModelService): void {
  const next = new Set(favorites.value)
  if (next.has(service.serviceId)) next.delete(service.serviceId)
  else next.add(service.serviceId)
  favorites.value = next
  persistFavorites()
}

/** 进入客户端。 */
function openService(service: ModelService): void {
  if (!canOpen(service)) return
  markRecent(service)
  if (service.capability === 'chat' && service.metadata.endpointId) {
    void router.push({
      name: 'playgroundChat',
      params: { id: service.metadata.endpointId },
      query: { name: serviceDisplayName(service) }
    })
    return
  }
  if (service.capability === 'media_gen') {
    void router.push(`/playground/media-gen/${service.serviceId}`)
    return
  }
  if (service.capability === 'speech') {
    void router.push(`/playground/speech/${encodeURIComponent(service.serviceId)}`)
  }
}

/** 进入管理页。 */
function manageService(service: ModelService): void {
  markRecent(service)
  if (service.capability === 'chat' && service.metadata.endpointId) {
    void router.push(`/inference/${service.metadata.endpointId}`)
    return
  }
  if (service.capability === 'speech') {
    void router.push(`/playground/service/${encodeURIComponent(service.serviceId)}`)
    return
  }
  void router.push(`/playground/media-gen/${service.serviceId}`)
}

/** 重置筛选。 */
function resetFilters(): void {
  keyword.value = ''
  capability.value = null
  status.value = 'available'
  favoritesOnly.value = false
}
</script>

<template>
  <div>
    <PageHeader :title="tt('playground.title', '模型体验')"
      :subtitle="tt('playground.subtitle', '从统一入口使用已部署的对话、图片生成等模型服务')">
      <template #actions>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value"
          :last-at="auto.lastAt.value" :loading="loading"
          @update:enabled="(v: boolean) => (auto.enabled.value = v)"
          @update:interval="(v: number) => (auto.interval.value = v)"
          @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('playground.searchPlaceholder', '搜索服务、模型或能力')" />
      <span class="toolbar-sep" aria-hidden="true" />
      <FilterDropdown v-model="capability" :options="capabilityOptions" :label="tt('playground.filterCapability', '能力')" />
      <FilterDropdown v-model="status" :options="statusOptions" :label="tt('playground.filterStatus', '状态')" />
      <button class="btn" type="button" :class="{ 'is-active': favoritesOnly }" @click="favoritesOnly = !favoritesOnly">
        <PhStar :size="14" :weight="favoritesOnly ? 'fill' : 'regular'" />
        {{ tt('playground.favoritesOnly', '只看收藏') }}
      </button>
      <button class="btn" type="button" @click="resetFilters">{{ tt('common.reset', '重置') }}</button>
      <span v-if="status === 'available' && unavailableCount" class="filter-hint">
        {{ tt('playground.hiddenUnavailable', '已隐藏 {n} 个不可用服务', { n: unavailableCount }) }}
      </span>
    </div>

    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => fetchList()" />

    <template v-else>
      <div v-if="loading && !services.length" class="service-grid">
        <div v-for="i in 3" :key="i" class="service-card service-card--skeleton" aria-hidden="true" />
      </div>
      <div v-else-if="filtered.length" class="service-grid">
        <article v-for="service in filtered" :key="service.serviceId" class="service-card"
          :class="{ 'is-favorite': favorites.has(service.serviceId) }">
          <header class="service-card__head">
            <div class="service-card__icon" :class="`is-${service.capability}`">
              <component :is="capabilityIcon(service)" :size="20" />
            </div>
            <div class="service-card__title">
              <router-link class="service-title-link" :to="detailPath(service)">{{ serviceDisplayName(service) }}</router-link>
              <p>{{ service.name }}</p>
            </div>
            <button class="debug-btn" type="button" :title="tt('playground.debug', 'API 调试')"
              :aria-label="tt('playground.debug', 'API 调试')" @click="debugService(service)">
              <PhTerminalWindow :size="16" />
            </button>
            <button class="star-btn" type="button" :class="{ 'is-on': favorites.has(service.serviceId) }"
              :aria-label="favorites.has(service.serviceId) ? tt('playground.unfavorite', '取消收藏') : tt('playground.favorite', '收藏')"
              :title="favorites.has(service.serviceId) ? tt('playground.unfavorite', '取消收藏') : tt('playground.favorite', '收藏')"
              @click="toggleFavorite(service)">
              <PhStar :size="17" :weight="favorites.has(service.serviceId) ? 'fill' : 'regular'" />
            </button>
          </header>

          <p class="service-card__desc">{{ serviceDescription(service) || tt('playground.noDescription', '暂无描述') }}</p>

          <div class="service-card__chips">
            <span class="chip chip--capability">{{ capabilityLabel(service) }}</span>
            <StatusTag :status="statusForTag(service.status)" type="inference" />
            <span class="chip chip--maturity">{{ maturityLabel(service) }}</span>
            <span v-if="service.capability === 'chat' && service.metadata.requiresApiKey" class="chip chip--auth">
              {{ tt('playground.requiresApiKey', '需 API Key') }}
            </span>
          </div>

          <div class="service-card__meta">
            <span v-for="item in metaItems(service)" :key="item">{{ item }}</span>
            <span v-if="!metaItems(service).length">—</span>
          </div>

          <footer class="service-card__foot">
            <button class="btn btn--primary" type="button" :disabled="!canOpen(service)"
              :title="canOpen(service) ? '' : tt('playground.serviceUnavailable', '服务当前不可用，请先管理服务')"
              @click="openService(service)">
              <component :is="capabilityIcon(service)" :size="15" />
              {{ openLabel(service) }}
              <PhArrowRight :size="14" />
            </button>
            <button class="btn" type="button" @click="manageService(service)">{{ manageLabel(service) }}</button>
          </footer>
        </article>
      </div>

      <div v-else class="empty">
        <PhSparkle :size="28" />
        <h3>{{ tt('playground.emptyTitle', '没有匹配的模型服务') }}</h3>
        <p>{{ tt('playground.emptyDesc', '调整筛选条件，或先在推理服务中部署一个服务') }}</p>
        <button class="btn" type="button" @click="resetFilters">{{ tt('common.reset', '重置') }}</button>
      </div>
    </template>
  </div>
</template>

<style scoped>
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); margin-bottom: var(--space-4); }
.toolbar-sep { width: 1px; height: 20px; background: var(--border); margin: 0 var(--space-1); }
.filter-hint { color: var(--text-tertiary); font-size: var(--fs-small); }
.btn.is-active { color: var(--color-primary); border-color: var(--color-primary); background: var(--color-primary-soft, rgba(79,124,255,0.08)); }
.service-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: var(--space-4); }
.service-card {
  display: flex; flex-direction: column; gap: var(--space-3); min-height: 230px;
  padding: var(--space-4); background: var(--bg-surface); border: 1px solid var(--border);
  border-radius: var(--radius-lg); transition: border-color var(--transition-fast), box-shadow var(--transition-fast);
}
.service-card:hover { border-color: var(--color-primary); box-shadow: var(--shadow-sm); }
.service-card.is-favorite { border-color: color-mix(in srgb, var(--color-warning) 40%, var(--border)); }
.service-card--skeleton { min-height: 230px; background: linear-gradient(90deg, var(--bg-surface), var(--bg-hover), var(--bg-surface)); background-size: 200% 100%; animation: shimmer 1.2s linear infinite; }
@keyframes shimmer { to { background-position: -200% 0; } }
.service-card__head { display: flex; align-items: flex-start; gap: var(--space-3); }
.service-card__icon { display: inline-flex; align-items: center; justify-content: center; width: 38px; height: 38px; flex: none; border-radius: var(--radius-md); background: var(--bg-subtle); color: var(--color-primary); }
.service-card__icon.is-media_gen { color: var(--color-info); background: var(--color-info-soft); }
.service-card__title { flex: 1; min-width: 0; }
.service-title-link { display: block; margin: 0; color: var(--text-primary); font-size: var(--fs-body); font-weight: var(--fw-semibold); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.service-title-link:hover { color: var(--color-primary); }
.service-card__title p { margin: 2px 0 0; color: var(--text-tertiary); font-size: var(--fs-small); font-family: var(--font-mono); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.debug-btn { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border: 1px solid transparent; border-radius: var(--radius-sm); background: transparent; color: var(--text-tertiary); cursor: pointer; }
.debug-btn:hover { background: var(--bg-hover); color: var(--color-primary); }
.star-btn { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border: 1px solid transparent; border-radius: var(--radius-sm); background: transparent; color: var(--text-tertiary); cursor: pointer; }
.star-btn:hover { background: var(--bg-hover); color: var(--color-warning); }
.star-btn.is-on { color: var(--color-warning); }
.service-card__desc { margin: 0; min-height: 2.8em; color: var(--text-secondary); font-size: var(--fs-small); line-height: 1.5; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.service-card__chips { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); }
.chip { display: inline-flex; align-items: center; padding: 1px 7px; border: 1px solid var(--border); border-radius: 999px; color: var(--text-secondary); font-size: var(--fs-small); }
.chip--capability { color: var(--color-primary); border-color: color-mix(in srgb, var(--color-primary) 35%, var(--border)); }
.chip--maturity { color: var(--text-tertiary); }
.chip--auth { color: var(--color-warning); border-color: color-mix(in srgb, var(--color-warning) 35%, var(--border)); }
.service-card__meta { display: flex; flex-wrap: wrap; gap: var(--space-1) var(--space-3); color: var(--text-tertiary); font-size: var(--fs-small); min-height: 1.4em; }
.service-card__meta span + span::before { content: '·'; margin-right: var(--space-3); color: var(--border-strong, var(--border)); }
.service-card__foot { display: flex; gap: var(--space-2); margin-top: auto; }
.service-card__foot .btn { flex: 1; }
.empty { display: flex; flex-direction: column; align-items: center; gap: var(--space-2); padding: 64px var(--space-4); color: var(--text-secondary); text-align: center; }
.empty svg { color: var(--color-primary); }
.empty h3 { margin: 0; color: var(--text-primary); font-size: var(--fs-h4); }
.empty p { margin: 0 0 var(--space-2); font-size: var(--fs-small); }
</style>
