<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 镜像模块：基础镜像 / 镜像规约 / 构建任务 / 镜像产物。 */
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowsClockwise, PhCube, PhDesktop, PhDotsThreeVertical, PhEye, PhFileText, PhPlay, PhPlus, PhStack, PhTerminal, PhTrash, PhX } from '@phosphor-icons/vue'
import { ConfirmDialog, CopyButton, DataTable, DropdownMenu, ErrorState, ImagePullStatus, PageHeader, PaginationBar, ProgressBar, RefreshControl, SearchInput, StatusTag } from '@/components/common'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useEventStream } from '@/composables/useEventStream'
import { announce } from '@/utils/announcer'
import { readSize, saveSize } from '@/composables/usePageSize'
import { useQueryState } from '@/composables/useQueryState'
import { useProgressRate } from '@/composables/useProgressRate'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import {
  cancelPullBaseImage, createBuild, searchBaseImagesByFeature, deleteBaseImage, deleteImageArtifact, deleteImageSpec, listBaseImagePage,
  cancelBuild, cancelBuildsBatch, retryBuild, contentScanArtifactsBatch, deleteArtifactsBatch, listBuilds, listBuildStatusCounts, listImageArtifacts, listImageSpecs, getImageSpec, listSpecStats, pullBaseImage, pullBaseImagesBatch, pauseBaseImagesBatch, scanBaseImage,
  exportImageSpecs, importImageSpecs, migrateImageSpecs, pullPreviewBaseImage, pausePullBaseImage,
  type BaseImageRecord, type BuildTaskItem, type ImageArtifactItem, type ImageSpecItem, type ImageSpecDetail, type SpecStatsItem,
  listImageIndex,
  type ImageIndexItem} from '@/api/images'
import { tt } from '@/utils/i18nText'
import { inferBaseImageOrigin } from '@/utils/imageOrigin'
import { listComponents } from '@/api/components'
import { useListCache } from '@/composables/useListCache'
import { probeImageArtifacts } from '@/api/imageProbe'
import { usePullQueueStore } from '@/stores/pullQueue'
import type { ColumnDef } from '@/types/ui'
import SpecEditorDialog from './SpecEditorDialog.vue'
import BuildDetailDialog from './BuildDetailDialog.vue'
import ArtifactDetailDialog from './ArtifactDetailDialog.vue'
import RegisterBaseImageDialog from './RegisterBaseImageDialog.vue'
import BuildersDialog from './BuildersDialog.vue'

const router = useRouter()
const route = useRoute()
const pullQueue = usePullQueueStore()
const toast = useToast()
const { formatBytes, formatDate, formatRate, formatDuration } = useLocale()
const progressRate = useProgressRate()

type Tab = 'baseImages' | 'specs' | 'builds' | 'artifacts' | 'index'
const tab = ref<Tab>((['baseImages', 'specs', 'builds', 'artifacts', 'index'] as Tab[]).includes(route.query.tab as Tab) ? (route.query.tab as Tab) : 'baseImages')
const loading = ref(false)
const failed = ref(false)

const baseImages = ref<BaseImageRecord[]>([])
const specs = ref<ImageSpecItem[]>([])
const builds = ref<BuildTaskItem[]>([])

// SSE：镜像构建任务局部更新（SSE 主，轮询兜底）
const stream = useEventStream(['image-build'], (e) => {
  const d = e.data as Record<string, unknown>
  const row = builds.value.find((b) => String(b.id) === String(d.id))
  if (!row) return
  const prev = row.status
  if (typeof d.status === 'string') (row as unknown as Record<string, unknown>).status = d.status
  if (typeof d.progress === 'number') (row as unknown as Record<string, unknown>).progress = d.progress
  if (typeof d.phase === 'string') (row as unknown as Record<string, unknown>).phase = d.phase
  if (typeof d.errorMessage === 'string') (row as unknown as Record<string, unknown>).errorMessage = d.errorMessage || undefined
  if (d.status !== 'failed' && d.status !== 'cancelled') (row as unknown as Record<string, unknown>).errorMessage = undefined
  if (prev !== d.status) announce(String(d.status))
})
const artifacts = ref<ImageArtifactItem[]>([])
const buildsCommonPrefix = computed(() => {
  const paths = builds.value.map((b) => stripRegistryHost(splitRepoTag(b.imageRepository || '').repo)).filter(Boolean)
  if (paths.length < 2) return ''
  let prefix = paths[0]
  for (const p of paths.slice(1)) {
    let i = 0
    while (i < prefix.length && i < p.length && prefix[i] === p[i]) i++
    prefix = prefix.slice(0, i)
  }
  const cut = prefix.lastIndexOf('/')
  return cut >= 0 ? prefix.slice(0, cut + 1) : ''
})
function splitRepoTag(ref: string): { repo: string; tag: string } {
  const c = ref.lastIndexOf(':'); const s2 = ref.lastIndexOf('/')
  return c > s2 ? { repo: ref.slice(0, c), tag: ref.slice(c + 1) } : { repo: ref, tag: '' }
}
function displayBuildImage(row: BuildTaskItem): string {
  const ref = row.imageRepository || ''
  if (!ref) return '—'
  const { repo, tag } = splitRepoTag(ref)
  const path = stripRegistryHost(repo)
  const common = buildsCommonPrefix.value
  const shown = common && path.startsWith(common) ? path.slice(common.length) : path
  return shown + (tag ? ':' + tag : '')
}
const artifactsCommonPrefix = computed(() => {
  const paths = artifacts.value.map((a) => stripRegistryHost(a.repository))
  if (paths.length < 2) return ''
  let prefix = paths[0]
  for (const p of paths.slice(1)) {
    let i = 0
    while (i < prefix.length && i < p.length && prefix[i] === p[i]) i++
    prefix = prefix.slice(0, i)
  }
  const cut = prefix.lastIndexOf('/')
  return cut >= 0 ? prefix.slice(0, cut + 1) : ''
})
const indexItems = ref<ImageIndexItem[]>([])
const keyword = ref(String(route.query.lk ?? route.query.keyword ?? ''))
const page = ref(1)
const size = ref(readSize('images.base', 10))
const total = ref(0)
const selectedBase = ref<Array<string | number>>([])
const selectedBuilds = ref<Array<string | number>>([])
const selectedArtifacts = ref<Array<string | number>>([])
const specStats = ref<Record<string, SpecStatsItem>>({})
const artifactSort = ref('builtAt')
const specSort = ref('created')
const buildStatusFilter = ref('')
const buildTimeRange = ref('')
const buildSort = ref('created')
const buildCounts = ref<Record<string, number>>({})
const batchCancelVisible = ref(false)
const batchDeleteArtifactsVisible = ref(false)
async function onBatchScanArtifacts(): Promise<void> {
  try { const n = await contentScanArtifactsBatch(selectedArtifacts.value); toast.success(tt('images.scanSubmittedN', '已提交 {n} 个扫描', { n })); selectedArtifacts.value = []; refresh(true) } catch (e) { toast.error((e as Error).message) }
}
async function doBatchDeleteArtifacts(): Promise<void> {
  batchDeleteArtifactsVisible.value = false
  try { const n = await deleteArtifactsBatch(selectedArtifacts.value); toast.success(tt('images.deletedN', '已删除 {n} 个', { n })); selectedArtifacts.value = []; refresh(true) } catch (e) { toast.error((e as Error).message) }
}
const forcePending = ref<{ id: string; name: string; upstream?: string; current?: string; force: boolean } | null>(null)
const forceVisible = computed({ get: () => !!forcePending.value, set: (v: boolean) => { if (!v) forcePending.value = null } })
const categoryFilter = ref('')
const featureFilter = ref('')

