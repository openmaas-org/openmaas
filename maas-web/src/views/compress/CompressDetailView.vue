<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * CompressDetailView 压缩任务详情 —— 对照压缩模块 第 3 步
 *
 * 任务信息 + 进度/状态 + 参数（configJson）+ 产物（succeeded，可跳转制品详情）+ 取消。
 * 后端无删除接口、响应无 finishedAt/resourceSpec。
 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhScales, PhWarningCircle } from '@phosphor-icons/vue'
import { ConfirmDialog, DetailTabs, ErrorState, PageHeader, ProgressBar, StatusTag } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { usePolling } from '@/composables/usePolling'
import { useReferenceResolver, type ReferenceKind } from '@/composables/useReferenceResolver'
import { cancelCompressJob, getCompressJob } from '@/api/compress'
import { getCompressionPlanByJob, type CompressionPlanDetail, type CompressionStepRun } from '@/api/compressionPlan'
import { parseCompressConfig, type CompressionJob } from '@/api/types'
import { ApiError } from '@/api/client'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatDate } = useLocale()

const id = computed(() => String(route.params.id))
const job = ref<CompressionJob | null>(null)
const references = useReferenceResolver()
const loading = ref(true)
const failed = ref(false)
const notFound = ref(false)
const cancelVisible = ref(false)
const detailTab = ref('overview')
const plan = ref<CompressionPlanDetail | null>(null)

const detailTabs = [
  { key: 'overview', label: tt('compressDetail.overview', '概览') },
  { key: 'plan', label: tt('compressDetail.planLabel', '执行计划') }
]

const configEntries = computed<Array<{ key: string; value: string }>>(() =>
  Object.entries(parseCompressConfig(job.value?.configJson)).map(([k, v]) => ({
    key: k,
    value: typeof v === 'object' ? JSON.stringify(v) : String(v)
  }))
)

const isQuant = computed(() => job.value?.method === 'awq' || job.value?.method === 'gptq')
const canCancel = computed(() => {
  const s = job.value?.status
  return s === 'pending' || s === 'queued' || s === 'running'
})

function progressStatus(): 'running' | 'succeeded' | 'failed' | 'pending' {
  const s = job.value?.status
  if (s === 'running') return 'running'
  if (s === 'succeeded') return 'succeeded'
  if (s === 'failed') return 'failed'
  return 'pending'
}

async function load(silent = false): Promise<void> {
  if (!silent) {
    loading.value = true
    failed.value = false
    notFound.value = false
  }
  try {
    const j = await getCompressJob(id.value)
    job.value = j
    // 名称异步回填，详情主体不等待资源跨服务查询。
    references.enqueue([
      ...(j.sourceArtifactId ? [{ kind: 'artifact' as ReferenceKind, id: j.sourceArtifactId }] : []),
      ...(j.sourceModelId ? [{ kind: 'model' as ReferenceKind, id: j.sourceModelId }] : []),
      ...(j.calibrationDatasetId ? [{ kind: 'dataset' as ReferenceKind, id: j.calibrationDatasetId }] : []),
      ...(j.outputArtifactId ? [{ kind: 'artifact' as ReferenceKind, id: j.outputArtifactId }] : [])
    ])
    getCompressionPlanByJob(j.id).then((p) => { plan.value = p }).catch(() => { plan.value = null })
  } catch (e) {
    if (silent) {
      if (import.meta.env.DEV) console.warn('[Polling] fetch failed:', e)
    } else if (e instanceof ApiError && e.code === 404) {
      notFound.value = true
    } else {
      failed.value = true
      toast.error((e as Error).message)
    }
  } finally {
    if (!silent) loading.value = false
    polling.sync()
  }
}

/** 任务处于过渡态（需轮询）。 */
const isTransitioning = computed(() => {
  const s = job.value?.status
  return s === 'pending' || s === 'queued' || s === 'running'
})

/** 3s 轮询：过渡态启动，终态停止，离开页面清理。 */
const polling = usePolling(
  () => load(true),
  () => isTransitioning.value,
  3000
)

/** 步骤执行状态。 */
function stepRunFor(stepId: string): CompressionStepRun | undefined {
  return plan.value?.stepRuns.find((run) => run.stepId === stepId)
}

