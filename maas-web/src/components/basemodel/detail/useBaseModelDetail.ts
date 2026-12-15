/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 基座模型详情共享状态与逻辑（详情页 Tabs：概览 / 扫描分析 / 模型变体）。
 *
 * 由 `BaseModelDetailView` 调用并 `provide`，三个 Tab 子组件 `inject` 复用，
 * 避免 props 爆炸。数据按 Tab 懒加载；SSE 单流（pull-task,asset-scan）仅刷新激活 Tab。
 */
import { computed, inject, nextTick, onMounted, reactive, ref, watch, type InjectionKey } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  getBaseModel, getBaseModelPulls, listModelVariants, deleteBaseModel,
  ackModelVariant, rescanModelVariant, abandonModelVariant,
  batchAckModelVariants, batchRescanModelVariants, batchAbandonModelVariants,
  getAssetScanSummary, triggerAssetScan, cancelAssetScan, replayAssetScan,
  type AssetScanTask, type ScanStage, type ScanVariantSummary
} from '@/api/baseModels'
import { ConflictError } from '@/api/client'
import { cancelPullTask, pausePullTask, resumePullTask } from '@/api/pullTasks'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useProgressRate } from '@/composables/useProgressRate'
import { useEventStream } from '@/composables/useEventStream'
import { usePolling } from '@/composables/usePolling'
import type { BaseModel, ModelAssetVariant, PullTaskBrief, PullTaskStatus } from '@/api/types'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { avgEtaSeconds, avgRateBps, freshBytes } from '@/utils/pullRate'
import { pullStatusLabel } from '@/utils/pullText'
import { variantTone, type Tone } from '@/utils/assetStatus'
import { announce } from '@/utils/announcer'

export type DetailTab = 'overview' | 'scan' | 'variants'

/** 详情页共享 API（reactive 已解包 ref）。 */
export interface BaseModelDetailApi {
  id: string
  tab: DetailTab
  setTab: (t: DetailTab) => void
  // 概览
  model: BaseModel | null
  loading: boolean
  failed: boolean
  statusConclusion: { text: string; tone: string }
  pulls: PullTaskBrief[]
  pullsLoading: boolean
  pullsExpanded: boolean
  columns: ColumnDef<PullTaskBrief>[]
  latestAvgRate: number | null
  latestAvgEta: number | null
  latestStatus?: PullTaskStatus
  rate: ReturnType<typeof useProgressRate>
  previewExpanded: boolean
  togglePreview: () => void
  onCancelLatest: () => Promise<void>
  onPauseLatest: () => Promise<void>
  onResumeLatest: () => Promise<void>
  onPullSuccess: (taskId: string) => void
  onDelete: () => Promise<void>
  pullVisible: boolean
  confirmVisible: boolean
  // 变体
  variants: ModelAssetVariant[]
  variantsLoading: boolean
  variantView: 'chips' | 'list'
  setVariantView: (v: 'chips' | 'list') => void
  variantTone: typeof variantTone
  variantQuery: string
  variantStatusFilter: 'all' | 'action' | 'failed' | 'warn' | 'ready' | 'blocked' | 'quarantined'
  variantCounts: Record<string, number>
  variantPinAction: boolean
  setPinAction: (v: boolean) => void
  variantDensity: 'compact' | 'detailed'
  setDensity: (v: 'compact' | 'detailed') => void
  variantSortKey: 'variant' | 'status' | 'sizeBytes'
  variantSortDir: 'asc' | 'desc'
  filteredVariants: ModelAssetVariant[]
  visibleVariants: ModelAssetVariant[]
  hasMoreVariants: boolean
  showMoreVariants: () => void
  setSort: (key: 'variant' | 'status' | 'sizeBytes') => void
  variantsFailed: boolean
  variantsBadgeCount: number
  selectedVariantIds: string[]
  toggleSelect: (id: string) => void
  selectAllFiltered: () => void
  clearSelection: () => void
  batchBusy: boolean
  batchAck: (approved: boolean) => Promise<void>
  batchRescan: () => Promise<void>
  batchAbandon: () => Promise<void>
  onAck: (v: ModelAssetVariant) => Promise<void>
  askReject: (v: ModelAssetVariant) => void
  onReject: () => Promise<void>
  isDisposition: (v: ModelAssetVariant) => boolean
  onRescan: (v: ModelAssetVariant) => Promise<void>
  askAbandon: (v: ModelAssetVariant) => void
  onAbandon: () => Promise<void>
  rejectVisible: boolean
  rejectTarget: ModelAssetVariant | null
  abandonVisible: boolean
  abandonTarget: ModelAssetVariant | null
  acking: boolean
  archText: (v: ModelAssetVariant) => string
  quantText: (v: ModelAssetVariant) => string
  licenseText: (v: ModelAssetVariant) => string
  provenanceText: (v: ModelAssetVariant) => string
  // 扫描
  scanTask: AssetScanTask | null
  scanEvents: Array<Record<string, unknown>>
  scanStageMap: Record<string, ScanStage[]>
  scanSummaryMap: Record<string, ScanVariantSummary>
  scanLoading: boolean
  scanFailed: boolean
  scanConfirmVisible: boolean
  scanCancelling: boolean
  scanBadgeCount: number
  scanSummary: Record<string, number> | null
  scanFailedVariants: Array<{ variant: string; reason: string }>
  scanVisible: boolean
  scanTarget: ModelAssetVariant | null
  securityLevel: (variant: string) => string
  normalizedId: (variant: string) => string
  fileCount: (variant: string) => number
  scanStageTone: (s: ScanStage) => Tone
  scanStageLabel: (k: string) => string
  scanStatusLabel: (s: string) => string
  scanReason: (c?: string | null) => string
  openScan: (v: ModelAssetVariant) => void
  openScanByVariant: (variant: string) => Promise<void>
  startScan: () => Promise<void>
  askReanalyze: () => void
  doReanalyze: () => Promise<void>
  onCancelScan: () => Promise<void>
  onReplayScan: () => Promise<void>
  onScanChanged: () => void
  // 通用
  load: () => Promise<void>
  loadVariants: () => Promise<void>
  loadScan: () => Promise<void>
  parseJson: (t?: string | null) => Record<string, unknown> | null
  objOf: (t?: string | null) => Record<string, unknown> | null
  arrText: (v: unknown) => string
}