/** 列表状态 ↔ URL query 同步（刷新/返回保持子列表与筛选）。 */
const { sync: syncListQuery } = useQueryState(
  { tab, page, size, categoryFilter, featureFilter, artifactSort, buildStatusFilter, specSort },
  { tab: 'baseImages', page: 1, size: 10, categoryFilter: '', featureFilter: '', artifactSort: 'builtAt', buildStatusFilter: '', specSort: 'created' }
)
const pulling = computed(() => baseImages.value.some((b) => b.pullStatus === 'pulling' || b.pullStatus === 'queued'))

const editorVisible = ref(false)
const editTarget = ref<ImageSpecDetail | null>(null)
const registerVisible = ref(false)
const buildersVisible = ref(false)
const buildVisible = ref(false)
const buildTarget = ref<string | null>(null)
const cancelBuildTarget = ref<BuildTaskItem | null>(null)
const cancelBuildVisible = ref(false)
/** 组件名 → componentId（构建器运行时热点跳转用，best-effort 缓存）。 */
const componentByName = ref<Record<string, string>>({})
const artifactVisible = ref(false)
const artifactTarget = ref<string | null>(null)
const confirm = ref<{ visible: boolean; kind: 'spec' | 'artifact' | 'baseImage'; id: string; name: string }>({ visible: false, kind: 'spec', id: '', name: '' })
const importInput = ref<HTMLInputElement | null>(null)

async function onExportSpecs(): Promise<void> {
  try {
    const text = await exportImageSpecs('yaml')
    const blob = new Blob([text], { type: 'text/yaml' })
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob); a.download = 'image-specs.yaml'; a.click(); URL.revokeObjectURL(a.href)
  } catch (e) { toast.error((e as Error).message) }
}
async function onImportSpecs(e: Event): Promise<void> {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  try {
    const text = await file.text()
    const r = await importImageSpecs(text, false)
    const created = r.items.filter((i) => i.status === 'created').length
    const invalid = r.items.filter((i) => i.status === 'invalid').length
    const skipped = r.items.filter((i) => i.status === 'skipped').length
    if (invalid) toast.error(tt('images.importDoneFail', '导入完成：成功 {created}，跳过 {skipped}，失败 {invalid}', { created, skipped, invalid }))
    else toast.success(tt('images.importDone', '导入完成：成功 {created}，跳过 {skipped}', { created, skipped }))
    await refresh(true)
  } catch (err) { toast.error((err as Error).message) }
}
async function onMigrateSpecs(): Promise<void> {
  if (!window.confirm(tt('images.migrateConfirm', '将规范化全部规约并校验，确认执行？'))) return
  try {
    const r = await migrateImageSpecs(false)
    toast.success(tt('images.migrateDone', '迁移完成：共 {total}，迁移 {migrated}，失败 {invalid}', { total: r.total, migrated: r.migrated, invalid: r.invalid }))
    await refresh(true)
  } catch (e) { toast.error((e as Error).message) }
}

/** 内容扫描状态文案。 */
function scanStatusText(status?: string): string {
  const map: Record<string, [string, string]> = {
    none: ['scanStatusNone', '未扫描'], pending: ['scanStatusPending', '待执行'],
    running: ['scanStatusRunning', '扫描中'], succeeded: ['scanStatusSucceeded', '已完成'],
    failed: ['scanStatusFailed', '失败']
  }
  const [k, d] = map[status || 'none'] || map.none
  return tt(`images.${k}`, d)
}

const baseColumns: ColumnDef<BaseImageRecord>[] = [
  { key: 'name', label: tt('images.name', '名称'), width: 240 },
  { key: 'pullStatus', label: tt('images.pullStatus', '拉取'), width: 120, align: 'center' },
  { key: 'category', label: tt('images.category', '分类'), width: 100, align: 'center', formatter: (v) => (v ? String(v) : '—') },
  { key: 'security', label: tt('images.security', '安全'), width: 150, align: 'center' },
  { key: 'sizeBytes', label: tt('images.size', '大小'), width: 100, align: 'right', formatter: (v) => (v ? formatBytes(Number(v)) : '—') },
  { key: 'progress', label: tt('common.progress', '进度'), width: 160, align: 'center' },
  { key: 'updatedAt', label: tt('images.updatedAt', '更新时间'), width: 140, align: 'center', formatter: (v) => (v ? formatDate(String(v)) : '—') },
  { key: 'actions', label: tt('common.actions', '操作'), width: 220, fixed: 'right', align: 'right' }
]
const specColumns: ColumnDef<ImageSpecItem>[] = [
  { key: 'name', label: tt('images.name', '名称'), width: 220 },
  { key: 'baseImage', label: tt('images.baseImage', '基础镜像'), width: 220 },
  { key: 'createdAt', label: tt('common.createdAt', '创建时间'), width: 140, align: 'center', formatter: (v) => (v ? formatDate(String(v)) : '—') },
  { key: 'latestBuild', label: tt('images.latestBuild', '最近构建'), width: 150, align: 'center' },
  { key: 'historyCount', label: tt('images.specVersions', '版本数'), width: 90, align: 'center' },
  { key: 'buildCount', label: tt('images.specBuilds', '构建数'), width: 90, align: 'center' },
  { key: 'updatedAt', label: tt('images.updatedAt', '更新时间'), width: 140, align: 'center', formatter: (v) => (v ? formatDate(String(v)) : '—') },
  { key: 'actions', label: tt('common.actions', '操作'), width: 180, fixed: 'right', align: 'right' }
]
const buildColumns: ColumnDef<BuildTaskItem>[] = [
  { key: 'specId', label: tt('images.spec', '镜像规约'), minWidth: 240 },
  { key: 'targetImage', label: tt('images.targetImage', '目标镜像'), minWidth: 220, hideBelow: 1024 },
  { key: 'baseImage', label: tt('images.baseImage', '基础镜像'), minWidth: 220, hideBelow: 1024 },
  { key: 'builderName', label: tt('images.builder', '构建器'), width: 240, hideBelow: 1180 },
  { key: 'status', label: tt('common.status', '状态'), width: 110, align: 'center' },
  { key: 'progress', label: tt('common.progress', '进度'), width: 160, align: 'center' },
  { key: 'submittedAt', label: tt('images.submittedAt', '提交时间'), width: 140, align: 'center', hideBelow: 900, formatter: (v) => (v ? formatDate(String(v)) : '—') },
  { key: 'actions', label: tt('common.actions', '操作'), width: 190, fixed: 'right', align: 'right' }
]
/** 产物仓库精简显示：去主机前缀与共同前缀，尾部带 tag（复制仍用全路径）。 */
function stripRegistryHost(repo: string): string {
  const parts = repo.split('/')
  if (parts.length > 1 && (parts[0].includes('.') || parts[0].includes(':'))) return parts.slice(1).join('/')
  return repo
}
function displayArtifactRepo(row: ImageArtifactItem): string {
  const path = stripRegistryHost(row.repository)
  const common = artifactsCommonPrefix.value
  const shown = common && path.startsWith(common) ? path.slice(common.length) : path
  return shown + (row.tag ? ':' + row.tag : '')
}
const artifactColumns: ColumnDef<ImageArtifactItem>[] = [
  { key: 'repository', label: tt('images.repository', '仓库'), width: 260 },
  { key: 'digest', label: tt('images.digest', '摘要'), width: 170, formatter: (v) => (v ? String(v).slice(0, 19) : '—') },
  { key: 'sizeBytes', label: tt('images.size', '大小'), width: 100, align: 'right', formatter: (v) => (v ? formatBytes(Number(v)) : '—') },
  { key: 'builtAt', label: tt('images.builtAt', '构建时间'), width: 140, align: 'center', formatter: (v) => (v ? formatDate(String(v)) : '—') },
  { key: 'localAvailable', label: tt('images.localAvailable', '本地可用'), width: 110, align: 'center' },
  { key: 'security', label: tt('images.security', '安全'), width: 190, align: 'center' },
  { key: 'actions', label: tt('common.actions', '操作'), width: 200, fixed: 'right', align: 'right' }
]