/** 步骤执行状态文案。 */
function stepStatusText(status?: string): string {
  const labels: Record<string, string> = {
    pending: tt('compressDetail.plan.pending', '等待'),
    queued: tt('compressDetail.plan.queued', '排队'),
    running: tt('compressDetail.plan.running', '执行中'),
    succeeded: tt('compressDetail.plan.succeeded', '成功'),
    failed: tt('compressDetail.plan.failed', '失败'),
    skipped: tt('compressDetail.plan.skipped', '跳过'),
    cancelled: tt('compressDetail.plan.cancelled', '已取消')
  }
  return labels[status || ''] || status || '—'
}

/** 步骤产物 artifact ID。 */
function stepArtifactId(run?: CompressionStepRun): string {
  const value = run?.outputs?.artifact_id
  return value == null ? '' : String(value)
}

async function doCancel(): Promise<void> {
  if (!job.value) return
  try {
    await cancelCompressJob(job.value.id)
    toast.success(tt('compressDetail.cancelSuccess', '已取消'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    cancelVisible.value = false
  }
}

/** 资源名仍解析时显示短 ID；名称回填后自动替换。 */
function refName(kind: ReferenceKind, id?: string): string {
  if (!id) return '—'
  const name = references.get(kind, id)?.name
  if (name) return name
  return id.length > 14 ? `#${id.slice(0, 6)}…${id.slice(-4)}` : `#${id}`
}

/** 资源详情链接。 */
function refRoute(kind: ReferenceKind, id: string): string {
  if (kind === 'dataset') return `/datasets/${id}`
  if (kind === 'model') return `/base-models/${id}`
  return `/artifacts/${id}`
}

onMounted(load)
</script>

<template>
  <div>
    <PageHeader :title="job?.name || tt('compressDetail.title', '压缩任务详情')" :subtitle="tt('compress.subtitle', '量化/剪枝/蒸馏生成压缩制品')">
      <template #actions>
        <StatusTag v-if="job" :status="job.status" type="compress" />
        <button class="btn" type="button" @click="router.push('/compress')">
          <PhArrowLeft :size="15" /> {{ tt('compressDetail.backToList', '返回列表') }}
        </button>
      </template>
    </PageHeader>

    <ErrorState v-if="notFound" :message="tt('compressDetail.notFound', '压缩任务不存在')" @retry="() => router.push('/compress')" />
    <ErrorState v-else-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => load()" />

    <template v-else-if="loading">
      <div class="panel skeleton" />
      <div class="panel skeleton" />
      <div class="panel skeleton" />
    </template>

    <template v-else-if="job">
      <DetailTabs v-model="detailTab" :tabs="detailTabs" />

      <template v-if="detailTab === 'overview'">
      <!-- 任务信息 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('compressDetail.taskInfo', '任务信息') }}</h3>
        <dl class="kv">
          <div><dt>{{ tt('compressDetail.method', '压缩方法') }}</dt><dd>{{ job.method ? tt(`compressMethod.${job.method}`, job.method) : '—' }}</dd></div>
          <div><dt>{{ tt('compressDetail.targetQuant', '目标量化精度') }}</dt><dd>{{ isQuant && job.targetQuant ? tt(`targetQuant.${job.targetQuant}`, job.targetQuant) : tt('compressDetail.notApplicable', '不适用') }}</dd></div>
          <div><dt>{{ tt('compressDetail.sourceArtifact', '源制品') }}</dt><dd>
            <router-link v-if="job.sourceArtifactId" :to="refRoute('artifact', job.sourceArtifactId)" :title="`#${job.sourceArtifactId}`">{{ refName('artifact', job.sourceArtifactId) }}</router-link>
            <span v-else>{{ tt('compressDetail.notApplicable', '不适用') }}</span>
          </dd></div>
          <div><dt>{{ tt('compressDetail.sourceModelId', '源模型 ID') }}</dt><dd>
            <router-link v-if="job.sourceModelId" :to="refRoute('model', job.sourceModelId)" :title="`#${job.sourceModelId}`">{{ refName('model', job.sourceModelId) }}</router-link>
            <span v-else>{{ tt('compressDetail.notApplicable', '不适用') }}</span>
          </dd></div>
          <div><dt>{{ tt('compressDetail.calibrationDataset', '校准集') }}</dt><dd>
            <router-link v-if="job.calibrationDatasetId" :to="refRoute('dataset', job.calibrationDatasetId)" :title="`#${job.calibrationDatasetId}`">{{ refName('dataset', job.calibrationDatasetId) }}</router-link>
            <span v-else>{{ tt('compressDetail.noCalibration', '不使用') }}</span>
          </dd></div>
          <div><dt>{{ tt('compressDetail.createdAt', '创建时间') }}</dt><dd>{{ formatDate(job.createdAt) }}</dd></div>
        </dl>
      </section>

      <!-- 进度与状态 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('compressDetail.progressAndStatus', '进度与状态') }}</h3>
        <div class="progress-row">
          <ProgressBar :value="job.progress" :status="progressStatus()" :height="10" />
        </div>
        <dl class="kv">
          <div><dt>{{ tt('compressDetail.currentStatus', '当前状态') }}</dt><dd>{{ tt(`compressStatus.${job.status}`, job.status) }}</dd></div>
        </dl>
      </section>

      <!-- 错误信息 -->
      <section v-if="job.status === 'failed'" class="panel panel--danger">
        <h3 class="panel__title panel__title--danger">
          <PhWarningCircle :size="18" /> {{ tt('compressDetail.errorInfo', '错误信息') }}
        </h3>
        <p class="error-text">{{ job.errorMessage || tt('compressDetail.unknownError', '未知错误') }}</p>
      </section>

      <!-- 参数 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('compressDetail.advancedParams', '高级参数') }}</h3>
        <ul v-if="configEntries.length" class="params">
          <li v-for="e in configEntries" :key="e.key">
            <span class="params__key">{{ e.key }}</span>
            <span class="params__value">{{ e.value }}</span>
          </li>
        </ul>
        <p v-else class="muted">{{ tt('compressDetail.noParams', '无额外参数') }}</p>
      </section>

      <!-- 产物 -->
      <section v-if="job.status === 'succeeded' && job.outputArtifactId" class="panel">
        <h3 class="panel__title">{{ tt('compressDetail.outputArtifact', '产物') }}</h3>
        <div class="output">
          <span class="output__id">{{ refName('artifact', job.outputArtifactId) }}</span>
          <router-link class="btn" :to="`/artifacts/${job.outputArtifactId}`">
            {{ tt('compressDetail.viewArtifact', '查看制品详情') }}
          </router-link>
          <router-link class="btn" :to="`/compress/quality?artifactId=${job.outputArtifactId}`">
            <PhScales :size="15" /> {{ tt('compressQuality.entry', '质量与门禁') }}
          </router-link>
        </div>
      </section>

      <!-- 操作 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('common.actions', '操作') }}</h3>
        <div class="actions">
          <button v-if="canCancel" class="btn btn--warning" type="button" @click="cancelVisible = true">
            {{ tt('compressDetail.cancelTask', '取消任务') }}
          </button>
          <span v-if="!canCancel" class="muted">{{ tt('compressDetail.noActions', '当前状态无可执行操作') }}</span>
        </div>
      </section>
      </template>

      <template v-else>
        <section class="panel">
          <h3 class="panel__title">{{ tt('compressDetail.planLabel', '执行计划') }}</h3>
          <p v-if="!plan" class="muted">{{ tt('compressDetail.noPlan', '该任务创建于执行计划功能上线前，暂无 plan 记录。') }}</p>
          <template v-else>
            <div class="plan-meta">
              <span class="plan-chip">{{ plan.plan.status }}</span>
              <span class="plan-chip">{{ plan.plan.templateId || 'plan' }}</span>
              <span v-if="plan.plan.planHash" class="mono">hash: {{ plan.plan.planHash.slice(0, 12) }}…</span>
            </div>
            <div class="plan-flow">
              <div v-for="step in plan.steps" :key="step.id" class="plan-node"
                :class="`is-${stepRunFor(step.id)?.status || 'pending'}`">
                <span class="plan-node__type">{{ step.stepType }}</span>
                <strong>{{ step.displayName || step.stepKey }}</strong>
                <span class="plan-node__sub">{{ step.subtype || '—' }}</span>
                <span class="plan-node__status">{{ stepStatusText(stepRunFor(step.id)?.status) }}</span>
              </div>
            </div>
            <dl class="kv plan-kv">
              <div><dt>{{ tt('compressDetail.runStatus', '运行状态') }}</dt><dd>{{ plan.run?.status || '—' }}</dd></div>
              <div><dt>{{ tt('compressDetail.progress', '进度') }}</dt><dd>{{ plan.stepRuns[0]?.progress ?? 0 }}%</dd></div>
              <div v-if="plan.stepRuns[0]?.errorMessage"><dt>{{ tt('compressDetail.errorInfo', '错误') }}</dt><dd>{{ plan.stepRuns[0].errorMessage }}</dd></div>
              <div v-if="stepArtifactId(plan.stepRuns[0])">
                <dt>{{ tt('compressDetail.outputArtifact', '产物') }}</dt>
                <dd><router-link :to="`/artifacts/${stepArtifactId(plan.stepRuns[0])}`">{{ stepArtifactId(plan.stepRuns[0]) }}</router-link></dd>
              </div>
            </dl>
          </template>
        </section>
      </template>
    </template>

    <ConfirmDialog
      v-model:visible="cancelVisible"
      :title="tt('compressDetail.cancelTask', '取消任务')"
      :message="tt('compressDetail.cancelConfirm', '确定取消压缩任务「{name}」？', { name: job?.name || '' })"
      :danger="true"
      @confirm="doCancel"
    />
  </div>
