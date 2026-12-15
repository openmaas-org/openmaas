<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 压缩质量中心：G0 阻断项、公开金标、证据矩阵与 Judge 报告（只读）。
 */
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { PhArrowClockwise, PhDownloadSimple, PhScales } from '@phosphor-icons/vue'
import { DetailTabs, EmptyState, ErrorState, Modal, PageHeader, StatCard } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { useQueryState } from '@/composables/useQueryState'
import { listArtifacts } from '@/api/artifacts'
import {
  getCompressQualityOverview,
  listCompressQualityReports
} from '@/api/compressQuality'
import type {
  GoldenPayload,
  JudgePayload,
  QualityGateItem,
  QualityMetric,
  QualityOverview,
  QualityReport
} from '@/api/compressQuality'
import { cachedLookup } from '@/utils/lookupCache'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const toast = useToast()
const { formatDate } = useLocale()

const tab = ref('overview')
const profile = ref('')
const artifactId = ref('')
const overview = ref<QualityOverview | null>(null)
const allReports = ref<QualityReport[]>([])
const artifactNames = ref<Record<string, string>>({})
const selectedGoldenId = ref('')
const loading = ref(false)
const failed = ref(false)
const judgeVisible = ref(false)
const gateDetail = ref<QualityGateItem | null>(null)

const tabs = [
  { key: 'overview', label: tt('compressQuality.overview', '总览') },
  { key: 'golden', label: tt('compressQuality.golden', '金标评估') },
  { key: 'evidence', label: tt('compressQuality.evidence', '证据与门禁') }
]

const { sync: syncQuery } = useQueryState(
  { tab, profile, artifactId },
  { tab: 'overview', profile: '', artifactId: '' }
)

const profiles = computed(() => {
  const set = new Set<string>()
  if (overview.value?.profileRef) set.add(overview.value.profileRef)
  for (const report of allReports.value) {
    if (report.profileRef) set.add(report.profileRef)
  }
  return [...set].sort()
})

const gateItems = computed<QualityGateItem[]>(() => {
  const priority: Record<string, number> = {
    blocked: 0, deferred: 1, conditional: 2, in_progress: 3, not_started: 4, done: 5, accepted: 5
  }
  return [...(overview.value?.gate?.payload?.gate_items ?? [])].sort(
    (a, b) => (priority[a.status] ?? 9) - (priority[b.status] ?? 9))
})
const judge = computed<JudgePayload | null>(() => overview.value?.judge?.payload ?? null)
const goldenReports = computed(() => overview.value?.golden ?? [])
const selectedGolden = computed<QualityReport<GoldenPayload> | null>(() => {
  if (!goldenReports.value.length) return null
  return goldenReports.value.find((r) => r.id === selectedGoldenId.value) || goldenReports.value[0]
})
const selectedGoldenPayload = computed<GoldenPayload | null>(
  () => selectedGolden.value?.payload ?? null
)

const required = computed(() => gateItems.value.filter((i) => i.required))
const passed = computed(() => required.value.filter((i) => i.status === 'done' || i.status === 'accepted').length)
const conditional = computed(() => required.value.filter((i) => i.status === 'conditional').length)
const blocked = computed(() => required.value.filter((i) => ['blocked', 'deferred'].includes(i.status)).length)
const risks = computed(() => gateItems.value.filter((i) =>
  ['blocked', 'deferred', 'conditional'].includes(i.status)))
const freshness = computed(() => {
  const values = [...allReports.value, overview.value?.gate, overview.value?.judge]
    .filter((r): r is QualityReport => !!r?.importedAt)
    .map((r) => new Date(r.importedAt as string).getTime())
  if (!values.length) return ''
  const max = Math.max(...values)
  return formatDate(new Date(max).toISOString())
})