/** ISO 时间 → `YYYY-MM-DD HH:MM:SS`（去毫秒与时区）。 */
function shortDateTime(iso?: string): string {
  if (!iso) return '—'
  const d = new Date(iso)
  const p = (n: number): string => String(n).padStart(2, '0')
  if (Number.isNaN(d.getTime())) return String(iso).replace('T', ' ').slice(0, 19)
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}
function resetFilter(): void { keyword.value = ''; page.value = 1; refresh(true) }

const indexColumns: ColumnDef<ImageIndexItem>[] = [
  { key: 'role', label: tt('images.index.role', '角色'), width: 90 },
  { key: 'tag', label: tt('images.tag', '标签'), width: 160 },
  { key: 'repository', label: tt('images.repository', '仓库') },
  { key: 'digest', label: tt('images.digest', '摘要'), width: 200 },
  { key: 'disposition', label: tt('images.disposition', '处置策略'), width: 110 },
  { key: 'builtAt', label: tt('images.builtAt', '构建时间'), width: 170 }
]
const TAB_ORDER: Tab[] = ['baseImages', 'specs', 'builds', 'artifacts', 'index']

/** 当前 Tab 是否已有数据（决定是否显示骨架屏）。 */
function hasRows(): boolean {
  if (tab.value === 'baseImages') return baseImages.value.length > 0
  if (tab.value === 'specs') return specs.value.length > 0
  if (tab.value === 'builds') return builds.value.length > 0
  return artifacts.value.length > 0
}

/** 列表缓存（SWR）：先渲染缓存，再后台静默刷新。 */
const listCache = useListCache('images:v2')
let reqSeq = 0
let inflight = 0

/** 当前页签的缓存键（页签+分页+筛选）。 */
function cacheKey(): string {
  return [tab.value, page.value, size.value, keyword.value, categoryFilter.value, featureFilter.value,
    specSort.value, buildSort.value, artifactSort.value, buildStatusFilter.value, timeFrom.value].join('|')
}

/** 应用行数据到当前页签（缓存与网络共用）。 */
function applyRows(items: unknown[], totalCount: number): void {
  if (tab.value === 'baseImages') {
    baseImages.value = items as typeof baseImages.value
    total.value = totalCount
    for (const b of baseImages.value) {
      const bid = String(b.id)
      if (b.pullStatus === 'pulling') progressRate.track(bid, Number(b.progressDoneBytes || 0))
      else progressRate.reset(bid)
    }
  } else if (tab.value === 'specs') {
    specs.value = items as typeof specs.value
    total.value = totalCount
  } else if (tab.value === 'builds') {
    builds.value = items as typeof builds.value
    total.value = totalCount
  } else if (tab.value === 'artifacts') {
    artifacts.value = items as typeof artifacts.value
    total.value = totalCount
  } else {
    indexItems.value = items as typeof indexItems.value
    total.value = totalCount
  }
}

/** 产物可用性：后台批量探测（不阻塞首屏），结果回填行并写缓存。 */
async function probeArtifactsBackground(items: typeof artifacts.value): Promise<void> {
  const ids = items.filter((a) => a.localAvailable == null).map((a) => String(a.id)).slice(0, 100)
  if (!ids.length) return
  try {
    const map = await probeImageArtifacts(ids)
    for (const a of artifacts.value) {
      const key = String(a.id)
      if (key in map) a.localAvailable = map[key]
    }
    listCache.write(cacheKey(), artifacts.value, total.value)
  } catch {
    /* 探测失败忽略 */
  }
}

/** 拉取数据（stale-while-revalidate）：有缓存先渲染，再静默刷新；无缓存才骨架屏。 */
async function refresh(silent = false, manual = false): Promise<void> {
  const key = cacheKey()
  if (!silent) {
    const cached = listCache.read<unknown>(key)
    if (cached) {
      applyRows(cached.items, cached.total)
      if (manual) {                      // 手动刷新：即使命中缓存也显示加载反馈
        loading.value = true
        inflight += 1
      } else {
        loading.value = false
      }
      silent = true                      // 有缓存 → 拉取阶段静默更新
    } else if (!hasRows() || manual) {
      loading.value = true
      inflight += 1
    }
  }
  failed.value = false
  const seq = ++reqSeq
  try {
    if (tab.value === 'baseImages') {
      if (featureFilter.value) {
        const [k, v] = featureFilter.value.split(':')
        const items = await searchBaseImagesByFeature(k, v)
        if (seq !== reqSeq) return
        applyRows(items, items.length)
      } else {
        const res = await listBaseImagePage({ page: page.value, size: size.value, keyword: keyword.value || undefined, category: categoryFilter.value || undefined })
        if (seq !== reqSeq) return
        applyRows(res.items, res.total)
      }
      listCache.write(key, baseImages.value, total.value)
    } else if (tab.value === 'specs') {
      const res = await listImageSpecs({ page: page.value, size: size.value, keyword: keyword.value || undefined, sort: specSort.value })
      if (seq !== reqSeq) return
      applyRows(res.items, res.total)
      listCache.write(key, specs.value, total.value)
      void loadSpecStats(res.items)
    } else if (tab.value === 'builds') {
      const res = await listBuilds({
        page: page.value, size: size.value, keyword: keyword.value || undefined, sort: buildSort.value,
        from: timeFrom.value,
        status: buildStatusFilter.value && buildStatusFilter.value !== 'active' ? buildStatusFilter.value : undefined,
        group: buildStatusFilter.value === 'active' ? 'active' : undefined
      })
      if (seq !== reqSeq) return
      applyRows(res.items, res.total)
      listCache.write(key, builds.value, total.value)
      listBuildStatusCounts().then((c) => { buildCounts.value = c }).catch(() => { /* ignore */ })
      if (Object.keys(componentByName.value).length === 0) {
        listComponents().then((list) => {
          const m: Record<string, string> = {}
          for (const c of list) if (c.name) m[c.name] = String(c.componentId)
          componentByName.value = m
        }).catch(() => { /* ignore */ })
      }
    } else if (tab.value === 'artifacts') {
      // 首屏不探测（probe=false）；渲染后后台批量探测可用性
      const res = await listImageArtifacts({ page: page.value, size: size.value, keyword: keyword.value || undefined, sort: artifactSort.value, probe: false })
      if (seq !== reqSeq) return
      applyRows(res.items, res.total)
      listCache.write(key, artifacts.value, total.value)
      void probeArtifactsBackground(artifacts.value)
    } else {
      const res = await listImageIndex({ page: page.value, size: size.value, keyword: keyword.value || undefined })
      if (seq !== reqSeq) return
      applyRows(res.items, res.total)
      listCache.write(key, indexItems.value, total.value)
    }
  } catch (e) {
    if (seq === reqSeq) {
      failed.value = true
      toast.error((e as Error).message)
    }
  } finally {
    inflight = Math.max(0, inflight - 1)
    if (inflight === 0) loading.value = false
  }
}

function switchTab(t: Tab): void {
  tab.value = t
  page.value = 1
  size.value = readSize(`images.${t}`, 10)
  keyword.value = ''
  categoryFilter.value = ''
  featureFilter.value = ''
  selectedBase.value = []
  selectedBuilds.value = []
  selectedArtifacts.value = []
  buildStatusFilter.value = ''
  syncListQuery()
}