export const BASE_MODEL_DETAIL_KEY: InjectionKey<BaseModelDetailApi> = Symbol('baseModelDetail')

/** 在子组件中取共享 API。 */
export function useBaseModelDetailContext(): BaseModelDetailApi {
  const api = inject(BASE_MODEL_DETAIL_KEY)
  if (!api) throw new Error('BaseModelDetail context not provided')
  return api
}

function readTab(route: ReturnType<typeof useRoute>): DetailTab {
  const q = route.query.tab
  if (q === 'scan' || q === 'variants' || q === 'overview') return q
  try {
    const s = localStorage.getItem('maas.baseModel.tab')
    if (s === 'scan' || s === 'variants') return s
  } catch { /* ignore */ }
  return 'overview'
}

/** 创建详情页共享状态。 */
export function useBaseModelDetail(): BaseModelDetailApi {
  const route = useRoute()
  const router = useRouter()
  const toast = useToast()
  const { formatDate } = useLocale()
  const rate = useProgressRate()

  const id = computed(() => String(route.params.id))
  const model = ref<BaseModel | null>(null)
  const loading = ref(true)
  const failed = ref(false)

  const pulls = ref<PullTaskBrief[]>([])
  const pullsLoading = ref(false)
  const pullsExpanded = ref(true)
  const pullVisible = ref(false)
  const confirmVisible = ref(false)

  const latestAvgRate = ref<number | null>(null)
  const latestAvgEta = ref<number | null>(null)
  const latestStatus = computed(() => model.value?.latestPullTask?.status)

  // ---- Tab ----
  const tab = ref<DetailTab>(readTab(route))
  const scanLoaded = ref(false)
  const variantsLoaded = ref(false)

  async function ensureVariants(): Promise<void> {
    if (variantsLoaded.value) return
    await loadVariants()
  }
  async function ensureScan(): Promise<void> {
    if (scanLoaded.value) return
    await loadScan()
  }
  /** 各 Tab 滚动位置（切换/返回保持）。 */
  const tabScroll: Record<DetailTab, number> = { overview: 0, scan: 0, variants: 0 }
  function setTab(t: DetailTab): void {
    if (tab.value === t) return
    tabScroll[tab.value] = window.scrollY
    try { localStorage.setItem('maas.baseModel.tab', t) } catch { /* ignore */ }
    void router.replace({ query: { ...route.query, tab: t === 'overview' ? undefined : t } })
  }
  watch(() => route.query.tab, (q) => {
    const t: DetailTab = q === 'scan' || q === 'variants' ? q : 'overview'
    if (t !== tab.value) tabScroll[tab.value] = window.scrollY
    tab.value = t
    if (t === 'scan') void ensureScan()
    if (t === 'variants') void ensureVariants()
    void nextTick(() => requestAnimationFrame(() => window.scrollTo(0, tabScroll[t])))
  })

  // ---- 变体资产 ----
  const variants = ref<ModelAssetVariant[]>([])
  const variantsLoading = ref(false)
  const rejectVisible = ref(false)
  const rejectTarget = ref<ModelAssetVariant | null>(null)
  const abandonVisible = ref(false)
  const abandonTarget = ref<ModelAssetVariant | null>(null)
  const acking = ref(false)
  const scanVisible = ref(false)
  const scanTarget = ref<ModelAssetVariant | null>(null)

  // ---- 扫描 ----
  const scanTask = ref<AssetScanTask | null>(null)
  const scanEvents = ref<Array<Record<string, unknown>>>([])
  const scanStageMap = ref<Record<string, ScanStage[]>>({})
  const scanSummaryMap = ref<Record<string, ScanVariantSummary>>({})
  const scanLoading = ref(false)
  const scanConfirmVisible = ref(false)
  const scanCancelling = ref(false)
  const scanFailed = ref(false)
  const variantsFailed = ref(false)
  /** 分批渲染上限（超多变体时逐步显示）。 */
  const variantLimit = ref(60)

  // ---- 变体筛选/排序/批量 ----
  const variantView = ref<'chips' | 'list'>(readVariantView())
  function readVariantView(): 'chips' | 'list' {
    try { return localStorage.getItem('maas.baseModel.variantView') === 'list' ? 'list' : 'chips' } catch { return 'chips' }
  }
  function setVariantView(v: 'chips' | 'list'): void {
    variantView.value = v
    try { localStorage.setItem('maas.baseModel.variantView', v) } catch { /* ignore */ }
  }
  const variantQuery = ref('')
  const variantSortKey = ref<'variant' | 'status' | 'sizeBytes'>('variant')
  const variantSortDir = ref<'asc' | 'desc'>('asc')
  /** 状态筛选（chips）。 */
  type StatusFilter = 'all' | 'action' | 'failed' | 'warn' | 'ready' | 'blocked' | 'quarantined'
  const variantStatusFilter = ref<StatusFilter>('all')
  /** 需处理置顶（默认开）。 */
  const variantPinAction = ref(
    (() => { try { return localStorage.getItem('maas.baseModel.variantPinAction') !== '0' } catch { return true } })()
  )
  function setPinAction(v: boolean): void {
    variantPinAction.value = v
    try { localStorage.setItem('maas.baseModel.variantPinAction', v ? '1' : '0') } catch { /* ignore */ }
  }
  /** 详细度：紧凑/详细（记忆偏好，默认详细）。 */
  const variantDensity = ref<'compact' | 'detailed'>(
    (() => { try { return localStorage.getItem('maas.baseModel.variantDensity') === 'compact' ? 'compact' : 'detailed' } catch { return 'detailed' } })()
  )
  function setDensity(v: 'compact' | 'detailed'): void {
    variantDensity.value = v
    try { localStorage.setItem('maas.baseModel.variantDensity', v) } catch { /* ignore */ }
  }
  const selectedVariantIds = ref<string[]>([])
  const batchBusy = ref(false)

  const needsAction = (v: ModelAssetVariant): boolean =>
    v.awaitingAck || ['failed', 'blocked', 'quarantined'].includes(v.status)
  const filteredVariants = computed<ModelAssetVariant[]>(() => {
    let list = variants.value
    const f = variantStatusFilter.value
    if (f === 'action') list = list.filter(needsAction)
    else if (f !== 'all') list = list.filter((v) => v.status === f)
    const q = variantQuery.value.trim().toLowerCase()
    if (q) list = list.filter((v) => v.variant.toLowerCase().includes(q))
    const dir = variantSortDir.value === 'asc' ? 1 : -1
    const key = variantSortKey.value
    const sorted = [...list].sort((a, b) => {
      if (key === 'sizeBytes') return ((a.sizeBytes ?? 0) - (b.sizeBytes ?? 0)) * dir
      return String(a[key] ?? '').localeCompare(String(b[key] ?? '')) * dir
    })
    // 需处理置顶（稳定分区，不改变组内排序）
    if (variantPinAction.value) {
      return [...sorted.filter(needsAction), ...sorted.filter((v) => !needsAction(v))]
    }
    return sorted
  })
  /** 各筛选桶计数。 */
  const variantCounts = computed<Record<string, number>>(() => {
    const c: Record<string, number> = { all: variants.value.length, action: 0, failed: 0, warn: 0, ready: 0, blocked: 0, quarantined: 0 }
    for (const v of variants.value) {
      if (needsAction(v)) c.action += 1
      if (c[v.status] !== undefined) c[v.status] += 1
    }
    return c
  })

  /** 可见变体（分批渲染，避免超多 DOM）。 */
  const visibleVariants = computed<ModelAssetVariant[]>(() =>
    filteredVariants.value.slice(0, variantLimit.value))
  const hasMoreVariants = computed(() => filteredVariants.value.length > variantLimit.value)
  function showMoreVariants(): void { variantLimit.value += 120 }
  /** 列头/工具排序：同键翻转方向，异键设默认方向。 */
  function setSort(key: 'variant' | 'status' | 'sizeBytes'): void {
    if (variantSortKey.value === key) variantSortDir.value = variantSortDir.value === 'asc' ? 'desc' : 'asc'
    else { variantSortKey.value = key; variantSortDir.value = 'asc' }
  }
  watch([variantQuery, variantStatusFilter, variantSortKey, variantSortDir], () => { variantLimit.value = 60 })
  /** Tab 徽标：失败数（扫描）/ 需处理数（变体，来自扫描摘要）。 */
  const scanBadgeCount = computed(() =>
    Object.values(scanSummaryMap.value).filter((s) => s.status === 'failed').length)
  const variantsBadgeCount = computed(() =>
    Object.values(scanSummaryMap.value).filter((s) =>
      s.awaitingAck || ['failed', 'blocked', 'quarantined'].includes(String(s.status))).length)

  function toggleSelect(vid: string): void {
    const set = new Set(selectedVariantIds.value)
    if (set.has(vid)) set.delete(vid)
    else set.add(vid)
    selectedVariantIds.value = [...set]
  }
  function selectAllFiltered(): void {
    selectedVariantIds.value = filteredVariants.value.map((v) => v.id)
  }
  function clearSelection(): void {
    selectedVariantIds.value = []
  }

  // ---- 加载 ----
  async function load(): Promise<void> {
    loading.value = true
    failed.value = false
    try {
      model.value = await getBaseModel(id.value)
      trackLatest()
      await loadPulls()
    } catch (e) {
      failed.value = true
      toast.error((e as Error).message)
      return
    } finally {
      loading.value = false
    }
    // 扫描摘要非阻塞加载（供 Tab 徽标计数）；变体列表按需加载
    void loadScan()
    if (tab.value === 'variants') void ensureVariants()
    pullPolling.sync()
  }

  let variantsInflight: Promise<void> | null = null
  function loadVariants(): Promise<void> {
    if (variantsInflight) return variantsInflight
    variantsInflight = (async () => {
      variantsLoading.value = true
      variantsFailed.value = false
      try {
        variants.value = await listModelVariants(id.value)
        variantsLoaded.value = true
        selectedVariantIds.value = selectedVariantIds.value.filter((sid) => variants.value.some((v) => v.id === sid))
      } catch {
        variants.value = []
        variantsFailed.value = true
      } finally {
        variantsLoading.value = false
        variantsInflight = null
      }
    })()
    return variantsInflight
  }

  let scanInflight: Promise<void> | null = null
  function loadScan(): Promise<void> {
    if (scanInflight) return scanInflight
    scanInflight = (async () => {
      scanLoading.value = true
      scanFailed.value = false
      try {
        const res = await getAssetScanSummary(id.value)
        scanTask.value = res.scanTask ?? null
        scanEvents.value = res.events ?? []
        const stagesMap: Record<string, ScanStage[]> = {}
        const summary: Record<string, ScanVariantSummary> = {}
        for (const v of res.variants) {
          stagesMap[v.variant] = v.stages || []
          summary[v.variant] = v
        }
        scanStageMap.value = stagesMap
        scanSummaryMap.value = summary
        scanLoaded.value = true
      } catch {
        scanTask.value = null
        scanStageMap.value = {}
        scanSummaryMap.value = {}
        scanFailed.value = true
      } finally {
        scanLoading.value = false
        scanInflight = null
      }
    })()
    return scanInflight
  }

  // ---- 拉取 ----
  function trackLatest(): void {
    const lp = model.value?.latestPullTask
    if (lp && (lp.status === 'running' || lp.status === 'paused')) {
      rate.track(lp.id, freshBytes(lp.downloadedBytes, lp.reusedBytes))
      latestAvgRate.value = avgRateBps(lp.downloadedBytes, lp.reusedBytes, lp.startedAt)
      latestAvgEta.value = avgEtaSeconds(lp.downloadedBytes, lp.totalBytes, lp.reusedBytes, lp.startedAt)
    } else { latestAvgRate.value = null; latestAvgEta.value = null }
  }

  async function loadPulls(): Promise<void> {
    pullsLoading.value = true
    try {
      const res = await getBaseModelPulls(id.value, { page: 1, size: 20 })
      pulls.value = res.items
      pulls.value.forEach((x) => { if (x.status === 'running' || x.status === 'paused') rate.track(x.id, freshBytes(x.downloadedBytes, x.reusedBytes)) })
    } finally {
      pullsLoading.value = false
    }
  }

  async function refreshSilently(): Promise<void> {
    try {
      const fresh = await getBaseModel(id.value)
      if (model.value) {
        const lp = model.value.latestPullTask
        Object.assign(model.value, fresh)
        if (lp && fresh.latestPullTask && String(lp.id) === String(fresh.latestPullTask.id)) {
          model.value.latestPullTask = lp
          Object.assign(lp, fresh.latestPullTask)
          if (lp.status !== 'failed' && lp.status !== 'abandoned') lp.errorMessage = undefined
        }
      } else {
        model.value = fresh
      }
      trackLatest()
      await refreshPullsSilently()
    } catch { /* 静默失败 */ } finally {
      pullPolling.sync()
    }
  }

  async function refreshPullsSilently(): Promise<void> {
    try {
      const res = await getBaseModelPulls(id.value, { page: 1, size: 20 })
      const byId = new Map(pulls.value.map((x) => [String(x.id), x]))
      pulls.value = res.items.map((item) => {
        const old = byId.get(String(item.id))
        if (old) { Object.assign(old, item); return old }
        return item
      })
      pulls.value.forEach((x) => { if (x.status === 'running' || x.status === 'paused') rate.track(x.id, freshBytes(x.downloadedBytes, x.reusedBytes)) })
    } catch { /* ignore */ }
  }

  function onPullSuccess(taskId: string): void {
    pullVisible.value = false
    toast.success(tt('baseModel.pullCreated', '拉取任务已创建'))
    void router.push({ path: '/pull-tasks', query: { focus: taskId } })
  }
  async function onCancelLatest(): Promise<void> {
    const taskId = model.value?.latestPullTask?.id
    if (!taskId) return
    try {
      await cancelPullTask(taskId)
      if (model.value?.latestPullTask) model.value.latestPullTask.status = 'cancelled'
      toast.success(tt('pullTask.cancelled', '任务已取消'))
      void refreshSilently()
    } catch (e) { toast.error((e as Error).message) }
  }
  async function onPauseLatest(): Promise<void> {
    const taskId = model.value?.latestPullTask?.id
    if (!taskId) return
    try {
      await pausePullTask(taskId)
      if (model.value?.latestPullTask) model.value.latestPullTask.status = 'paused'
      toast.success(tt('baseModel.paused', '已暂停'))
      void refreshSilently()
    } catch (e) { toast.error((e as Error).message) }
  }
  async function onResumeLatest(): Promise<void> {
    const taskId = model.value?.latestPullTask?.id
    if (!taskId) return
    try {
      await resumePullTask(taskId)
      if (model.value?.latestPullTask) model.value.latestPullTask.status = 'running'
      toast.success(tt('baseModel.resumed', '已恢复'))
      void refreshSilently()
    } catch (e) { toast.error((e as Error).message) }
  }
  async function onDelete(): Promise<void> {
    try {
      await deleteBaseModel(id.value)
      toast.success(tt('common.delete', '删除') + ' OK')
      void router.push('/base-models')
    } catch (e) {
      if (e instanceof ConflictError) toast.error(tt('errors.code40902', '存在进行中任务，请先取消'))
      else toast.error((e as Error).message)
      confirmVisible.value = false
    }
  }

  // ---- 扫描操作 ----
  async function startScan(): Promise<void> {
    try {
      await triggerAssetScan(id.value)
      toast.success(tt('scan.started', '已开始分析'))
      await loadScan()
    } catch (e) { toast.error((e as Error).message) }
  }
  function askReanalyze(): void { scanConfirmVisible.value = true }
  async function doReanalyze(): Promise<void> {
    scanConfirmVisible.value = false
    await startScan()
  }
  async function onCancelScan(): Promise<void> {
    const taskId = scanTask.value?.id
    if (!taskId) return
    scanCancelling.value = true
    try {
      await cancelAssetScan(taskId)
      toast.success(tt('pullTask.cancelled', '任务已取消'))
      await loadScan()
    } catch (e) { toast.error((e as Error).message) } finally { scanCancelling.value = false }
  }
  function onScanChanged(): void {
    if (variantsLoaded.value) void loadVariants()
    if (scanLoaded.value) void loadScan()
  }
  async function onReplayScan(): Promise<void> {
    const taskId = scanTask.value?.id
    if (!taskId) return
    scanLoading.value = true
    try {
      const res = await replayAssetScan(taskId)
      toast.success(tt('scan.replayDone', '已回填 {n} 个变体', { n: res.count }))
      if (variantsLoaded.value) await loadVariants()
      await loadScan()
    } catch (e) {
      toast.error((e as Error).message)
    } finally {
      scanLoading.value = false
    }
  }
  function openScan(v: ModelAssetVariant): void {
    scanTarget.value = v
    scanVisible.value = true
    if (route.query.variant !== v.id) {
      void router.replace({ query: { ...route.query, variant: v.id } })
    }
  }
  async function openScanByVariant(variant: string): Promise<void> {
    if (!variantsLoaded.value) await loadVariants()
    const v = variants.value.find((x) => x.variant === variant)
    if (v) openScan(v)
  }
  // 关闭扫描详情时移除深链参数
  watch(scanVisible, (open) => {
    if (!open && route.query.variant) {
      const { variant: _drop, ...rest } = route.query
      void router.replace({ query: rest })
    }
  })
  // 深链 ?variant=<id> 直达并打开扫描详情
  watch(() => route.query.variant, async (vid) => {
    if (!vid || typeof vid !== 'string') return
    if (!variantsLoaded.value) await ensureVariants()
    const v = variants.value.find((x) => x.id === vid)
    if (v && scanTarget.value?.id !== v.id) {
      scanTarget.value = v
      scanVisible.value = true
    }
  })

  function scanStageTone(s: ScanStage): Tone {
    switch (s.status) {
      case 'ok': return 'success'
      case 'failed': return 'danger'
      case 'warn': return 'warning'
      case 'skipped': return 'neutral'
      default: return 'info'
    }
  }
  function scanStageLabel(k: string): string { return tt(`scan.stage.${k}`, k) }
  function scanStatusLabel(s: string): string { return tt(`scan.status.${s}`, s) }
  function scanReason(code?: string | null): string { return code ? tt(`scan.reason.${code}`, code) : '' }
  function securityLevel(variant: string): string {
    return scanSummaryMap.value[variant]?.securityLevel ?? '-'
  }
  function normalizedId(variant: string): string {
    return scanSummaryMap.value[variant]?.normalizedId ?? ''
  }
  function fileCount(variant: string): number {
    return scanSummaryMap.value[variant]?.fileCount ?? 0
  }

  function parseJson(text?: string | null): Record<string, unknown> | null {
    if (!text) return null
    try { return JSON.parse(text) as Record<string, unknown> } catch { return null }
  }
  /** 解析缓存（按 JSON 文本去重，卡片多次引用不重复解析）。 */
  const jsonCache = new Map<string, Record<string, unknown> | null>()
  function objOf(text?: string | null): Record<string, unknown> | null {
    if (!text) return null
    const hit = jsonCache.get(text)
    if (hit !== undefined) return hit
    const parsed = parseJson(text)
    jsonCache.set(text, parsed)
    return parsed
  }
  /** 数组/标量转展示文本（空→-）。 */
  function arrText(v: unknown): string {
    if (Array.isArray(v)) return v.length ? v.join(', ') : '-'
    return v == null || v === '' ? '-' : String(v)
  }
  function archText(v: ModelAssetVariant): string {
    const a = parseJson(v.architecture)
    return a ? String(a.arch ?? '-') : '-'
  }
  function quantText(v: ModelAssetVariant): string {
    const q = parseJson(v.quantization)
    return q ? String(q.precision ?? q.algorithm ?? '-') : '-'
  }
  function licenseText(v: ModelAssetVariant): string {
    const l = parseJson(v.license)
    return l ? String(l.matchType ?? l.status ?? '-') : '-'
  }
  function provenanceText(v: ModelAssetVariant): string {
    const p = parseJson(v.provenance)
    if (!p || p.status !== 'ok') return tt('baseModel.asset.provUnavailable', '—')
    const score = typeof p.pipelineScore === 'number' ? p.pipelineScore.toFixed(2) : '-'
    return `${p.family ?? '-'} · ${p.decision ?? '-'} · ${score}`
  }

  function parseSummary(s: unknown): Record<string, number> | null {
    if (!s) return null
    if (typeof s === 'string') {
      try { return JSON.parse(s) as Record<string, number> } catch { return null }
    }
    return typeof s === 'object' ? (s as Record<string, number>) : null
  }
  const scanSummary = computed<Record<string, number> | null>(() =>
    parseSummary((scanTask.value as unknown as { summary?: unknown })?.summary))
  const scanFailedVariants = computed<Array<{ variant: string; reason: string }>>(() =>
    Object.values(scanSummaryMap.value)
      .filter((s) => s.status === 'failed')
      .map((s) => ({ variant: s.variant, reason: s.errorMessage || '' })))

  // ---- 变体操作 ----
  async function onAck(v: ModelAssetVariant): Promise<void> {
    acking.value = true
    try {
      await ackModelVariant(v.id, { approved: true, note: tt('baseModel.asset.ackNoteDefault', '管理员在详情页放行') })
      toast.success(tt('baseModel.asset.ackDone', '已放行'))
      await loadVariants()
    } catch (e) { toast.error((e as Error).message) } finally { acking.value = false }
  }
  function askReject(v: ModelAssetVariant): void { rejectTarget.value = v; rejectVisible.value = true }
  function isDisposition(v: ModelAssetVariant): boolean { return v.status === 'blocked' || v.status === 'quarantined' }
  async function onRescan(v: ModelAssetVariant): Promise<void> {
    try {
      await rescanModelVariant(v.id)
      toast.success(tt('baseModel.asset.rescanDone', '已提交重新扫描'))
      await loadVariants()
    } catch (e) { toast.error((e as Error).message) }
  }
  function askAbandon(v: ModelAssetVariant): void { abandonTarget.value = v; abandonVisible.value = true }
  async function onAbandon(): Promise<void> {
    const v = abandonTarget.value
    if (!v) return
    try {
      await abandonModelVariant(v.id)
      toast.success(tt('baseModel.asset.abandonDone', '已永久禁用'))
      abandonVisible.value = false
      await loadVariants()
    } catch (e) { toast.error((e as Error).message) }
  }
  async function onReject(): Promise<void> {
    const v = rejectTarget.value
    if (!v) return
    try {
      await ackModelVariant(v.id, { approved: false, note: tt('baseModel.asset.rejectNoteDefault', '管理员在详情页拒绝') })
      toast.success(tt('baseModel.asset.rejectDone', '已拒绝'))
      rejectVisible.value = false
      await loadVariants()
    } catch (e) { toast.error((e as Error).message) }
  }

  async function runBatch(fn: (ids: string[]) => Promise<{ ok: number; failed: string[] }>): Promise<void> {
    if (!selectedVariantIds.value.length) return
    batchBusy.value = true
    try {
      const res = await fn(selectedVariantIds.value)
      if (res.failed?.length) toast.error(tt('baseModel.asset.batchPartial', '成功 {ok}，失败 {n}', { ok: res.ok, n: res.failed.length }))
      else toast.success(tt('baseModel.asset.batchDone', '已处理 {n} 个变体', { n: res.ok }))
      clearSelection()
      await loadVariants()
    } catch (e) { toast.error((e as Error).message) } finally { batchBusy.value = false }
  }
  const batchAck = (approved: boolean): Promise<void> =>
    runBatch((ids) => batchAckModelVariants(ids, { approved }))
  const batchRescan = (): Promise<void> => runBatch((ids) => batchRescanModelVariants(ids))
  const batchAbandon = (): Promise<void> => runBatch((ids) => batchAbandonModelVariants(ids))

  // ---- 文件预览折叠 ----
  const previewExpanded = ref(readPreviewExpanded())
  function readPreviewExpanded(): boolean {
    try { return localStorage.getItem('maas.baseModel.previewExpanded') !== '0' } catch { return true }
  }
  function togglePreview(): void {
    previewExpanded.value = !previewExpanded.value
    try { localStorage.setItem('maas.baseModel.previewExpanded', previewExpanded.value ? '1' : '0') } catch { /* ignore */ }
  }

  const columns: ColumnDef<PullTaskBrief>[] = [
    { key: 'id', label: tt('pullTask.taskId', '任务ID'), width: 200 },
    { key: 'status', label: tt('common.status', '状态'), width: 120 },
    { key: 'progress', label: tt('common.progress', '进度'), width: 180 },
    { key: 'finishedAt', label: tt('pullTask.finishedAt', '结束时间'), width: 180, formatter: (v) => formatDate(v as string) }
  ]

  const statusConclusion = computed(() => {
    switch (model.value?.status) {
      case 'available': return { text: tt('baseModel.usable', '可用于训练/推理'), tone: 'success' }
      case 'offline': return { text: tt('baseModel.sourceUnreachable', '源仓库可能不可达'), tone: 'warning' }
      case 'deprecated': return { text: tt('baseModel.deprecatedAdvice', '此版本已废弃，建议升级'), tone: 'danger' }
      default: return { text: tt('baseModel.notPulled', '尚未拉取，请先拉取'), tone: 'neutral' }
    }
  })

  onMounted(async () => {
    await load()
    // 初始深链 ?variant=<id> 直达并打开扫描详情
    const vid = route.query.variant
    if (typeof vid === 'string' && vid) {
      await ensureVariants()
      const v = variants.value.find((x) => x.id === vid)
      if (v) { scanTarget.value = v; scanVisible.value = true }
    }
  })

  // ---- SSE（单流）----
  const stream = useEventStream(['pull-task', 'asset-scan'], (e) => {
    const d = e.data as Record<string, unknown>
    if (e.topic === 'asset-scan') {
      if (model.value && String(d.baseModelId) === model.value.id) {
        const prev = scanTask.value ? String(scanTask.value.status) : ''
        if (scanTask.value && String(d.id) === scanTask.value.id) {
          if (typeof d.status === 'string') scanTask.value.status = d.status
          if (typeof d.progress === 'number') scanTask.value.progress = d.progress
        }
        if (typeof d.status === 'string' && d.status !== prev) {
          announce(tt('scan.announce', '收尾扫描：{status}', { status: tt(`scan.taskStatus.${d.status}`, String(d.status)) }))
        }
        if (['succeeded', 'failed', 'cancelled'].includes(String(d.status))) {
          if (scanLoaded.value) void loadScan()
          if (variantsLoaded.value) void loadVariants()
        }
      }
      return
    }
    const matchLatest = model.value && String(d.baseModelId) === model.value.id && model.value.latestPullTask
      && String(model.value.latestPullTask.id) === String(d.id)
    if (matchLatest) {
      const lp = model.value!.latestPullTask!
      const prev = lp.status
      if (typeof d.status === 'string') lp.status = d.status as typeof lp.status
      if (typeof d.progress === 'number') lp.progress = d.progress
      if (d.downloadedBytes != null) lp.downloadedBytes = Number(d.downloadedBytes)
      if (d.totalBytes != null) lp.totalBytes = Number(d.totalBytes)
      if (d.reusedBytes != null) lp.reusedBytes = Number(d.reusedBytes)
      if (d.completedFiles != null) lp.completedFiles = Number(d.completedFiles)
      if (d.totalFiles != null) lp.totalFiles = Number(d.totalFiles)
      if (d.retryCount != null) lp.retryCount = Number(d.retryCount)
      if (typeof d.errorMessage === 'string') lp.errorMessage = d.errorMessage || undefined
      if (lp.status !== 'failed' && lp.status !== 'abandoned') lp.errorMessage = undefined
      if (lp.status === 'running' || lp.status === 'paused') {
        rate.track(lp.id, freshBytes(lp.downloadedBytes, lp.reusedBytes), d.speedBps as number | undefined)
      }
      if (prev !== lp.status) announce(tt('pullTask.announce', '拉取任务 {id}：{status}', { id: String(lp.id).slice(-6), status: pullStatusLabel(lp.status) }))
    }
    const p = pulls.value.find((x) => String(x.id) === String(d.id))
    if (p) {
      if (typeof d.status === 'string') p.status = d.status as typeof p.status
      if (typeof d.progress === 'number') p.progress = d.progress
      if (d.downloadedBytes != null) p.downloadedBytes = Number(d.downloadedBytes)
      if (d.totalBytes != null) p.totalBytes = Number(d.totalBytes)
      if (d.reusedBytes != null) p.reusedBytes = Number(d.reusedBytes)
      if (d.retryCount != null) p.retryCount = Number(d.retryCount)
    }
  })

  /** 是否存在进行中拉取（决定是否兜底轮询）。 */
  function hasActivePull(): boolean {
    const active = model.value?.latestPullTask?.status
    return active === 'running' || active === 'paused'
      || pulls.value.some((x) => x.status === 'running' || x.status === 'paused')
  }
  // 拉取兜底轮询：仅当存在进行中任务且 SSE 未连接时运行（setTimeout 链，不叠加请求）；
  // SSE 连通即停（无重叠轮询），断线恢复后由 sync() 重启。
  const pullPolling = usePolling(
    () => refreshSilently(),
    () => hasActivePull() && !stream.connected.value,
    3000
  )
  watch(() => stream.connected.value, () => pullPolling.sync())

  return reactive({
    id, tab, setTab,
    model, loading, failed, statusConclusion,
    pulls, pullsLoading, pullsExpanded, columns,
    latestAvgRate, latestAvgEta, latestStatus, rate,
    previewExpanded, togglePreview, onCancelLatest, onPauseLatest, onResumeLatest, onPullSuccess, onDelete,
    pullVisible, confirmVisible,
    variants, variantsLoading, variantView, setVariantView, variantTone,
    variantQuery, variantStatusFilter, variantCounts, variantPinAction, setPinAction, variantDensity, setDensity,
    variantSortKey, variantSortDir, filteredVariants,
    visibleVariants, hasMoreVariants, showMoreVariants, setSort, variantsFailed, variantsBadgeCount,
    selectedVariantIds, toggleSelect, selectAllFiltered, clearSelection, batchBusy, batchAck, batchRescan, batchAbandon,
    onAck, askReject, onReject, isDisposition, onRescan, askAbandon, onAbandon,
    rejectVisible, rejectTarget, abandonVisible, abandonTarget, acking,
    archText, quantText, licenseText, provenanceText,
    scanTask, scanEvents, scanStageMap, scanSummaryMap, scanLoading, scanFailed, scanConfirmVisible, scanCancelling, scanBadgeCount,
    scanSummary, scanFailedVariants, scanVisible, scanTarget,
    securityLevel, normalizedId, fileCount, scanStageTone, scanStageLabel, scanStatusLabel, scanReason,
    openScan, openScanByVariant, startScan, askReanalyze, doReanalyze, onCancelScan, onReplayScan, onScanChanged,
    load, loadVariants, loadScan, parseJson, objOf, arrText
  }) as unknown as BaseModelDetailApi
}