/** 加载总览与报告。 */
async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const [data, reports] = await Promise.all([
      getCompressQualityOverview(profile.value || undefined),
      listCompressQualityReports({ limit: 200 })
    ])
    overview.value = data
    allReports.value = reports
    const resolvedProfile = data.profileRef || data.gate?.profileRef || reports[0]?.profileRef
    if (!profile.value && resolvedProfile) {
      profile.value = resolvedProfile
    }
    const match = artifactId.value
      ? data.golden.find((r) => String(r.scopeId) === artifactId.value)
      : null
    if (match) selectedGoldenId.value = match.id
    else if (data.golden.length && !data.golden.some((r) => r.id === selectedGoldenId.value)) {
      selectedGoldenId.value = data.golden[0].id
    }
  } catch (e) {
    failed.value = true
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 切换 profile。 */
function onProfileChange(): void {
  selectedGoldenId.value = ''
  syncQuery()
  void load()
}

/** 切换 tab 并同步 URL。 */
function onTabChange(value: string): void {
  tab.value = value
  syncQuery()
}

/** 打开 gate 详情。 */
function openGate(item: QualityGateItem): void {
  gateDetail.value = item
}

/** 加载制品名称。 */
async function loadArtifacts(): Promise<void> {
  try {
    const page = await cachedLookup('options:artifacts:quality', 60_000, () =>
      listArtifacts({ page: 1, size: 200 }))
    artifactNames.value = Object.fromEntries(page.items.map((a) => [String(a.id), a.name]))
  } catch {
    /* 名称加载失败不影响报告 */
  }
}

/** 制品展示名。 */
function artifactLabel(id?: string): string {
  if (!id) return '—'
  return artifactNames.value[id] || id
}

/** 百分比。 */
function pct(value?: number): string {
  return value == null ? '—' : `${(value * 100).toFixed(2)}%`
}

/** diff → pp。 */
function diffPp(value?: number): string {
  if (value == null) return '—'
  const pp = value * 100
  return `${pp > 0 ? '+' : ''}${pp.toFixed(2)}pp`
}

/** CI。 */
function ciText(metric: QualityMetric): string {
  if (metric.ci_low == null || metric.ci_high == null) return '—'
  return `${(metric.ci_low * 100).toFixed(2)}% ~ ${(metric.ci_high * 100).toFixed(2)}%`
}

/** verdict 文案。 */
function verdictText(value?: string): string {
  if (value === 'pass') return tt('compressQuality.pass', '通过')
  if (value === 'fail') return tt('compressQuality.fail', '失败')
  return value || '—'
}

/** gate 状态文案。 */
function gateStatusText(value: string): string {
  const labels: Record<string, string> = {
    done: tt('compressQuality.gate.done', '已完成'),
    accepted: tt('compressQuality.gate.accepted', '已接受'),
    conditional: tt('compressQuality.gate.conditional', '条件通过'),
    deferred: tt('compressQuality.gate.deferred', '暂缓'),
    blocked: tt('compressQuality.gate.blocked', '受阻'),
    in_progress: tt('compressQuality.gate.inProgress', '执行中'),
    not_started: tt('compressQuality.gate.notStarted', '未开始')
  }
  return labels[value] || value
}

/** 下载文本文件。 */
function download(name: string, content: string, type = 'text/plain;charset=utf-8'): void {
  const blob = new Blob([content], { type })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = name
  a.click()
  URL.revokeObjectURL(url)
}

/** 导出 gate Markdown。 */
function exportGate(): void {
  const lines = ['| 检查项 | 状态 | Owner | 条件 | 证据 |', '|---|---|---|---|---|']
  for (const item of gateItems.value) {
    lines.push(`| ${item.title} | ${gateStatusText(item.status)} | ${item.owner_role || '—'} | ${(item.conditions || []).join('；') || '—'} | ${item.evidence?.[0]?.summary || '—'} |`)
  }
  download('compress-quality-gate.md', lines.join('\n'), 'text/markdown;charset=utf-8')
}

/** 导出金标 CSV。 */
function exportGolden(): void {
  const payload = selectedGoldenPayload.value
  if (!payload) return
  const lines = ['benchmark,n,baseline,candidate,diff,ci_low,ci_high,p01,p10,p_d,margin,verdict']
  for (const m of payload.metrics) {
    lines.push([m.benchmark_key, m.n, m.baseline, m.candidate, m.diff, m.ci_low,
      m.ci_high, m.p01, m.p10, m.p_d, m.margin, m.verdict].map((v) => v ?? '').join(','))
  }
  download('compress-quality-golden.csv', lines.join('\n'), 'text/csv;charset=utf-8')
}

onMounted(() => {
  const queryArtifact = route.query.artifactId
  if (queryArtifact) artifactId.value = String(queryArtifact)
  const queryTab = route.query.tab
  if (queryTab) tab.value = String(queryTab)
  void load()
  void loadArtifacts()
})
</script>

<template>
  <div>
    <PageHeader
      :title="tt('compressQuality.title', '压缩质量中心')"
      :subtitle="tt('compressQuality.subtitle', 'G0 阻断项、公开金标、证据与 Judge 校准（只读快照）')"
    >
      <template #actions>
        <label class="profile-select">
          <span>{{ tt('compressQuality.profile', '门禁 profile') }}</span>
          <select v-model="profile" class="select" @change="onProfileChange">
            <option v-for="p in profiles" :key="p" :value="p">{{ p }}</option>
          </select>
        </label>
        <button class="btn" type="button" :disabled="loading" @click="load">
          <PhArrowClockwise :size="15" :class="{ 'is-spinning': loading }" />
          {{ tt('common.refresh', '刷新') }}
        </button>
      </template>
    </PageHeader>

    <div class="meta-bar">
      <span>{{ tt('compressQuality.freshness', '数据导入') }}：{{ freshness || '—' }}</span>
      <span v-if="overview?.gate?.checksum" class="mono">checksum: {{ overview.gate.checksum.slice(0, 12) }}…</span>
      <span v-if="overview?.gate?.sourceUri">{{ overview.gate.sourceUri }}</span>
    </div>

    <DetailTabs :tabs="tabs" :model-value="tab" @update:model-value="onTabChange" />

    <ErrorState v-if="failed" :message="tt('common.loadFailed', '数据加载失败')" @retry="load" />
    <div v-else-if="loading && !overview" class="panel">{{ tt('common.loading', '加载中...') }}</div>

    <template v-else>
      <!-- 总览 -->
      <template v-if="tab === 'overview'">
        <section class="stats">
          <StatCard :label="tt('compressQuality.requiredPassed', '必选通过')" :value="`${passed}/${required.length}`" :icon="PhScales" />
          <StatCard :label="tt('compressQuality.conditional', '条件通过')" :value="conditional" />
          <StatCard :label="tt('compressQuality.blocked', '阻断/暂缓')" :value="blocked" :over="blocked > 0" />
          <StatCard :label="tt('compressQuality.judgeSamples', 'Judge 有效样本')" :value="judge?.valid ?? '—'"
            :sub="judge?.mcnemar_n ? `McNemar n=${judge.mcnemar_n}` : ''" />
        </section>

        <section class="panel">
          <header class="panel__head">
            <h2>{{ tt('compressQuality.blockers', 'G0 阻断项') }}</h2>
            <button class="btn btn--sm" type="button" @click="judgeVisible = true">
              {{ tt('compressQuality.viewJudge', 'Judge 校准报告') }}
            </button>
          </header>
          <table class="q-table">
            <thead><tr>
              <th>{{ tt('compressQuality.item', '检查项') }}</th>
              <th>{{ tt('compressQuality.category', '类别') }}</th>
              <th>{{ tt('compressQuality.owner', 'Owner') }}</th>
              <th>{{ tt('common.status', '状态') }}</th>
              <th>{{ tt('compressQuality.conditions', '条件') }}</th>
            </tr></thead>
            <tbody>
              <tr v-for="item in gateItems" :key="item.code" class="q-row" @click="openGate(item)">
                <td><strong>{{ item.title }}</strong><div class="mono muted">{{ item.legacy_code || item.code }}</div></td>
                <td>{{ item.category }}</td>
                <td>{{ item.owner_role || '—' }}</td>
                <td><span class="gate-status" :class="`is-${item.status}`">{{ gateStatusText(item.status) }}</span></td>
                <td>{{ (item.conditions || []).join('；') || '—' }}</td>
              </tr>
            </tbody>
          </table>
        </section>

        <section v-if="risks.length" class="panel risk-panel">
          <h2>{{ tt('compressQuality.risks', '风险提示') }}</h2>
          <ul>
            <li v-for="item in risks" :key="item.code">
              <strong>{{ item.title }}</strong>：{{ (item.conditions || []).join('；') || gateStatusText(item.status) }}
            </li>
          </ul>
        </section>
      </template>

      <!-- 金标 -->
      <template v-else-if="tab === 'golden'">
        <section v-if="!goldenReports.length" class="panel">
          <EmptyState :title="tt('compressQuality.noGolden', '暂无金标报告')"
            :description="tt('compressQuality.noGoldenDesc', '请先导入 quality_report 快照')" />
        </section>
        <template v-else>
          <div class="toolbar">
            <label class="inline-field">
              <span>{{ tt('compressQuality.artifact', '制品') }}</span>
              <select v-model="selectedGoldenId" class="select">
                <option v-for="r in goldenReports" :key="r.id" :value="r.id">
                  {{ artifactLabel(r.payload.artifact_id) }} · {{ r.payload.quantization || r.profileRef }}
                </option>
              </select>
            </label>
            <span v-if="selectedGoldenPayload?.calibration" class="muted">{{ selectedGoldenPayload.calibration }}</span>
            <span v-if="selectedGolden?.evalSetId" class="muted mono">
              eval-set {{ selectedGolden.evalSetId }} · {{ selectedGolden.goldenReleaseVersion || '—' }}
            </span>
            <span v-else-if="selectedGolden?.legacyUnlinked" class="muted">
              {{ tt('compressQuality.legacyUnlinked', '历史报告未绑定数据资产') }}
            </span>
            <button class="btn btn--sm" type="button" @click="exportGolden">
              <PhDownloadSimple :size="14" /> CSV
            </button>
          </div>

          <section class="panel">
            <header class="panel__head">
              <h2>{{ artifactLabel(selectedGoldenPayload?.artifact_id) }}</h2>
              <span class="gate-status is-done">{{ selectedGoldenPayload?.profile_ref }}</span>
            </header>
            <table class="q-table metrics-table">
              <thead><tr>
                <th>Benchmark</th><th>n</th><th>base</th><th>candidate</th><th>diff</th>
                <th>95% CI</th><th>p01/p10</th><th>margin</th><th>{{ tt('compressQuality.verdict', '结论') }}</th>
              </tr></thead>
              <tbody>
                <tr v-for="m in selectedGoldenPayload?.metrics || []" :key="m.benchmark_key">
                  <td><strong>{{ m.benchmark_key }}</strong></td>
                  <td>{{ m.n ?? '—' }}</td>
                  <td>{{ pct(m.baseline) }}</td>
                  <td>{{ pct(m.candidate) }}</td>
                  <td>{{ diffPp(m.diff) }}</td>
                  <td>{{ ciText(m) }}</td>
                  <td>{{ m.p01 ?? '—' }}/{{ m.p10 ?? '—' }}</td>
                  <td>{{ m.margin == null ? '—' : pct(m.margin) }}</td>
                  <td><span class="gate-status" :class="m.verdict === 'pass' ? 'is-done' : 'is-blocked'">{{ verdictText(m.verdict) }}</span></td>
                </tr>
              </tbody>
            </table>
            <p v-if="selectedGoldenPayload?.conclusion" class="conclusion">{{ selectedGoldenPayload.conclusion }}</p>
          </section>
        </template>
      </template>

      <!-- 证据 -->
      <template v-else>
        <div class="toolbar">
          <button class="btn btn--sm" type="button" @click="exportGate">
            <PhDownloadSimple :size="14" /> Markdown
          </button>
          <span class="muted">{{ tt('compressQuality.evidenceHint', '证据来自导入快照；源文件仍是事实源。') }}</span>
        </div>
        <section class="panel">
          <table class="q-table">
            <thead><tr>
              <th>{{ tt('compressQuality.item', '检查项') }}</th>
              <th>{{ tt('common.status', '状态') }}</th>
              <th>{{ tt('compressQuality.owner', 'Owner') }}</th>
              <th>{{ tt('compressQuality.evidence', '证据') }}</th>
              <th>{{ tt('compressQuality.importedAt', '导入时间') }}</th>
            </tr></thead>
            <tbody>
              <tr v-for="item in gateItems" :key="item.code" class="q-row" @click="openGate(item)">
                <td><strong>{{ item.title }}</strong><div class="mono muted">{{ item.code }}</div></td>
                <td><span class="gate-status" :class="`is-${item.status}`">{{ gateStatusText(item.status) }}</span></td>
                <td>{{ item.owner_role || '—' }}</td>
                <td>{{ item.evidence?.[0]?.summary || '—' }}</td>
                <td>{{ overview?.gate?.importedAt ? formatDate(overview.gate.importedAt) : '—' }}</td>
              </tr>
            </tbody>
          </table>
        </section>
      </template>
    </template>

    <!-- Gate 详情 -->
    <Modal :visible="!!gateDetail" :title="gateDetail?.title || ''" size="md" @close="gateDetail = null">
      <dl v-if="gateDetail" class="kv">
        <div><dt>code</dt><dd class="mono">{{ gateDetail.code }}</dd></div>
        <div><dt>legacy</dt><dd class="mono">{{ gateDetail.legacy_code || '—' }}</dd></div>
        <div><dt>{{ tt('compressQuality.category', '类别') }}</dt><dd>{{ gateDetail.category }}</dd></div>
        <div><dt>{{ tt('compressQuality.owner', 'Owner') }}</dt><dd>{{ gateDetail.owner_role || '—' }}</dd></div>
        <div><dt>{{ tt('common.status', '状态') }}</dt><dd>{{ gateStatusText(gateDetail.status) }}</dd></div>
        <div><dt>{{ tt('compressQuality.conditions', '条件') }}</dt><dd>{{ (gateDetail.conditions || []).join('；') || '—' }}</dd></div>
        <div><dt>{{ tt('compressQuality.evidence', '证据') }}</dt><dd>{{ gateDetail.evidence?.[0]?.summary || '—' }}</dd></div>
      </dl>
    </Modal>

    <!-- Judge 报告 -->
    <Modal :visible="judgeVisible" :title="tt('compressQuality.judgeReport', 'Judge 校准报告')" size="lg"
      @close="judgeVisible = false">
      <template v-if="judge">
        <section class="judge-summary">
          <div><span>{{ tt('compressQuality.validSamples', '有效样本') }}</span><strong>{{ judge.valid ?? '—' }}</strong></div>
          <div><span>{{ tt('compressQuality.requiredN', 'McNemar 所需 n') }}</span><strong>{{ judge.mcnemar_n ?? '—' }}</strong></div>
          <div><span>p_d</span><strong>{{ judge.p_d ?? '—' }}</strong></div>
          <div><span>margin</span><strong>{{ pct(judge.margin) }}</strong></div>
        </section>
        <table class="q-table judge-table">
          <thead><tr><th>Judge</th><th>accuracy</th><th>FAIL recall</th><th>false-pass</th><th>结论</th></tr></thead>
          <tbody>
            <tr v-for="row in judge.judges || []" :key="row.name">
              <td><strong>{{ row.name }}</strong></td>
              <td>{{ row.accuracy ?? '—' }}</td>
              <td>{{ row.fail_recall ?? '—' }}</td>
              <td>{{ row.false_pass ?? '—' }}</td>
              <td><span class="gate-status" :class="row.accepted ? 'is-done' : 'is-blocked'">{{ row.accepted ? 'accepted' : 'rejected' }}</span></td>
            </tr>
          </tbody>
        </table>
        <p class="conclusion">{{ judge.conclusion }}</p>
        <details v-if="judge.threshold_scan" class="raw-block">
          <summary>{{ tt('compressQuality.thresholdScan', '阈值扫描') }}</summary>
          <pre>{{ JSON.stringify(judge.threshold_scan, null, 2) }}</pre>
        </details>
      </template>
      <EmptyState v-else :title="tt('compressQuality.noJudge', '暂无 Judge 报告')" />
    </Modal>
  </div>
</template>

<style scoped>
.meta-bar { display: flex; flex-wrap: wrap; gap: var(--space-3); margin-bottom: var(--space-3); color: var(--text-tertiary); font-size: var(--fs-small); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
.muted { color: var(--text-tertiary); }
.stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--space-3); margin-bottom: var(--space-4); }
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); box-shadow: var(--shadow-sm); margin-bottom: var(--space-4); }
.panel__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-4); }
.panel__head h2 { margin: 0; font-size: var(--fs-h3); }
.toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); margin-bottom: var(--space-3); }
.inline-field { display: inline-flex; align-items: center; gap: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.profile-select { display: inline-flex; align-items: center; gap: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.q-table { width: 100%; border-collapse: collapse; font-size: 13px; }
.q-table th { text-align: left; padding: var(--space-2) var(--space-3); color: var(--text-tertiary); font-weight: var(--fw-medium); border-bottom: 1px solid var(--border); white-space: nowrap; }
.q-table td { padding: var(--space-3); border-bottom: 1px solid var(--border); vertical-align: top; }
.q-table tbody tr:last-child td { border-bottom: none; }
.q-row { cursor: pointer; }
.q-row:hover td { background: var(--bg-hover); }
.gate-status { display: inline-flex; align-items: center; height: 24px; padding: 0 var(--space-2); border-radius: var(--radius-sm); font-size: var(--fs-small); white-space: nowrap; background: var(--bg-hover); color: var(--text-secondary); }
.gate-status.is-done, .gate-status.is-accepted { background: var(--color-success-soft); color: var(--color-success); }
.gate-status.is-conditional, .gate-status.is-in_progress { background: var(--color-warning-soft); color: var(--color-warning); }
.gate-status.is-blocked, .gate-status.is-deferred { background: var(--color-danger-soft); color: var(--color-danger); }
.risk-panel h2 { margin: 0 0 var(--space-3); font-size: var(--fs-h3); }
.risk-panel ul { margin: 0; padding-left: var(--space-5); color: var(--text-secondary); }
.metrics-table td { font-variant-numeric: tabular-nums; }
.conclusion { margin: var(--space-4) 0 0; padding: var(--space-3); border-radius: var(--radius-md); background: var(--bg-hover); color: var(--text-secondary); }
.judge-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--space-3); margin-bottom: var(--space-4); }
.judge-summary div { display: flex; flex-direction: column; gap: 4px; padding: var(--space-3); border-radius: var(--radius-md); background: var(--bg-hover); }
.judge-summary span { color: var(--text-tertiary); font-size: var(--fs-small); }
.judge-summary strong { font-size: var(--fs-h2); }
.judge-table td { font-variant-numeric: tabular-nums; }
.raw-block { margin-top: var(--space-4); }
.raw-block pre { max-height: 260px; overflow: auto; padding: var(--space-3); border-radius: var(--radius-md); background: var(--bg-hover); font-size: var(--fs-mono); }
.kv { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-3) var(--space-5); margin: 0; }
.kv div { display: flex; justify-content: space-between; gap: var(--space-3); border-bottom: 1px dashed var(--border); padding-bottom: var(--space-2); }
.kv dt { color: var(--text-tertiary); font-size: var(--fs-small); }
.kv dd { margin: 0; text-align: right; }
.btn { display: inline-flex; align-items: center; gap: var(--space-1); height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--sm { height: 30px; padding: 0 var(--space-3); font-size: var(--fs-small); }
.btn:disabled { opacity: 0.5; cursor: progress; }
.is-spinning { animation: maas-spin 0.9s linear infinite; }
@keyframes maas-spin { from { transform: rotate(0); } to { transform: rotate(360deg); } }
@media (max-width: 900px) { .stats { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 640px) { .stats, .judge-summary, .kv { grid-template-columns: 1fr; } .panel { overflow-x: auto; } }
</style>