/** 打开详情页，并携带当前列表过滤/分页上下文以支持上下翻页。 */
function openDetail(path: string): void {
  if (path.includes('/base-images/')) pullQueue.minimize()
  const q: Record<string, string> = { lp: String(page.value), ls: String(size.value) }
  if (tab.value !== 'baseImages') q.tab = tab.value
  if (path.includes('/base-images/')) {
    if (keyword.value) q.lk = keyword.value
    if (categoryFilter.value) q.lc = categoryFilter.value
    if (featureFilter.value) q.lf = featureFilter.value
  } else if (path.includes('/specs/')) {
    if (keyword.value) q.lk = keyword.value
  } else if (path.includes('/artifacts/')) {
    if (keyword.value) q.lk = keyword.value
    q.lsort = artifactSort.value
  }
  router.push({ path, query: q })
}
async function openEdit(spec: ImageSpecItem): Promise<void> {
  try { editTarget.value = await getImageSpec(spec.id); editorVisible.value = true } catch (e) { toast.error((e as Error).message) }
}
async function submitBuild(spec: ImageSpecItem): Promise<void> {
  try {
    await createBuild({ specId: spec.id })
    toast.success(tt('images.buildSubmitted', '已提交构建'))
    switchTab('builds')
  } catch (e) { toast.error((e as Error).message) }
}
async function onPull(row: BaseImageRecord): Promise<void> {
  const id = String(row.id)
  try {
    const pv = await pullPreviewBaseImage(id)
    // 始终确认防误点；已本地化则强制重拉（修复失效/命名/摘要不一致）
    const force = !pv.resumable && (!!pv.localAvailable || row.pullStatus === 'mirrored')
    forcePending.value = { id, name: row.name, upstream: pv.upstreamDigest, current: pv.currentDigest, force }
  } catch (e) { toast.error((e as Error).message) }
}
/** 进度速率/剩余时间文案（无速率返回空）。 */
function progressMeta(row: BaseImageRecord): string {
  const rid = String(row.id)
  const rate = progressRate.rateOf(rid)
  if (!rate) return ''
  const eta = progressRate.etaOf(rid, Number(row.progressTotalBytes || 0))
  const parts = [formatRate(rate)]
  if (eta != null) parts.push(`${tt('images.eta', '剩余')} ${formatDuration(eta)}`)
  return parts.join(' · ')
}
async function onForcePull(id: string, name: string): Promise<void> {
  try {
    const pv = await pullPreviewBaseImage(id)
    forcePending.value = { id, name, upstream: pv.upstreamDigest, current: pv.currentDigest, force: true }
  } catch (e) { toast.error((e as Error).message) }
}
async function onForceConfirm(): Promise<void> {
  const p = forcePending.value
  forcePending.value = null
  if (!p) return
  try { await pullBaseImage(p.id, p.force); toast.success(tt('images.pullQueued', '已加入拉取队列')); refresh(true) } catch (e) { toast.error((e as Error).message) }
}
async function onPausePull(id: string): Promise<void> {
  try { await pausePullBaseImage(id); toast.success(tt('images.pullPaused', '已暂停（可继续）')); refresh(true) } catch (e) { toast.error((e as Error).message) }
}
async function onCancelPull(id: string): Promise<void> {
  try { await cancelPullBaseImage(id); toast.success(tt('images.pullCancelled', '已取消')); refresh(true) } catch (e) { toast.error((e as Error).message) }
}
async function onBatchRepull(): Promise<void> {
  if (!selectedBase.value.length) return
  try { await pullBaseImagesBatch(selectedBase.value.map(String), true); toast.success(tt('images.batchQueued', '已加入批次拉取')); refresh(true) } catch (e) { toast.error((e as Error).message) }
}
async function onBatchPause(): Promise<void> {
  if (!selectedBase.value.length) return
  try { const n = await pauseBaseImagesBatch(selectedBase.value.map(String)); toast.success(tt('images.pullPaused', '已暂停（可继续）') + ' × ' + n); refresh(true) } catch (e) { toast.error((e as Error).message) }
}
async function onBatchPull(): Promise<void> {
  if (!selectedBase.value.length) return
  try {
    await pullBaseImagesBatch(selectedBase.value.map(String))
    toast.success(tt('images.batchQueued', '已加入批次拉取'))
    selectedBase.value = []
    refresh(true)
  } catch (e) { toast.error((e as Error).message) }
}
async function onScan(id: string): Promise<void> {
  try { await scanBaseImage(id); toast.success(tt('images.scanned', '已更新结构')); refresh(true) } catch (e) { toast.error((e as Error).message) }
}
function askDelete(kind: 'spec' | 'artifact' | 'baseImage', id: string, name: string): void {
  confirm.value = { visible: true, kind, id, name }
}
async function doDelete(): Promise<void> {
  try {
    if (confirm.value.kind === 'spec') await deleteImageSpec(confirm.value.id)
    else if (confirm.value.kind === 'baseImage') await deleteBaseImage(confirm.value.id)
    else await deleteImageArtifact(confirm.value.id)
    toast.success(tt('images.deleted', '已删除'))
    await refresh(true)
  } catch (e) { toast.error((e as Error).message) } finally { confirm.value.visible = false }
}
function openBuild(id: string): void { buildTarget.value = id; buildVisible.value = true }
function openArtifact(id: string): void { artifactTarget.value = id; artifactVisible.value = true }

function onPage(p: number): void {
  page.value = p
  syncListQuery()
}
function onSize(s: number): void {
  size.value = s
  saveSize(`images.${tab.value}`, s)
  page.value = 1
  syncListQuery()
}
/** 筛选变更：重置到第一页并写回 URL。 */
function onFilterChange(): void {
  page.value = 1
  syncListQuery()
}

/** 异步加载规约关联统计并合并到列表（不阻塞列表渲染）。 */
async function loadSpecStats(items: ImageSpecItem[]): Promise<void> {
  const ids = items.map((s) => s.id)
  if (!ids.length) { specStats.value = {}; return }
  try {
    const stats = await listSpecStats(ids)
    const map: Record<string, SpecStatsItem> = {}
    stats.forEach((s) => { map[s.id] = s })
    specStats.value = map
  } catch { /* 统计失败不影响列表 */ }
}

/** 自动刷新：默认 10s 静默；拉取中自适应 2s。 */
const timeFrom = computed(() => {
  const now = Date.now()
  if (buildTimeRange.value === '1h') return now - 3600_000
  if (buildTimeRange.value === 'today') { const d = new Date(); d.setHours(0, 0, 0, 0); return d.getTime() }
  if (buildTimeRange.value === '7d') return now - 7 * 86400_000
  return undefined
})
const buildActiveCount = computed(() => ['pending', 'queued', 'running', 'cancelling']
  .reduce((s, k) => s + (buildCounts.value[k] || 0), 0))
function onBatchCancel(): void { if (selectedBuilds.value.length) batchCancelVisible.value = true }
async function doBatchCancel(): Promise<void> {
  const ids = [...selectedBuilds.value]
  batchCancelVisible.value = false
  try {
    const res = await cancelBuildsBatch(ids)
    const ok = res.filter((r) => r.result === 'cancelled').length
    toast.success(tt('images.batchCancelDone', '已取消 {n} 个任务', { n: ok }))
    selectedBuilds.value = []
    refresh(true)
  } catch (e) { toast.error((e as Error).message) }
}

