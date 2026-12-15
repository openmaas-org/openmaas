<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 存储治理：只读概览、孤儿前缀扫描、清理候选 dry-run。 */
import { computed, onMounted, ref } from 'vue'
import { PhArrowsClockwise, PhMagnifyingGlass, PhPlay } from '@phosphor-icons/vue'
import { ErrorState, PageHeader, RefreshControl } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import {
  cancelArtifactCleanup, cancelCompressionCleanup, getStorageOverview, listArtifactCleanupJobs,
  listCompressionCleanupJobs, conditionalCleanup, previewCleanupBatch, requestArtifactCleanup, requestFailedRunCleanup,
  scanStorageOrphans, storageDryRun, submitCleanupBatch,
  type CleanupBatchPreview, type CleanupBatchResult, type CleanupSelection,
  type StorageCleanupCandidate, type StorageCleanupJob, type StorageDryRun,
  type StorageOrphanScan, type StorageOverview
} from '@/api/storageGovernance'
import { tt } from '@/utils/i18nText'

const toast = useToast()
const { formatBytes, formatDate } = useLocale()
const overview = ref<StorageOverview | null>(null)
const orphans = ref<StorageOrphanScan | null>(null)
const dryRun = ref<StorageDryRun | null>(null)
const cleanupJobs = ref<Array<StorageCleanupJob & { source: 'artifact' | 'compression' }>>([])
const selectedKeys = ref<string[]>([])
const batchPreview = ref<CleanupBatchPreview | null>(null)
const batchResult = ref<CleanupBatchResult | null>(null)
const batchSubmitting = ref(false)
const conditionalRunning = ref(false)
const cleanupStatus = ref('pending')

function candidateKey(item: StorageCleanupCandidate): string {
  return `${item.type}:${item.sourceId}`
}

const selectableCandidates = computed(() => (dryRun.value?.candidates || []).filter((item) =>
  Boolean(item.sourceId) && (item.type === 'dev_artifact' || item.type === 'failed_run_prefix')))
const selectedCandidates = computed<CleanupSelection[]>(() => selectableCandidates.value
  .filter((item) => selectedKeys.value.includes(candidateKey(item)))
  .map((item) => ({ type: item.type, sourceId: String(item.sourceId) })))
const allSelected = computed(() => selectableCandidates.value.length > 0
  && selectedCandidates.value.length === selectableCandidates.value.length)

function toggleCandidate(item: StorageCleanupCandidate): void {
  const key = candidateKey(item)
  selectedKeys.value = selectedKeys.value.includes(key)
    ? selectedKeys.value.filter((value) => value !== key)
    : [...selectedKeys.value, key]
  batchPreview.value = null
  batchResult.value = null
}

function toggleAll(): void {
  selectedKeys.value = allSelected.value ? [] : selectableCandidates.value.map(candidateKey)
  batchPreview.value = null
  batchResult.value = null
}