</template>

<style scoped>
.panel {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
  margin-bottom: var(--space-4);
}
.panel--danger {
  border-color: var(--color-danger);
}
.panel__title {
  margin: 0 0 var(--space-3);
  font-size: var(--fs-h3);
}
.panel__title--danger {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-danger);
}
.skeleton {
  height: 120px;
  background: var(--bg-hover);
}
.kv {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-2) var(--space-5);
  margin: 0;
}
.kv div {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  border-bottom: 1px dashed var(--border);
  padding-bottom: var(--space-1);
}
.kv dt {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.kv dd {
  margin: 0;
  color: var(--text-primary);
}
.progress-row {
  margin-bottom: var(--space-4);
}
.error-text {
  margin: 0;
  color: var(--color-danger);
}
.params {
  list-style: none;
  margin: 0;
  padding: 0;
}
.params li {
  display: flex;
  justify-content: space-between;
  padding: var(--space-2) 0;
  border-bottom: 1px dashed var(--border);
}
.params__key {
  color: var(--text-tertiary);
}
.params__value {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--text-primary);
}
.output {
  display: flex;
  align-items: center;
  gap: var(--space-4);
}
.output__id {
  color: var(--text-primary);
}
.actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}
.muted {
  color: var(--text-tertiary);
}
.btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  cursor: pointer;
  text-decoration: none;
}
.btn--warning {
  background: var(--color-warning);
  border-color: var(--color-warning);
  color: var(--color-text-inverse);
}
.plan-meta { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); margin-bottom: var(--space-4); }
.plan-chip { display: inline-flex; height: 24px; align-items: center; padding: 0 var(--space-2); border-radius: var(--radius-sm); background: var(--bg-hover); color: var(--text-secondary); font-size: var(--fs-small); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); color: var(--text-tertiary); }
.plan-flow { display: flex; align-items: stretch; gap: var(--space-3); overflow-x: auto; padding: var(--space-2) 0 var(--space-4); }
.plan-node { display: flex; flex-direction: column; gap: 4px; min-width: 220px; padding: var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); }
.plan-node.is-running, .plan-node.is-queued { border-color: var(--color-primary); }
.plan-node.is-succeeded { border-color: var(--color-success); }
.plan-node.is-failed { border-color: var(--color-danger); }
.plan-node__type { color: var(--text-tertiary); font-size: var(--fs-caption); letter-spacing: 0.08em; }
.plan-node__sub { color: var(--text-secondary); font-size: var(--fs-small); }
.plan-node__status { margin-top: var(--space-2); color: var(--text-tertiary); font-size: var(--fs-small); }
.plan-node.is-succeeded .plan-node__status { color: var(--color-success); }
.plan-node.is-failed .plan-node__status { color: var(--color-danger); }
.plan-kv { margin-top: var(--space-2); }
</style>