/** 构建：进行中状态。 */
const BUILD_ACTIVE = ['pending', 'queued', 'running', 'cancelling']
function isBuildActive(row: BuildTaskItem): boolean { return BUILD_ACTIVE.includes(String(row.status)) }
/** 仓库引用省略显示。 */
function shortRepo(repo?: string): string { return !repo ? '' : (repo.length > 34 ? repo.slice(0, 31) + '…' : repo) }
/** 构建器运行时对应的组件详情 ID（best-effort）。 */
function builderComponentId(row: BuildTaskItem): string | undefined {
  return row.builderName ? componentByName.value[row.builderName] : undefined
}
/** 行内主操作：取消（进行中）。 */
function askCancelBuild(row: BuildTaskItem): void { cancelBuildTarget.value = row; cancelBuildVisible.value = true }
async function doCancelBuild(): Promise<void> {
  const row = cancelBuildTarget.value
  cancelBuildVisible.value = false
  if (!row) return
  try { await cancelBuild(row.id); toast.success(tt('images.buildCancelSent', '已下发取消')); refresh(true) } catch (e) { toast.error((e as Error).message) }
}
/** 行内主操作：重试（失败）。 */
async function doRetryBuild(row: BuildTaskItem): Promise<void> {
  try { await retryBuild(row.id); toast.success(tt('images.buildRetrySent', '已下发重试')); refresh(true) } catch (e) { toast.error((e as Error).message) }
}
/** 行内次要操作（⋯ 下拉）。 */
function buildMenuItems(row: BuildTaskItem): Array<{ key: string; label: string; danger?: boolean }> {
  const items = [{ key: 'copyId', label: tt('images.copyBuildId', '复制构建 ID') }]
  if (row.imageRepository) items.push({ key: 'copyImage', label: tt('images.copyImageRef', '复制输出镜像') })
  return items
}
function onBuildMenu(row: BuildTaskItem, key: string): void {
  if (key === 'copyId') void copyText(String(row.id))
  else if (key === 'copyImage') void copyText(String(row.imageRepository))
}
/** 复制文本（含降级）。 */
async function copyText(text: string): Promise<void> {
  if (!text) return
  try {
    if (navigator.clipboard?.writeText) await navigator.clipboard.writeText(text)
    else {
      const ta = document.createElement('textarea'); ta.value = text; ta.style.position = 'fixed'; ta.style.opacity = '0'
      document.body.appendChild(ta); ta.select(); document.execCommand('copy'); document.body.removeChild(ta)
    }
    toast.success(tt('common.copied', '已复制'))
  } catch { toast.error(tt('images.copyFailed', '复制失败')) }
}

const auto = useAutoRefresh({
  key: 'images',
  fetch: (silent) => refresh(silent),
  defaultInterval: 10,
  fastWhen: () => !stream.connected.value && ((tab.value === 'baseImages' && pulling.value) || (tab.value === 'builds' && builds.value.some((b) => ['pending','queued','running'].includes(String(b.status))))),
  fastInterval: 2
})
</script>

