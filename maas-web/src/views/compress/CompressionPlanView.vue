<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 线性 CompressionPlan 详情：步骤预览、校验/运行/取消、运行状态。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhArrowsClockwise, PhCheckCircle, PhFloppyDisk, PhPlay, PhStop } from '@phosphor-icons/vue'
import { ConfirmDialog, ErrorState, PageHeader } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { usePolling } from '@/composables/usePolling'
import {
  cancelCompressionPlan,
  cloneCompressionPlan,
  deleteCompressionPlan,
  getCompressionPlan,
  listCompressionStepLogs,
  retryCompressionStep,
  runCompressionPlan,
  streamCompressionStepLogs,
  validateCompressionPlan
} from '@/api/compressionPlan'
import type { CompressionPlanDetail, CompressionStepLog, CompressionStepRun } from '@/api/compressionPlan'
import { createCompressionPlanTemplate } from '@/api/compressionPlanTemplates'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const id = computed(() => String(route.params.id))
const plan = ref<CompressionPlanDetail | null>(null)
const loading = ref(true)
const failed = ref(false)
const acting = ref(false)
const cancelVisible = ref(false)
const deleteVisible = ref(false)
const logVisible = ref(false)
const logRun = ref<CompressionStepRun | null>(null)
const logs = ref<CompressionStepLog[]>([])
const logLoading = ref(false)
const logStreaming = ref(false)
const logError = ref('')
let logAbort: AbortController | null = null

const running = computed(() => plan.value?.plan.status === 'running'
  || plan.value?.run?.status === 'running')
const status = computed(() => plan.value?.plan.status || '')
const canValidate = computed(() => status.value === 'draft' || status.value === 'failed')
const canRun = computed(() => ['draft', 'validated', 'failed', 'cancelled'].includes(status.value))
const canCancel = computed(() => running.value)
const canClone = computed(() => !!plan.value && status.value !== 'running')
const canSaveTemplate = computed(() => status.value === 'succeeded')
const canEdit = computed(() => status.value === 'draft')
const canDelete = computed(() => status.value === 'draft')

function stepRunFor(stepId: string): CompressionStepRun | undefined {
  return plan.value?.stepRuns.find((run) => run.stepId === stepId)
}

/** 运行记录对应的步骤键。 */
function stepKeyFor(stepId: string): string {
  return plan.value?.steps.find((step) => step.id === stepId)?.stepKey || stepId
}

/** 评测指标文本。 */
function metricsText(run: CompressionStepRun): string {
  if (!run.metrics) return '—'
  return JSON.stringify(run.metrics)
}

/** 步骤的直接上游。 */
function predecessors(stepId: string): string[] {
  return (plan.value?.edges ?? []).filter((edge) => edge.toStepId === stepId)
    .map((edge) => plan.value?.steps.find((step) => step.id === edge.fromStepId)?.stepKey || edge.fromStepId)
}

/** 步骤依赖文本；无上游时为入口。 */
function dependencies(stepId: string): string {
  const values = predecessors(stepId)
  return values.length ? values.join(', ') : tt('compressPlan.entry', '入口')
}

function statusText(status?: string): string {
  const labels: Record<string, string> = {
    draft: tt('compressPlan.status.draft', '草稿'),
    validated: tt('compressPlan.status.validated', '已校验'),
    running: tt('compressPlan.status.running', '执行中'),
    succeeded: tt('compressPlan.status.succeeded', '成功'),
    failed: tt('compressPlan.status.failed', '失败'),
    cancelled: tt('compressPlan.status.cancelled', '已取消'),
    pending: tt('compressPlan.status.pending', '等待'),
    queued: tt('compressPlan.status.queued', '排队'),
    skipped: tt('compressPlan.status.skipped', '跳过')
  }
  return labels[status || ''] || status || '—'
}

function artifactId(run?: CompressionStepRun): string {
  const value = run?.outputs?.artifact_id
  return value == null ? '' : String(value)
}

async function load(silent = false): Promise<void> {
  if (!silent) {
    loading.value = true
    failed.value = false
  }
  try {
    plan.value = await getCompressionPlan(id.value)
  } catch (e) {
    if (!silent) {
      failed.value = true
      toast.error((e as Error).message)
    }
  } finally {
    if (!silent) loading.value = false
    polling.sync()
  }
}