/** 预览选中的清理项。 */
async function previewBatch(): Promise<void> {
  if (!selectedCandidates.value.length) return
  batchResult.value = null
  try {
    batchPreview.value = await previewCleanupBatch(selectedCandidates.value)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 按条件清理：自动跳过阻断项。 */
async function runConditionalCleanup(): Promise<void> {
  if (!window.confirm(tt('storageGovernance.conditionalConfirm', '按当前类型和天数提交清理？阻断项会自动跳过，请求进入 7 天缓冲。'))) return
  conditionalRunning.value = true
  try {
    const result = await conditionalCleanup(candidateType.value, days.value, 100, 'storage governance P2 conditional')
    batchResult.value = result
    if (result.success) {
      toast.success(result.message)
      await loadCleanupJobs()
      await runPreview()
    } else {
      toast.error(result.message)
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    conditionalRunning.value = false
  }
}

/** 提交批量清理；后端失败会补偿已提交请求。 */
async function submitBatch(): Promise<void> {
  if (!batchPreview.value?.ready || !selectedCandidates.value.length) return
  batchSubmitting.value = true
  try {
    batchResult.value = await submitCleanupBatch(
      selectedCandidates.value, 'storage governance P2',
      `cleanup-${Date.now()}-${Math.random().toString(36).slice(2)}`)
    if (batchResult.value.success) {
      toast.success(batchResult.value.message)
      selectedKeys.value = []
      batchPreview.value = null
      await loadCleanupJobs()
      await runPreview()
    } else {
      toast.error(batchResult.value.message)
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    batchSubmitting.value = false
  }
}
const loading = ref(false)
const scanning = ref(false)
const running = ref(false)
const failed = ref(false)
const days = ref(30)
const candidateType = ref('all')

const artifactAgeTotal = computed(() => overview.value?.artifactBytes || 0)
const runStatusTotal = computed(() => overview.value?.runCount || 0)

async function load(silent = false, manual = false): Promise<void> {
  if (!silent) loading.value = true
  if (manual) loading.value = true
  failed.value = false
  try {
    overview.value = await getStorageOverview()
    if (manual) toast.success(tt('storageGovernance.refreshed', '存储概览已刷新'))
  } catch (e) {
    failed.value = true
    if (!silent) toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

async function scan(): Promise<void> {
  scanning.value = true
  try {
    orphans.value = await scanStorageOrphans(200)
    toast.success(tt('storageGovernance.scanDone', '孤儿前缀扫描完成'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    scanning.value = false
  }
}

async function runPreview(): Promise<void> {
  running.value = true
  try {
    dryRun.value = await storageDryRun(days.value, candidateType.value, 100)
    toast.success(tt('storageGovernance.previewDone', 'dry-run 预览已生成'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    running.value = false
  }
}

/** 加载两边的待清理请求。 */
async function loadCleanupJobs(): Promise<void> {
  try {
    const [artifacts, compressions] = await Promise.all([
      listArtifactCleanupJobs(cleanupStatus.value),
      listCompressionCleanupJobs(cleanupStatus.value)
    ])
    cleanupJobs.value = [
      ...artifacts.map((job) => ({ ...job, source: 'artifact' as const })),
      ...compressions.map((job) => ({ ...job, source: 'compression' as const }))
    ]
  } catch {
    cleanupJobs.value = []
  }
}

/** 提交单个清理候选；后端会再次做引用检查。 */
async function submitCleanup(candidate: StorageCleanupCandidate): Promise<void> {
  if (!candidate.sourceId) return
  const label = candidate.type === 'dev_artifact'
    ? tt('storageGovernance.cleanupArtifactConfirm', '提交制品 {id} 清理？将进入 7 天缓冲，期间可取消。', { id: candidate.sourceId })
    : tt('storageGovernance.cleanupPrefixConfirm', '提交任务 {id} 的失败前缀清理？将进入 7 天缓冲，期间可取消。', { id: candidate.sourceId })
  if (!window.confirm(label)) return
  try {
    if (candidate.type === 'dev_artifact') {
      await requestArtifactCleanup(String(candidate.sourceId), 'storage governance P1')
    } else {
      await requestFailedRunCleanup(String(candidate.sourceId), 'storage governance P1')
    }
    toast.success(tt('storageGovernance.cleanupRequested', '已提交清理请求，进入 7 天缓冲'))
    await loadCleanupJobs()
    await runPreview()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 取消待清理请求。 */
async function cancelCleanup(row: StorageCleanupJob & { source: 'artifact' | 'compression' }): Promise<void> {
  if (!window.confirm(tt('storageGovernance.cancelCleanupConfirm', '确定取消该清理请求并恢复？'))) return
  try {
    if (row.source === 'artifact') await cancelArtifactCleanup(row.id)
    else await cancelCompressionCleanup(row.id)
    toast.success(tt('storageGovernance.cleanupCancelled', '已取消清理请求'))
    await loadCleanupJobs()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function cleanupTarget(row: StorageCleanupJob & { source: 'artifact' | 'compression' }): string {
  return row.source === 'artifact' ? `artifact:${row.artifactId}` : (row.prefix || '')
}

onMounted(() => {
  void load()
  void loadCleanupJobs()
})
</script>

<template>
  <div>
    <PageHeader :title="tt('storageGovernance.title', '存储治理')"
      :subtitle="tt('storageGovernance.subtitle', '存储概览、孤儿前缀、清理候选 dry-run；提交清理进入 7 天缓冲')">
      <template #actions>
        <RefreshControl :enabled="true" :interval="0" :loading="loading" @refresh="load(true, true)" />
      </template>
    </PageHeader>

    <ErrorState v-if="failed && !overview" :message="tt('common.loadFailed', '数据加载失败')" @retry="load()" />

    <template v-else>
      <div class="notice">
        <strong>{{ tt('storageGovernance.controlled', '受控清理（7 天缓冲）') }}</strong>
        {{ tt('storageGovernance.controlledHint', 'dry-run 和提交请求不会立即删除；提交后进入 7 天缓冲，可取消。') }}
      </div>

      <div v-if="overview" class="stats">
        <div class="stat">
          <span class="stat__label">{{ tt('storageGovernance.artifactTotal', 'Artifact 总量') }}</span>
          <strong>{{ formatBytes(overview.artifactBytes) }}</strong>
          <span class="stat__sub">{{ tt('storageGovernance.count', '{count} 个', { count: overview.artifactCount }) }}</span>
        </div>
        <div class="stat">
          <span class="stat__label">{{ tt('storageGovernance.runTotal', '压缩 Run') }}</span>
          <strong>{{ overview.runCount }}</strong>
          <span class="stat__sub">{{ tt('storageGovernance.statusGroups', '{count} 种状态', { count: overview.runsByStatus.length }) }}</span>
        </div>
        <div class="stat">
          <span class="stat__label">{{ tt('storageGovernance.logTotal', 'Step 日志') }}</span>
          <strong>{{ formatBytes(overview.logBytes) }}</strong>
          <span class="stat__sub">{{ tt('storageGovernance.logRows', '{count} 行', { count: overview.logRows }) }}</span>
        </div>
        <div class="stat">
          <span class="stat__label">{{ tt('storageGovernance.orphan', '孤儿前缀') }}</span>
          <strong>{{ orphans ? orphans.orphanCount : '—' }}</strong>
          <span class="stat__sub">{{ orphans ? formatBytes(orphans.orphanBytes) : tt('storageGovernance.notScanned', '尚未扫描') }}</span>
        </div>
      </div>

      <div v-if="overview" class="grid2">
        <section class="panel">
          <h3 class="panel__title">{{ tt('storageGovernance.artifactByStage', 'Artifact 按阶段') }}</h3>
          <ul class="breakdown">
            <li v-for="bucket in overview.artifactsByStage" :key="bucket.key">
              <span>{{ bucket.key }}</span><strong>{{ formatBytes(bucket.bytes) }}</strong><span class="muted">{{ bucket.count }}</span>
            </li>
          </ul>
          <p v-if="!overview.artifactsByStage.length" class="muted">{{ tt('common.noData', '暂无数据') }}</p>
        </section>
        <section class="panel">
          <h3 class="panel__title">{{ tt('storageGovernance.artifactBySource', 'Artifact 按来源') }}</h3>
          <ul class="breakdown">
            <li v-for="bucket in overview.artifactsBySource" :key="bucket.key">
              <span>{{ bucket.key }}</span><strong>{{ formatBytes(bucket.bytes) }}</strong><span class="muted">{{ bucket.count }}</span>
            </li>
          </ul>
          <p v-if="!overview.artifactsBySource.length" class="muted">{{ tt('common.noData', '暂无数据') }}</p>
        </section>
        <section class="panel">
          <h3 class="panel__title">{{ tt('storageGovernance.artifactByAge', 'Artifact 按年龄') }}</h3>
          <ul class="breakdown">
            <li v-for="bucket in overview.artifactsByAge" :key="bucket.key">
              <span>{{ bucket.key }}</span><strong>{{ formatBytes(bucket.bytes) }}</strong><span class="muted">{{ bucket.count }}</span>
            </li>
          </ul>
          <p v-if="!artifactAgeTotal" class="muted">{{ tt('common.noData', '暂无数据') }}</p>
        </section>
        <section class="panel">
          <h3 class="panel__title">{{ tt('storageGovernance.runs', '压缩 Run') }}</h3>
          <ul class="breakdown">
            <li v-for="bucket in overview.runsByStatus" :key="bucket.key">
              <span>{{ bucket.key }}</span><strong>{{ bucket.count }}</strong>
            </li>
          </ul>
          <p v-if="!runStatusTotal" class="muted">{{ tt('common.noData', '暂无数据') }}</p>
        </section>
      </div>

      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('storageGovernance.orphans', '孤儿 MinIO 前缀') }}</h3>
          <button class="btn btn--small" type="button" :disabled="scanning" @click="scan">
            <PhMagnifyingGlass :size="14" />{{ scanning ? tt('storageGovernance.scanning', '扫描中…') : tt('storageGovernance.scan', '扫描') }}
          </button>
        </div>
        <p class="hint">{{ tt('storageGovernance.orphansHint', '仅统计 compress 前缀下无对应压缩任务/制品记录的目录；扫描只读。') }}</p>
        <div v-if="orphans" class="summary">
          <span>{{ tt('storageGovernance.scannedObjects', '扫描对象 {count}', { count: orphans.scannedObjects }) }}</span>
          <span>{{ tt('storageGovernance.prefixCount', '前缀 {count}', { count: orphans.prefixCount }) }}</span>
          <strong>{{ tt('storageGovernance.orphanCount', '孤儿 {count}', { count: orphans.orphanCount }) }}</strong>
          <span>{{ formatBytes(orphans.orphanBytes) }}</span>
        </div>
        <table v-if="orphans?.orphans.length" class="data">
          <thead><tr><th>{{ tt('storageGovernance.prefix', '前缀') }}</th><th>{{ tt('storageGovernance.objects', '对象数') }}</th><th>{{ tt('storageGovernance.bytes', '体积') }}</th></tr></thead>
          <tbody>
            <tr v-for="item in orphans.orphans" :key="item.prefix">
              <td class="mono">{{ item.prefix }}</td><td>{{ item.objects }}</td><td>{{ formatBytes(item.bytes) }}</td>
            </tr>
          </tbody>
        </table>
        <p v-if="orphans && !orphans.orphans.length" class="muted">{{ tt('storageGovernance.noOrphans', '未发现孤儿前缀') }}</p>
      </section>

      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('storageGovernance.dryRun', '清理候选 dry-run') }}</h3>
          <div class="filters">
            <label>{{ tt('storageGovernance.olderThan', '早于') }} <input v-model.number="days" type="number" min="1" max="3650" class="num"> {{ tt('storageGovernance.days', '天') }}</label>
            <select v-model="candidateType" class="control">
              <option value="all">{{ tt('common.all', '全部') }}</option>
              <option value="failed_run_prefix">failed_run_prefix</option>
              <option value="orphan_prefix">orphan_prefix</option>
              <option value="dev_artifact">dev_artifact</option>
            </select>
            <button class="btn btn--small" type="button" :disabled="running" @click="runPreview">
              <PhPlay :size="14" />{{ running ? tt('storageGovernance.running', '预览中…') : tt('storageGovernance.preview', '生成预览') }}
            </button>
          </div>
        </div>
        <p class="hint">{{ tt('storageGovernance.dryRunHint', 'dry-run 不执行删除；提交清理后 artifact-service 会再次执行引用检查，并进入 7 天缓冲。') }}</p>
        <div v-if="dryRun" class="summary">
          <span>{{ tt('storageGovernance.scannedPrefixes', '扫描前缀 {count}', { count: dryRun.scanned }) }}</span>
          <strong>{{ tt('storageGovernance.candidates', '候选 {count}', { count: dryRun.candidateCount }) }}</strong>
          <span>{{ formatBytes(dryRun.candidateBytes) }}</span>
        </div>
        <p v-if="dryRun" class="notice notice--inline">{{ dryRun.note }}</p>
        <div v-if="dryRun?.candidates.length" class="batch-bar">
          <button class="link" type="button" @click="toggleAll">{{ allSelected ? tt('storageGovernance.clearSelection', '取消全选') : tt('storageGovernance.selectAll', '全选可清理') }}</button>
          <span>{{ tt('storageGovernance.selectedCount', '已选 {count}', { count: selectedCandidates.length }) }}</span>
          <button class="btn btn--small" type="button" :disabled="!selectedCandidates.length" @click="previewBatch">
            {{ tt('storageGovernance.previewSelected', '预览选中') }}
          </button>
          <button class="btn btn--small" type="button" :disabled="conditionalRunning" @click="runConditionalCleanup">
            {{ conditionalRunning ? tt('storageGovernance.submitting', '提交中…') : tt('storageGovernance.conditional', '按条件清理') }}
          </button>
        </div>
        <div v-if="batchPreview" class="batch-preview">
          <div class="summary">
            <strong>{{ batchPreview.ready ? tt('storageGovernance.batchReady', '可提交') : tt('storageGovernance.batchBlocked', '存在阻断项') }}</strong>
            <span>{{ tt('storageGovernance.candidates', '候选 {count}', { count: batchPreview.items.length }) }}</span>
            <span>{{ formatBytes(batchPreview.totalBytes) }}</span>
          </div>
          <ul class="preview-list">
            <li v-for="item in batchPreview.items" :key="item.type + item.sourceId">
              <span>{{ item.type }} · {{ item.target || item.sourceId }}</span>
              <span>{{ formatBytes(item.bytes) }}</span>
              <span v-if="!item.eligible" class="warn">{{ item.blockers.join('；') }}</span>
            </li>
          </ul>
          <button class="btn btn--primary btn--small" type="button"
            :disabled="!batchPreview.ready || batchSubmitting" @click="submitBatch">
            {{ batchSubmitting ? tt('storageGovernance.submitting', '提交中…') : tt('storageGovernance.submitSelected', '提交选中清理（7 天缓冲）') }}
          </button>
          <p v-if="batchResult && !batchResult.success" class="warn">{{ batchResult.message }}</p>
          <p v-if="batchResult?.compensated?.length" class="warn">
            {{ tt('storageGovernance.compensated', '已回滚：{items}', { items: batchResult.compensated.join('、') }) }}
          </p>
        </div>
        <table v-if="dryRun?.candidates.length" class="data">
          <thead><tr><th></th><th>{{ tt('storageGovernance.type', '类型') }}</th><th>{{ tt('storageGovernance.target', '目标') }}</th><th>{{ tt('storageGovernance.bytes', '体积') }}</th><th>{{ tt('storageGovernance.blockers', '阻断/警告') }}</th><th>{{ tt('common.actions', '操作') }}</th></tr></thead>
          <tbody>
            <tr v-for="item in dryRun.candidates" :key="item.type + item.target">
              <td>
                <input v-if="item.sourceId && (item.type === 'dev_artifact' || item.type === 'failed_run_prefix')"
                  type="checkbox" :checked="selectedKeys.includes(candidateKey(item))" @change="toggleCandidate(item)">
              </td>
              <td>{{ item.type }}</td><td class="mono">{{ item.target }}</td><td>{{ formatBytes(item.bytes) }}</td>
              <td><span v-for="text in [...item.blockers, ...item.warnings]" :key="text" class="warn">{{ text }}</span></td>
              <td>
                <button v-if="item.sourceId && (item.type === 'dev_artifact' || item.type === 'failed_run_prefix')"
                  class="link" type="button" @click="submitCleanup(item)">{{ tt('storageGovernance.requestCleanup', '提交清理') }}</button>
                <span v-else class="muted">—</span>
              </td>
            </tr>
          </tbody>
        </table>
        <p v-if="dryRun && !dryRun.candidates.length" class="muted">{{ tt('storageGovernance.noCandidates', '暂无清理候选') }}</p>
      </section>

      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('storageGovernance.pendingCleanup', '待清理请求 / 清理历史') }}</h3>
          <div class="filters">
            <select v-model="cleanupStatus" class="control" @change="loadCleanupJobs">
              <option value="pending">{{ tt('storageGovernance.pending', '待清理') }}</option>
              <option value="purged">{{ tt('storageGovernance.purged', '已完成') }}</option>
              <option value="blocked">{{ tt('storageGovernance.blocked', '已阻断') }}</option>
              <option value="cancelled">{{ tt('storageGovernance.cancelled', '已取消') }}</option>
              <option value="all">{{ tt('common.all', '全部') }}</option>
            </select>
            <button class="btn btn--small" type="button" @click="loadCleanupJobs">{{ tt('common.refresh', '刷新') }}</button>
          </div>
        </div>
        <p class="hint">{{ tt('storageGovernance.pendingCleanupHint', '请求进入 7 天缓冲，期间可取消；到期后由后台重新检查引用并物理删除。') }}</p>
        <table v-if="cleanupJobs.length" class="data">
          <thead><tr><th>{{ tt('storageGovernance.source', '来源') }}</th><th>{{ tt('storageGovernance.target', '目标') }}</th><th>{{ tt('common.status', '状态') }}</th><th>{{ tt('storageGovernance.purgeAfter', '删除时间') }}</th><th>{{ tt('common.actions', '操作') }}</th></tr></thead>
          <tbody>
            <tr v-for="row in cleanupJobs" :key="row.source + row.id">
              <td>{{ row.source }}</td><td class="mono">{{ cleanupTarget(row) }}</td><td>{{ row.status }}</td>
              <td>{{ formatDate(row.purgeAfter) }}</td>
              <td><button v-if="row.status === 'pending'" class="link" type="button" @click="cancelCleanup(row)">{{ tt('storageGovernance.cancelCleanup', '取消') }}</button></td>
            </tr>
          </tbody>
        </table>
        <p v-else class="muted">{{ tt('storageGovernance.noPendingCleanup', '暂无待清理请求') }}</p>
      </section>

      <button class="btn refresh" type="button" :disabled="loading" @click="load(false, true)">
        <PhArrowsClockwise :size="14" />{{ tt('storageGovernance.refresh', '刷新概览') }}
      </button>
    </template>
  </div>
</template>

<style scoped>
.notice { padding: var(--space-3); border: 1px solid var(--color-warning); border-radius: var(--radius-md); background: var(--color-warning-soft); color: var(--text-primary); margin-bottom: var(--space-4); font-size: var(--fs-small); }
.notice--inline { margin: var(--space-2) 0; }
.notice strong { margin-right: var(--space-2); }
.stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--space-3); margin-bottom: var(--space-4); }
.stat { display: flex; flex-direction: column; gap: 4px; padding: var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); }
.stat__label { color: var(--text-tertiary); font-size: var(--fs-small); }
.stat strong { font-size: 22px; }
.stat__sub { color: var(--text-secondary); font-size: var(--fs-small); }
.grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-4); }
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h3); }
.panel__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); }
.panel__head .panel__title { margin: 0; }
.breakdown { list-style: none; padding: 0; margin: 0; }
.breakdown li { display: grid; grid-template-columns: 1fr auto auto; gap: var(--space-3); padding: 6px 0; border-bottom: 1px dashed var(--border); font-size: var(--fs-small); }
.breakdown strong { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.hint { color: var(--text-tertiary); font-size: var(--fs-small); line-height: 1.5; }
.summary { display: flex; flex-wrap: wrap; gap: var(--space-4); margin: var(--space-3) 0; font-size: var(--fs-small); color: var(--text-secondary); }
.data { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.data th, .data td { text-align: left; padding: 8px; border-bottom: 1px solid var(--border); }
.data th { color: var(--text-tertiary); font-weight: 500; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; word-break: break-all; }
.muted { color: var(--text-tertiary); }
.warn { display: block; color: var(--color-warning); }
.batch-bar { display: flex; align-items: center; gap: var(--space-3); margin: var(--space-2) 0; font-size: var(--fs-small); color: var(--text-secondary); }
.batch-preview { padding: var(--space-3); margin: var(--space-2) 0; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-hover); }
.preview-list { list-style: none; margin: var(--space-2) 0; padding: 0; display: flex; flex-direction: column; gap: 4px; font-size: var(--fs-small); }
.preview-list li { display: grid; grid-template-columns: 1fr auto; gap: var(--space-2); }
.filters { display: flex; align-items: center; gap: var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.num { width: 70px; height: 28px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); }
.btn { display: inline-flex; align-items: center; gap: 4px; height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--small { height: 28px; padding: 0 var(--space-3); font-size: var(--fs-small); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.refresh { margin-top: var(--space-2); }
@media (max-width: 900px) { .stats, .grid2 { grid-template-columns: 1fr; } .panel__head { align-items: flex-start; flex-direction: column; } }
</style>