<template>
  <div>
    <PageHeader :title="tt('images.title', '容器镜像')" :subtitle="tt('images.subtitle', '基础镜像 / 镜像规约 / 构建任务 / 镜像产物')">
      <template #actions>
        <button v-if="tab === 'baseImages'" class="btn btn--primary" type="button" @click="registerVisible = true">
          <PhPlus :size="16" weight="bold" />{{ tt('images.register', '注册基础镜像') }}
        </button>
        <button v-if="tab === 'specs'" class="btn btn--primary" type="button" @click="editTarget = null; editorVisible = true">
          <PhPlus :size="16" weight="bold" />{{ tt('images.createSpec', '创建规约') }}
        </button>
        <template v-if="tab === 'specs'">
          <button class="btn" type="button" @click="onExportSpecs">{{ tt('images.export', '导出') }}</button>
          <button class="btn" type="button" @click="importInput?.click()">{{ tt('images.import', '导入') }}</button>
          <button class="btn" type="button" @click="onMigrateSpecs">{{ tt('images.migrate', '迁移') }}</button>
          <input ref="importInput" type="file" accept=".yaml,.yml,.json" style="display:none" @change="onImportSpecs" />
        </template>
        <RefreshControl :enabled="auto.enabled.value" :interval="auto.interval.value" :last-at="auto.lastAt.value"
          :loading="loading" @update:enabled="(v) => (auto.enabled.value = v)"
          @update:interval="(v) => (auto.interval.value = v)" @refresh="auto.refreshNow" />
      </template>
    </PageHeader>

    <div class="tabs" role="tablist">
      <button v-for="t in TAB_ORDER" :key="t" class="tabs__item" :class="{ 'is-active': tab === t }" type="button" role="tab" :aria-selected="tab === t" @click="switchTab(t)">
        {{ t === 'index' ? '索引' : tt(`images.tab.${t}`, t) }}
      </button>
    </div>

    <div v-if="tab === 'baseImages'" class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('images.searchBase', '搜索基础镜像')" @update:model-value="() => { page = 1; refresh(true) }" />
      <select v-model="featureFilter" class="select" @change="onFilterChange">
        <option value="">{{ tt('images.allFeatures', '全部特征') }}</option>
        <option value="role:training">role=training</option>
        <option value="role:inference">role=inference</option>
        <option value="role:quantization">role=quantization</option>
        <option value="pytorch:">pytorch</option>
        <option value="vllm:">vllm</option>
        <option value="cuda:">cuda</option>
        <option value="rocm:">rocm</option>
      </select>
      <select v-model="categoryFilter" class="select" @change="onFilterChange">
        <option value="">{{ tt('images.allCategories', '全部分类') }}</option>
        <option value="os">os</option>
        <option value="runtime">runtime</option>
        <option value="training">training</option>
        <option value="inference">inference</option>
        <option value="quant">quant</option>
        <option value="tool">tool</option>
      </select>
      <button class="btn btn--primary" type="button" :disabled="!selectedBase.length" @click="onBatchPull">
        {{ tt('images.batchPull', '批量拉取') }} ({{ selectedBase.length }})
      </button>
      <button class="btn" type="button" :disabled="!selectedBase.length" @click="onBatchRepull">{{ tt('images.repull', '重拉') }}</button>
      <button class="btn" type="button" :disabled="!selectedBase.length" @click="onBatchPause">{{ tt('images.pausePull', '暂停') }}</button>
      <button class="btn" type="button" @click="pullQueue.open()">{{ tt('images.pullQueue', '拉取队列') }}</button>
      <span class="toolbar-sep" aria-hidden="true"></span>
      <button class="btn" type="button" @click="resetFilter"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
    </div>
    <div v-if="tab === 'builds'" class="toolbar">
      <select v-model="buildTimeRange" class="select" @change="() => { page = 1; refresh(true) }">
        <option value="">{{ tt('images.timeAll', '全部时间') }}</option>
        <option value="1h">{{ tt('images.time1h', '最近1小时') }}</option>
        <option value="today">{{ tt('images.timeToday', '今天') }}</option>
        <option value="7d">{{ tt('images.time7d', '最近7天') }}</option>
      </select>
      <select v-model="buildSort" class="select" @change="() => { page = 1; refresh(true) }">
        <option value="created">{{ tt('images.sortCreated', '创建时间') }}</option>
        <option value="updated">{{ tt('images.sortUpdated', '更新时间') }}</option>
      </select>
      <select v-model="buildStatusFilter" class="select" @change="onFilterChange">
        <option value="">{{ tt('images.buildAll', '全部状态') }}</option>
        <option value="active">{{ tt('images.buildFilterActive', '进行中') }}</option>
        <option value="succeeded">{{ tt('images.buildCountSucceeded', '成功') }}</option>
        <option value="failed">{{ tt('images.buildCountFailed', '失败') }}</option>
        <option value="cancelled">{{ tt('images.cancelled', '已取消') }}</option>
        <option value="abandoned">{{ tt('images.abandoned', '已放弃') }}</option>
      </select>
      <SearchInput v-model="keyword" :placeholder="tt('images.searchBuilds', '搜索 ID/规约/镜像')" @update:model-value="() => { page = 1; refresh(true) }" />
      <span class="muted counts">{{ tt('images.buildFilterActive', '进行中') }} {{ buildActiveCount }} · {{ tt('images.buildCountSucceeded', '成功') }} {{ buildCounts.succeeded || 0 }} · {{ tt('images.buildCountFailed', '失败') }} {{ (buildCounts.failed || 0) + (buildCounts.abandoned || 0) }}</span>
      <button class="btn btn--danger" type="button" :disabled="!selectedBuilds.length" @click="onBatchCancel">
        {{ tt('images.batchCancel', '批量取消') }} ({{ selectedBuilds.length }})
      </button>
      <button class="btn" type="button" @click="buildersVisible = true">{{ tt('images.builders', '构建器状态') }}</button>
      <span class="toolbar-sep" aria-hidden="true"></span>
      <button class="btn" type="button" @click="resetFilter"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
    </div>
    <div v-if="tab === 'artifacts'" class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('images.searchArtifacts', '搜索仓库/摘要')" @update:model-value="() => { page = 1; refresh(true) }" />
      <select v-model="artifactSort" class="select" @change="onFilterChange">
        <option value="builtAt">{{ tt('images.builtAt', '构建时间') }}</option>
        <option value="size">{{ tt('images.size', '大小') }}</option>
      </select>
      <button class="btn btn--primary" type="button" :disabled="!selectedArtifacts.length" @click="onBatchScanArtifacts">
        {{ tt('images.batchScan', '批量安全扫描') }} ({{ selectedArtifacts.length }})
      </button>
      <button class="btn btn--danger" type="button" :disabled="!selectedArtifacts.length" @click="batchDeleteArtifactsVisible = true">
        {{ tt('common.delete', '删除') }} ({{ selectedArtifacts.length }})
      </button>
      <span class="toolbar-sep" aria-hidden="true"></span>
      <button class="btn" type="button" @click="resetFilter"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
    </div>
    <div v-if="tab === 'specs'" class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('images.searchSpec', '搜索名称/说明')" @update:model-value="() => { page = 1; refresh(true) }" />
      <select v-model="specSort" class="select" @change="onFilterChange">
        <option value="created">{{ tt('images.sortCreated', '按创建时间') }}</option>
        <option value="updated">{{ tt('images.sortUpdated', '按更新时间') }}</option>
        <option value="name">{{ tt('images.sortName', '按名称') }}</option>
      </select>
      <span class="toolbar-sep" aria-hidden="true"></span>
      <button class="btn" type="button" @click="resetFilter"><PhArrowsClockwise :size="14" /> {{ tt('common.reset', '重置') }}</button>
    </div>

    <ErrorState v-if="failed && !loading" @retry="refresh" />

    <template v-else>
      <DataTable v-if="tab === 'baseImages'" :columns="baseColumns" :rows="baseImages" :loading="loading" :selectable="true" v-model:selected="selectedBase" :empty-title="tt('images.emptyBase', '暂无基础镜像')">
        <template #cell-name="{ row }">
          <div class="cell-main" :title="row.sourceRef || row.name">
            <button class="link cell-main__link" type="button" @click="openDetail(`/images/base-images/${row.id}`)">{{ row.name }}</button>
            <span class="cell-sub">{{ row.repository }}:{{ row.tag }}</span>
          </div>
          <span v-if="row.recommended" class="badge badge--rec">{{ tt('images.recommended', '推荐') }}</span>
        </template>
        <template #cell-pullStatus="{ row }">
          <ImagePullStatus :status="row.pullStatus" />
        </template>
        <template #cell-security="{ row }">
          <span v-if="row.artifact" class="muted" :title="tt('images.artifactHint', '非容器镜像（数据制品），不支持结构分析与安全扫描')">{{ tt('images.securityNA', '不适用') }}</span>
          <span v-else-if="row.pullStatus === 'registered' && !row.localAvailable" class="muted" :title="tt('images.notPulled', '尚未拉取')">—</span>
          <template v-else>
            <span class="scan" :class="'scan--' + (row.contentScanStatus || 'none')">{{ scanStatusText(row.contentScanStatus) }}</span>
            <span v-if="row.contentScanStatus === 'succeeded'" class="muted"> · {{ row.componentCount || 0 }}</span>
          </template>
        </template>
        <template #cell-progress="{ row }">
          <div v-if="row.pullStatus === 'pulling' || row.pullStatus === 'queued'" class="pull-progress">
            <ProgressBar
              :value="row.progressTotalBytes ? Math.round((Number(row.progressDoneBytes) / Number(row.progressTotalBytes)) * 100) : 0" status="running" />
            <span v-if="progressMeta(row)" class="muted pull-rate">{{ progressMeta(row) }}</span>
          </div>
          <span v-else class="muted">—</span>
        </template>
        <template #cell-updatedAt="{ row }">
          <span class="cell-time">{{ shortDateTime(String(row.updatedAt)) }}</span>
        </template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link link--muted" type="button" @click="openDetail(`/images/base-images/${row.id}`)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
            <button v-if="row.localRef" class="link" type="button" @click="onScan(row.id)">{{ tt('images.scan', '结构分析') }}</button>
            <template v-if="row.pullStatus === 'pulling' || row.pullStatus === 'queued'">
              <button class="link" type="button" @click="onPausePull(row.id)">{{ tt('images.pausePull', '暂停') }}</button>
              <button class="link link--danger" type="button" @click="onCancelPull(row.id)">{{ tt('images.cancelPull', '取消') }}</button>
            </template>
            <button v-else-if="row.pullStatus === 'paused'" class="link" type="button" @click="onPull(row)">{{ tt('images.resumePull', '继续') }}</button>
            <template v-else>
              <button class="link" type="button" @click="onPull(row)">{{ tt('images.pull', '拉取') }}</button>
              <button v-if="row.pullStatus === 'mirrored'" class="link" type="button" @click="onForcePull(row.id, row.name)">{{ tt('images.repull', '重拉') }}</button>
            </template>
            <button class="link link--danger" type="button" @click="askDelete('baseImage', row.id, row.name)"><PhTrash :size="14" /> {{ tt('common.delete', '删除') }}</button>
          </div>
        </template>
      </DataTable>

      <DataTable v-else-if="tab === 'specs'" :columns="specColumns" :rows="specs" :loading="loading" :empty-title="tt('images.emptySpecs', '暂无规约')">
        <template #cell-name="{ row }">
          <div class="cell-main" :title="row.name">
            <button class="link cell-main__link" type="button" @click="openDetail(`/images/specs/${row.id}`)">{{ row.name }}</button>
            <span class="cell-sub">{{ row.description || row.id }}</span>
          </div>
        </template>
        <template #cell-baseImage="{ value }">
          <span v-if="value" class="base-ref">
            <span class="origin-badge" :class="'is-' + inferBaseImageOrigin(String(value))">
              {{ inferBaseImageOrigin(String(value)) === 'public' ? tt('images.originPublic', '公网') : tt('images.originLocal', '本地仓') }}</span>
            <span class="mono ellipsis" :title="String(value)">{{ value }}</span>
          </span>
          <span v-else class="muted">—</span>
        </template>
        <template #cell-latestBuild="{ row }">
          <template v-if="specStats[row.id]?.latestBuildStatus">
            <StatusTag type="image-build" :status="String(specStats[row.id].latestBuildStatus)" />
          </template>
          <span v-else class="muted">{{ tt('images.noBuild', '未构建') }}</span>
        </template>
        <template #cell-historyCount="{ row }">{{ specStats[row.id]?.historyCount ?? '—' }}</template>
        <template #cell-buildCount="{ row }">{{ specStats[row.id]?.buildCount ?? '—' }}</template>
        <template #cell-createdAt="{ row }"><span class="cell-time">{{ shortDateTime(String(row.createdAt)) }}</span></template>
        <template #cell-updatedAt="{ row }"><span class="cell-time">{{ shortDateTime(String(row.updatedAt)) }}</span></template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link link--muted" type="button" @click="openEdit(row)">{{ tt('common.edit', '编辑') }}</button>
            <button class="link link--primary" type="button" @click="submitBuild(row)"><PhPlay :size="14" /> {{ tt('images.build', '构建') }}</button>
            <button class="link link--danger" type="button" @click="askDelete('spec', row.id, row.name)"><PhTrash :size="14" /> {{ tt('common.delete', '删除') }}</button>
          </div>
        </template>
      </DataTable>

      <DataTable v-else-if="tab === 'builds'" :columns="buildColumns" :rows="builds" :loading="loading" :selectable="true" v-model:selected="selectedBuilds" :empty-title="tt('images.emptyBuilds', '暂无构建任务')">
        <template #cell-specId="{ row }">
          <div class="cell-main">
            <button v-if="row.specId" class="link cell-main__link" type="button" :title="row.specName || row.specId"
              @click="openDetail(`/images/specs/${row.specId}`)"><PhFileText :size="14" /> {{ row.specName || `#${row.specId}` }}</button>
            <span v-else class="cell-main__link"><PhFileText :size="14" /> {{ tt('images.specAdhoc', '临时规约') }}</span>
            <span class="cell-sub">
              <button class="link link--muted mono" type="button" :title="tt('common.detail', '详情')"
                @click="openDetail(`/images/builds/${row.id}`)">#{{ row.id }}</button><CopyButton :text="String(row.id)" />
              <span class="badge">{{ row.source || 'manual' }}<template v-if="row.actor">·{{ row.actor }}</template></span>
              <span v-if="row.imageRepository" class="mono ellipsis" :title="`${row.imageRepository}${row.imageDigest ? '@' + row.imageDigest : ''}`">
                {{ shortRepo(row.imageRepository) }}</span>
            </span>
          </div>
        </template>
        <template #cell-targetImage="{ row }">
          <span v-if="row.imageRepository" class="mono ellipsis" style="display:inline-flex; align-items:center; gap:4px" :title="row.imageRepository">
            <button class="link ellipsis" type="button" :title="row.imageRepository" @click="openDetail(`/images/builds/${row.id}`)">{{ displayBuildImage(row) }}</button>
            <CopyButton :text="row.imageRepository + (row.imageDigest ? '@' + row.imageDigest : '')" />
          </span>
          <span v-else class="muted">—</span>
        </template>
        <template #cell-baseImage="{ row }">
          <template v-if="row.baseImage">
            <span class="base-ref">
              <span class="origin-badge" :class="'is-' + inferBaseImageOrigin(String(row.baseImage))">
                {{ inferBaseImageOrigin(String(row.baseImage)) === 'public' ? tt('images.originPublic', '公网') : tt('images.originLocal', '本地仓') }}</span>
              <button v-if="row.baseImageId" class="link link--muted mono ellipsis" type="button" :title="row.baseImage"
                @click="openDetail(`/images/base-images/${row.baseImageId}`)"><PhStack :size="14" /> {{ row.baseImage }}</button>
              <span v-else class="mono ellipsis" :title="row.baseImage"><PhStack :size="14" /> {{ row.baseImage }}</span>
              <CopyButton :text="row.baseImage" />
            </span>
          </template>
          <span v-else class="muted">—</span>
        </template>
        <template #cell-builderName="{ row }">
          <div class="cell-main builder-cell">
            <button v-if="builderComponentId(row)" class="link link--muted build-chip" type="button"
              :title="row.builderName" @click="openDetail(`/components/${builderComponentId(row)}`)">
              <PhCube :size="13" /> {{ row.builderName }}
            </button>
            <span v-else-if="row.builderName" class="build-chip muted" :title="row.builderName"><PhCube :size="13" /> {{ row.builderName }}</span>
            <span v-else class="muted build-chip">—</span>
            <button v-if="row.nodeId" class="link link--muted build-chip" type="button"
              :title="row.builderHost || row.nodeId" @click="openDetail(`/nodes/${row.nodeId}`)">
              <PhDesktop :size="13" /> {{ row.builderHost || row.nodeId }}
            </button>
            <span v-else class="muted build-chip">—</span>
          </div>
        </template>
        <template #cell-status="{ value }"><StatusTag :status="String(value)" type="image-build" /></template>
        <template #cell-progress="{ row }">
          <div class="cell-main">
            <ProgressBar
              :value="row.status === 'succeeded' ? 100 : row.progress"
              :status="row.status === 'running' ? 'running' : row.status === 'succeeded' ? 'succeeded' : (['failed','abandoned','cancelled'].includes(row.status) ? 'failed' : 'pending')"
              :height="4"
            />
            <span class="cell-sub">{{ row.phase || '—' }}</span>
          </div>
        </template>
        <template #cell-submittedAt="{ row }"><span class="cell-time">{{ shortDateTime(String(row.submittedAt)) }}</span></template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button v-if="isBuildActive(row)" class="link link--danger" type="button" @click="askCancelBuild(row)"><PhX :size="14" /> {{ tt('baseModel.cancel', '取消') }}</button>
            <button v-else-if="row.status === 'failed'" class="link link--primary" type="button" @click="doRetryBuild(row)"><PhArrowsClockwise :size="14" /> {{ tt('images.retry', '重试') }}</button>
            <button class="link link--muted" type="button" @click="openBuild(row.id)"><PhTerminal :size="14" /> {{ tt('images.logPreview', '日志预览') }}</button>
            <button class="link link--muted" type="button" @click="openDetail(`/images/builds/${row.id}`)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
            <DropdownMenu :items="buildMenuItems(row)" @select="(k) => onBuildMenu(row, k)">
              <template #trigger><PhDotsThreeVertical :size="16" /></template>
            </DropdownMenu>
          </div>
        </template>
      </DataTable>

      <DataTable v-else-if="tab === 'artifacts'" :columns="artifactColumns" :rows="artifacts" :loading="loading" :selectable="true" v-model:selected="selectedArtifacts" :empty-title="tt('images.emptyArtifacts', '暂无镜像产物')">
        <template #cell-localAvailable="{ row }">
          <span v-if="row.localAvailable === true" class="scan scan--succeeded">{{ tt('images.available', '可用') }}</span>
          <span v-else-if="row.localAvailable === false" class="muted">{{ tt('images.unavailable', '不可用') }}</span>
          <span v-else class="muted">—</span>
        </template>
        <template #cell-repository="{ row }"><button class="link ellipsis" :title="row.repository + (row.tag ? ':' + row.tag : '')" type="button" @click="openDetail(`/images/artifacts/${row.id}`)">{{ displayArtifactRepo(row) }}</button><CopyButton :text="row.repository + (row.tag ? ':' + row.tag : '') + (row.digest ? '@' + row.digest : '')" /></template>
        <template #cell-security="{ row }">
          <div class="sec">
            <span v-if="row.signed" class="badge badge--ok">{{ tt('images.signed', '已签名') }}</span>
            <span v-if="row.hasSbom" class="badge">{{ tt('images.sbom', 'SBOM') }}·{{ row.componentCount }}</span>
            <span v-if="row.critical" class="badge badge--crit">C {{ row.critical }}</span>
            <span v-if="row.high" class="badge badge--high">H {{ row.high }}</span>
            <span v-if="row.medium" class="badge badge--med">M {{ row.medium }}</span>
            <span v-if="row.low" class="badge badge--low">L {{ row.low }}</span>
            <span v-if="!row.signed && !row.hasSbom && !row.critical && !row.high && !row.medium && !row.low" class="muted">—</span>
          </div>
        </template>
        <template #cell-builtAt="{ row }"><span class="cell-time">{{ shortDateTime(String(row.builtAt)) }}</span></template>
        <template #cell-actions="{ row }">
          <div class="row-actions">
            <button class="link link--muted" type="button" @click="openArtifact(row.id)">{{ tt('images.preview', '预览') }}</button>
            <button class="link link--muted" type="button" @click="openDetail(`/images/artifacts/${row.id}`)"><PhEye :size="14" /> {{ tt('common.detail', '详情') }}</button>
            <button class="link link--danger" type="button" @click="askDelete('artifact', row.id, row.repository)"><PhTrash :size="14" /> {{ tt('common.delete', '删除') }}</button>
          </div>
        </template>
      </DataTable>

      <DataTable v-else :columns="indexColumns" :rows="indexItems" :loading="loading" :empty-title="tt('images.emptyIndex', '暂无索引')">
        <template #cell-disposition="{ value }"><span class="disposition" :class="'is-' + (value || 'allow')">{{ value || '—' }}</span></template>
      </DataTable>
      <PaginationBar :total="total" :page="page" :size="size" @update:page="onPage" @update:size="onSize" />
    </template>

    <SpecEditorDialog :visible="editorVisible" :spec="editTarget" @close="editorVisible = false" @saved="() => { editorVisible = false; refresh(true) }" />
    <BuildDetailDialog :visible="buildVisible" :build-id="buildTarget" @close="buildVisible = false" @changed="refresh" />
    <ArtifactDetailDialog :visible="artifactVisible" :artifact-id="artifactTarget" @close="artifactVisible = false" />
    <RegisterBaseImageDialog :visible="registerVisible" @close="registerVisible = false" @saved="refresh" />
    <ConfirmDialog v-model:visible="forceVisible" :title="forcePending?.force ? tt('images.repull', '重拉') : tt('images.pull', '拉取')"
      :message="forcePending?.force
        ? tt('images.repullConfirm', '将强制重新拉取「{name}」并更新摘要。\n上游：{up}\n当前：{cur}', { name: forcePending?.name || '', up: (forcePending?.upstream || '—').slice(0, 23), cur: (forcePending?.current || '—').slice(0, 23) })
        : tt('images.pullConfirm', '将拉取「{name}」到本地仓库，是否继续？', { name: forcePending?.name || '' })"
      :danger="!!forcePending?.force"
      :confirm-text="forcePending?.force ? tt('images.repull', '重拉') : tt('images.pull', '拉取')"
      @confirm="onForceConfirm" @cancel="forcePending = null" />
    <BuildersDialog :visible="buildersVisible" @close="buildersVisible = false" />
    <ConfirmDialog v-model:visible="batchDeleteArtifactsVisible" :title="tt('common.delete', '删除')"
      :message="tt('images.batchDeleteArtifactsConfirm', '确定删除选中的 {n} 个产物？', { n: selectedArtifacts.length })"
      :confirm-text="tt('common.delete', '删除')" danger @confirm="doBatchDeleteArtifacts" />
    <ConfirmDialog v-model:visible="batchCancelVisible" :title="tt('images.batchCancel', '批量取消')"
      :message="tt('images.batchCancelConfirm', '确定取消选中的 {n} 个任务？仅非终态任务会被取消。', { n: selectedBuilds.length })"
      :confirm-text="tt('images.batchCancel', '批量取消')" danger @confirm="doBatchCancel" />

    <ConfirmDialog v-model:visible="cancelBuildVisible" :title="tt('baseModel.cancel', '取消')"
      :message="tt('images.cancelBuildConfirm', '确定取消构建任务 #{id}？进行中的构建将被中止。', { id: cancelBuildTarget?.id || '' })"
      :confirm-text="tt('baseModel.cancel', '取消')" danger @confirm="doCancelBuild" />

    <ConfirmDialog
      v-model:visible="confirm.visible"
      :title="tt('images.deleteTitle', '删除确认')"
      :message="tt('images.deleteConfirm', '确定删除「{name}」？', { name: confirm.name })"
      danger
      @confirm="doDelete"
    />
  </div>