const polling = usePolling(() => load(true), () => running.value, 3000)

async function doValidate(): Promise<void> {
  acting.value = true
  try {
    plan.value = await validateCompressionPlan(id.value)
    toast.success(tt('compressPlan.validated', '方案校验通过'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    acting.value = false
  }
}

async function doRun(): Promise<void> {
  acting.value = true
  try {
    plan.value = await runCompressionPlan(id.value)
    toast.success(tt('compressPlan.started', '方案已启动'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    acting.value = false
  }
}

async function doClone(): Promise<void> {
  if (!plan.value) return
  const name = window.prompt(tt('compressPlan.cloneName', '新方案名称'), `${plan.value.plan.name}-copy`)
  if (!name?.trim()) return
  acting.value = true
  try {
    const cloned = await cloneCompressionPlan(id.value, { name: name.trim() })
    toast.success(tt('compressPlan.cloned', '方案已复制'))
    void router.push(`/compress/plans/${cloned.plan.id}/edit`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    acting.value = false
  }
}

/** 将当前方案另存为租户模板草稿。 */
async function doSaveAsTemplate(): Promise<void> {
  if (!plan.value) return
  const name = window.prompt(tt('compressTemplate.saveName', '模板名称'), plan.value.plan.name)
  if (!name?.trim()) return
  const code = window.prompt(tt('compressTemplate.saveCode', '模板编码（字母/数字/-/_）'),
    `custom-${Date.now().toString(36)}`)
  if (!code?.trim()) return
  const keyById = new Map(plan.value.steps.map((step) => [step.id, step.stepKey]))
  acting.value = true
  try {
    await createCompressionPlanTemplate({
      code: code.trim(),
      name: name.trim(),
      description: tt('compressTemplate.savedFrom', '由方案复制'),
      steps: plan.value.steps.map((step) => ({
        stepKey: step.stepKey,
        stepType: step.stepType,
        subtype: step.subtype,
        displayName: step.displayName,
        params: step.params
      })),
      edges: (plan.value.edges ?? []).map((edge) => ({
        fromStepKey: keyById.get(edge.fromStepId) || edge.fromStepId,
        toStepKey: keyById.get(edge.toStepId) || edge.toStepId,
        condition: edge.condition
      })),
      inputSchema: {
        source: true,
        calibration: plan.value.steps.some((step) =>
          ['prune', 'awq', 'gptq'].includes(step.subtype || ''))
      }
    })
    toast.success(tt('compressTemplate.saved', '已保存为模板草稿'))
    void router.push('/compress/templates')
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    acting.value = false
  }
}

/** 打开步骤日志：先快照，运行中继续 SSE。 */
async function openLogs(run: CompressionStepRun): Promise<void> {
  closeLogs()
  logRun.value = run
  logVisible.value = true
  logLoading.value = true
  logError.value = ''
  try {
    logs.value = await listCompressionStepLogs(id.value, run.id)
  } catch (e) {
    logError.value = (e as Error).message
  } finally {
    logLoading.value = false
  }
  if (!logError.value) void streamLogs()
}

/** 持续的 SSE 消费；窗口关闭后停止。 */
async function streamLogs(): Promise<void> {
  if (!logRun.value) return
  const controller = new AbortController()
  logAbort = controller
  logStreaming.value = true
  while (!controller.signal.aborted) {
    const after = Number(logs.value[logs.value.length - 1]?.id || 0)
    try {
      await streamCompressionStepLogs(id.value, logRun.value.id, after,
        (log) => logs.value.push(log), controller.signal)
    } catch (e) {
      if (controller.signal.aborted) break
      logError.value = (e as Error).message
      break
    }
    if (controller.signal.aborted) break
    await new Promise((resolve) => setTimeout(resolve, 800))
  }
  logStreaming.value = false
}

/** 关闭日志窗口。 */
function closeLogs(): void {
  logAbort?.abort()
  logAbort = null
  logVisible.value = false
  logStreaming.value = false
  logRun.value = null
  logs.value = []
  logError.value = ''
}

async function doDelete(): Promise<void> {
  acting.value = true
  try {
    await deleteCompressionPlan(id.value)
    toast.success(tt('compressPlan.deleted', '方案已删除'))
    void router.push('/compress')
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    acting.value = false
    deleteVisible.value = false
  }
}

async function doRetryStep(run: CompressionStepRun): Promise<void> {
  acting.value = true
  try {
    plan.value = await retryCompressionStep(id.value, run.id)
    toast.success(tt('compressPlan.retried', '步骤已重试'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    acting.value = false
  }
}

async function doCancel(): Promise<void> {
  acting.value = true
  try {
    plan.value = await cancelCompressionPlan(id.value)
    toast.success(tt('compressPlan.cancelled', '方案已取消'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    acting.value = false
    cancelVisible.value = false
  }
}

onMounted(() => load())
onBeforeUnmount(closeLogs)
</script>

<template>
  <div>
    <PageHeader :title="plan?.plan.name || tt('compressPlan.title', '压缩方案')"
      :subtitle="plan?.plan.templateId || tt('compressPlan.subtitle', '线性压缩执行计划')"
      :breadcrumb="[{ label: tt('compress.title', '压缩任务'), to: '/compress' }, { label: plan?.plan.name || '' }]">
      <template #actions>
        <span v-if="plan" class="plan-chip">{{ statusText(plan.plan.status) }}</span>
        <button v-if="plan && canValidate"
          class="btn" type="button" :disabled="acting" @click="doValidate">
          <PhCheckCircle :size="15" /> {{ tt('compressPlan.validate', '校验') }}
        </button>
        <button v-if="plan && canRun"
          class="btn btn--primary" type="button" :disabled="acting" @click="doRun">
          <PhPlay :size="15" /> {{ tt('compressPlan.run', '运行') }}
        </button>
        <button v-if="canCancel" class="btn btn--danger" type="button" :disabled="acting" @click="cancelVisible = true">
          <PhStop :size="15" /> {{ tt('compressPlan.cancel', '取消') }}
        </button>
        <button v-if="canClone" class="btn" type="button" :disabled="acting" @click="doClone">
          {{ tt('compressPlan.clone', '复制为新草稿') }}
        </button>
        <button v-if="canSaveTemplate" class="btn" type="button" :disabled="acting" @click="doSaveAsTemplate">
          <PhFloppyDisk :size="15" /> {{ tt('compressTemplate.save', '另存为模板') }}
        </button>
        <button v-if="canEdit" class="btn" type="button"
          @click="router.push(`/compress/plans/${id}/edit`)">
          {{ tt('compressPlan.edit', '编辑') }}
        </button>
        <button v-if="canDelete" class="btn btn--danger" type="button" :disabled="acting" @click="deleteVisible = true">
          {{ tt('common.delete', '删除') }}
        </button>
        <button class="btn" type="button" :disabled="loading" @click="load()">
          <PhArrowsClockwise :size="15" /> {{ tt('common.refresh', '刷新') }}
        </button>
        <button class="btn" type="button" @click="router.push('/compress')">
          <PhArrowLeft :size="15" /> {{ tt('compressDetail.backToList', '返回列表') }}
        </button>
      </template>
    </PageHeader>

    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="load()" />
    <div v-else-if="loading" class="panel">{{ tt('common.loading', '加载中...') }}</div>

    <template v-else-if="plan">
      <section class="panel">
        <div class="plan-meta">
          <span class="plan-chip">{{ plan.plan.templateId || 'linear' }}</span>
          <span class="mono">hash: {{ plan.plan.planHash?.slice(0, 12) || '—' }}…</span>
          <span class="muted">revision {{ plan.plan.revision ?? 1 }}</span>
          <span class="muted">{{ tt('compressPlan.serialDag', 'DAG 串行执行') }}</span>
        </div>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('compressPlan.steps', '执行步骤') }}</h3>
        <div class="plan-flow">
          <div v-for="step in plan.steps" :key="step.id" class="plan-step">
            <div class="plan-node" :class="`is-${stepRunFor(step.id)?.status || 'pending'}`">
              <span class="plan-node__type">{{ step.stepType }} · {{ step.subtype || '—' }}</span>
              <strong>{{ step.displayName || step.stepKey }}</strong>
              <span class="plan-node__deps">← {{ dependencies(step.id) }}</span>
              <span class="plan-node__status">{{ statusText(stepRunFor(step.id)?.status) }}</span>
              <span v-if="stepRunFor(step.id)?.progress != null" class="plan-node__progress">
                {{ stepRunFor(step.id)?.progress }}%
              </span>
            </div>
          </div>
        </div>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('compressPlan.runs', '运行状态') }}</h3>
        <div class="plan-meta">
          <span class="plan-chip">{{ statusText(plan.run?.status) }}</span>
          <span v-if="plan.run?.startedAt" class="muted">start {{ plan.run.startedAt }}</span>
          <span v-if="plan.run?.finishedAt" class="muted">finish {{ plan.run.finishedAt }}</span>
        </div>
        <table class="q-table">
          <thead><tr>
            <th>{{ tt('compressPlan.step', '步骤') }}</th>
            <th>{{ tt('common.status', '状态') }}</th>
            <th>{{ tt('compressPlan.progress', '进度') }}</th>
            <th>{{ tt('compressPlan.job', 'Job') }}</th>
            <th>{{ tt('compressPlan.output', '产物') }}</th>
            <th>{{ tt('compressPlan.metrics', '指标') }}</th>
            <th>{{ tt('compressPlan.error', '错误') }}</th>
            <th>{{ tt('common.actions', '操作') }}</th>
          </tr></thead>
          <tbody>
            <tr v-for="run in plan.stepRuns" :key="run.id">
              <td class="mono">{{ stepKeyFor(run.stepId) }}</td>
              <td><span class="plan-chip" :class="`is-${run.status}`">{{ statusText(run.status) }}</span></td>
              <td>{{ run.progress ?? 0 }}%</td>
              <td>
                <router-link v-if="run.jobId" :to="`/compress/${run.jobId}`" class="link">{{ run.jobId }}</router-link>
                <span v-else>—</span>
              </td>
              <td>
                <router-link v-if="artifactId(run)" :to="`/artifacts/${artifactId(run)}`" class="link">{{ artifactId(run) }}</router-link>
                <span v-else>—</span>
              </td>
              <td class="mono metrics-cell" :title="metricsText(run)">{{ metricsText(run) }}</td>
              <td class="error-cell">{{ run.errorMessage || '—' }}</td>
              <td>
                <div class="run-actions">
                  <button class="link" type="button" @click="openLogs(run)">{{ tt('compressPlan.logs', '日志') }}</button>
                  <button v-if="run.status === 'failed' || run.status === 'cancelled'"
                    class="link" type="button" :disabled="acting" @click="doRetryStep(run)">
                    {{ tt('compressPlan.retry', '重试') }}
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </section>
    </template>

    <div v-if="logVisible" class="log-overlay" @mousedown.self="closeLogs">
      <section class="log-dialog" role="dialog" aria-modal="true">
        <header class="log-dialog__head">
          <div>
            <strong>{{ tt('compressPlan.logsTitle', '步骤日志') }}</strong>
            <span class="muted mono">{{ logRun ? stepKeyFor(logRun.stepId) : '' }} · {{ logRun?.status }}</span>
          </div>
          <span v-if="logStreaming" class="log-live">{{ tt('compressPlan.live', '实时') }}</span>
          <button class="log-close" type="button" :aria-label="tt('common.close', '关闭')" @click="closeLogs">×</button>
        </header>
        <div v-if="logLoading" class="hint">{{ tt('common.loading', '加载中...') }}</div>
        <pre v-else class="log-body"><code><span v-for="line in logs" :key="line.id" class="log-line"
          :class="`is-${line.level.toLowerCase()}`">{{ line.createdAt || '' }} {{ line.level }} {{ line.message }}</span><span v-if="!logs.length" class="hint">{{ tt('compressPlan.noLogs', '暂无日志') }}</span></code></pre>
        <p v-if="logError" class="log-error">{{ logError }}</p>
      </section>
    </div>

    <ConfirmDialog v-model:visible="deleteVisible"
      :title="tt('common.delete', '删除')"
      :message="tt('compressPlan.deleteConfirm', '确定删除该草稿方案？')"
      danger @confirm="doDelete" />

    <ConfirmDialog v-model:visible="cancelVisible"
      :title="tt('compressPlan.cancel', '取消方案')"
      :message="tt('compressPlan.cancelConfirm', '确定取消当前方案运行？后续步骤会标记为跳过。')"
      danger @confirm="doCancel" />
  </div>
</template>

<style scoped>
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); margin-bottom: var(--space-4); }
.panel__title { margin: 0 0 var(--space-4); font-size: var(--fs-h3); }
.plan-meta { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); }
.plan-chip { display: inline-flex; height: 24px; align-items: center; padding: 0 var(--space-2); border-radius: var(--radius-sm); background: var(--bg-hover); color: var(--text-secondary); font-size: var(--fs-small); }
.plan-chip.is-running, .plan-chip.is-queued { color: var(--color-primary); background: var(--color-primary-soft); }
.plan-chip.is-succeeded { color: var(--color-success); background: var(--color-success-soft); }
.plan-chip.is-failed { color: var(--color-danger); background: var(--color-danger-soft); }
.plan-chip.is-skipped { color: var(--text-tertiary); }
.plan-flow { display: flex; align-items: center; gap: var(--space-2); overflow-x: auto; padding-bottom: var(--space-2); }
.plan-node__deps { color: var(--text-tertiary); font-size: var(--fs-small); }
.metrics-cell { max-width: 260px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.plan-step { display: flex; align-items: center; gap: var(--space-2); }
.plan-node { display: flex; flex-direction: column; gap: 4px; min-width: 200px; padding: var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); }
.plan-node.is-running, .plan-node.is-queued { border-color: var(--color-primary); }
.plan-node.is-succeeded { border-color: var(--color-success); }
.plan-node.is-failed { border-color: var(--color-danger); }
.plan-node__type { color: var(--text-tertiary); font-size: var(--fs-caption); letter-spacing: 0.05em; }
.plan-node__status, .plan-node__progress { color: var(--text-tertiary); font-size: var(--fs-small); }
.plan-node.is-succeeded .plan-node__status { color: var(--color-success); }
.plan-node.is-failed .plan-node__status { color: var(--color-danger); }
.plan-arrow { color: var(--text-tertiary); font-size: 20px; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
.muted { color: var(--text-tertiary); font-size: var(--fs-small); }
.q-table { width: 100%; border-collapse: collapse; font-size: 13px; }
.q-table th { text-align: left; padding: var(--space-2); color: var(--text-tertiary); border-bottom: 1px solid var(--border); }
.q-table td { padding: var(--space-2); border-bottom: 1px solid var(--border); vertical-align: top; }
.link { color: var(--color-primary); text-decoration: none; }
.error-cell { color: var(--color-danger); max-width: 320px; }
.run-actions { display: flex; gap: 8px; }
.log-overlay { position: fixed; inset: 0; z-index: 90; display: grid; place-items: center; background: rgb(0 0 0 / 35%); }
.log-dialog { width: min(920px, 94vw); max-height: 84vh; display: flex; flex-direction: column; background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); box-shadow: var(--shadow-lg); }
.log-dialog__head { display: flex; align-items: center; gap: 8px; padding: 12px 16px; border-bottom: 1px solid var(--border); }
.log-dialog__head .muted { margin-left: 8px; }
.log-live { color: var(--color-success); font-size: var(--fs-small); }
.log-close { margin-left: auto; border: 0; background: transparent; color: var(--text-secondary); cursor: pointer; font-size: 20px; }
.log-body { flex: 1; overflow: auto; margin: 0; padding: 12px 16px; background: var(--bg-surface); font-size: var(--fs-mono); line-height: 1.5; }
.log-line { display: block; white-space: pre-wrap; color: var(--text-secondary); }
.log-line.is-error { color: var(--color-danger); }
.log-line.is-warn { color: var(--color-warning); }
.log-line.is-debug { color: var(--text-tertiary); }
.log-error { margin: 0; padding: 8px 16px; color: var(--color-danger); border-top: 1px solid var(--border); }
.btn { display: inline-flex; align-items: center; gap: var(--space-1); height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn--danger { color: var(--color-danger); border-color: var(--color-danger); }
.btn:disabled { opacity: 0.5; cursor: progress; }
@media (max-width: 700px) { .plan-flow { align-items: stretch; flex-direction: column; } .plan-arrow { transform: rotate(90deg); text-align: center; } }
</style>