</template>

<style scoped>
.tabs { display: flex; gap: var(--space-2); margin-bottom: var(--space-3); border-bottom: 1px solid var(--border); }
.disposition { padding: 1px 8px; border-radius: 10px; font-size: var(--fs-caption); border: 1px solid var(--border); }
.disposition.is-allow { color: var(--color-success, #2e7d32); border-color: currentColor; }
.disposition.is-warn { color: var(--color-warning, #d68b00); border-color: currentColor; }
.disposition.is-block, .disposition.is-quarantine { color: var(--color-danger, #d33); border-color: currentColor; }
.tabs__item { border: none; background: none; padding: var(--space-2) var(--space-3); color: var(--text-secondary); cursor: pointer; border-bottom: 2px solid transparent; }
.tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: 600; }
.toolbar { display: flex; gap: var(--space-2); margin-bottom: var(--space-3); }
.ellipsis { display: inline-block; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.sec { display: flex; flex-wrap: wrap; gap: 4px; }
.sec .badge { padding: 0 6px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); }
.sec .badge--ok { color: var(--color-success); border-color: var(--color-success); }
.sec .badge--crit { color: #fff; background: #b91c1c; border-color: #b91c1c; }
.sec .badge--high { color: #fff; background: #dc2626; border-color: #dc2626; }
.sec .badge--med { color: #fff; background: #d97706; border-color: #d97706; }
.sec .badge--low { color: #fff; background: #2563eb; border-color: #2563eb; }
.muted { color: var(--text-secondary); }
.select { padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: inherit; }
.badge--rec { margin-left: 6px; padding: 0 6px; border: 1px solid var(--color-primary); color: var(--color-primary); border-radius: 999px; font-size: var(--fs-small); }
.pull { padding: 0 6px; border-radius: 999px; border: 1px solid var(--border); font-size: var(--fs-small); }
.pull--registered { color: var(--text-secondary); }
.pull--queued { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
.pull--pulling { color: var(--color-primary); border-color: var(--color-primary); }
.cell-main { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.builder-cell { display: flex; flex-direction: column; align-items: flex-start; gap: 3px; }
.build-chip { display: inline-flex; align-items: center; gap: 4px; max-width: 100%; padding: 1px 8px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); text-decoration: none; }
.build-chip > svg { flex: 0 0 auto; }
.link.build-chip:hover { border-color: var(--color-primary); }
.base-ref { display: inline-flex; align-items: center; gap: 6px; min-width: 0; }
.origin-badge { flex: 0 0 auto; padding: 0 6px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); color: var(--text-secondary); }
.origin-badge.is-local { color: var(--color-primary); border-color: var(--color-primary); }
.origin-badge.is-public { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
.cell-main__link { text-align: start; padding: 0; }
.cell-sub { font-size: var(--fs-small); color: var(--text-tertiary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.pull--mirrored { color: var(--color-success); border-color: var(--color-success); }
.pull--failed, .pull--cancelled { color: var(--color-danger); border-color: var(--color-danger); }
.pull--paused { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
.pull-progress { display: flex; flex-direction: column; gap: 2px; }
.pull-rate { font-size: var(--fs-small); white-space: nowrap; }
.scan { display: inline-flex; align-items: center; padding: 1px 8px; border-radius: 999px; font-size: 12px; border: 1px solid var(--border-color); }
.scan--none { color: var(--text-secondary); }
.scan--pending, .scan--running { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
.scan--succeeded { color: var(--color-success); border-color: var(--color-success); }
.scan--failed { color: var(--color-danger); border-color: var(--color-danger); }
.toolbar-sep { width: 1px; height: 18px; background: var(--border); }
.cell-time { font-size: var(--fs-small); color: var(--text-secondary); font-variant-numeric: tabular-nums; }
.row-actions { display: inline-flex; align-items: center; justify-content: flex-end; gap: var(--space-2); flex-wrap: nowrap; white-space: nowrap; }
.row-actions .link { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); }
.row-actions .link svg { width: 13px; height: 13px; }
:deep(.data-table__table tbody td) { font-size: 13px; }
:deep(.data-table__table th:last-child),
:deep(.data-table__table td:last-child) { padding-inline-end: var(--space-2); }
</style>
