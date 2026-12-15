<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 构建任务详情：概览 / 日志事件 / 产物。 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft } from '@phosphor-icons/vue'
import { CodeViewer, CopyButton, LogPanel, PageHeader, ProgressBar, RecordNav, RegistryProbeBadge, StateFlowDiagram, StatusTag } from '@/components/common'
import { cancelBuild, getBuild, getBuildArtifact, getBuildDependencies, getBuildDockerfile, getBuildSpec, getBuildSpecDiff, getBuildStateMachine, listBuildEvents, listBuilds, reviveBuild, retryBuild, verifyLocalArtifact, type BuildArtifact, type BuildDependencyQuery, type BuildEventItem, type BuildSpecDiff, type BuildStateMachine, type BuildTaskItem, type LocalStatus } from '@/api/images'
import { getComponentLogs, listNodeComponents } from '@/api/components'
import { useToast } from '@/composables/useToast'
import { useEventStream } from '@/composables/useEventStream'
import { announce } from '@/utils/announcer'
import { useLocale } from '@/composables/useLocale'
import { useRecordNav } from '@/composables/useRecordNav'
import { useBackToList } from '@/composables/useBackToList'
import { tt } from '@/utils/i18nText'
import { flowColorOf } from '@/utils/flowColors'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatBytes, formatDate } = useLocale()
const id = String(route.params.id)
const goBack = useBackToList('/images')
const nav = useRecordNav<BuildTaskItem>({
  id: () => id,
  basePath: '/images/builds',
  getId: (it) => String(it.id),
  fetchPage: (ctx) => listBuilds({ page: ctx.page, size: ctx.size })
})
const task = ref<BuildTaskItem | null>(null)

// SSE 实时更新（轮询兜底）
const stream = useEventStream(['image-build'], (e) => {
  const d = e.data as Record<string, unknown>
  if (!task.value || String(task.value.id) !== String(d.id)) return
  const prev = (task.value as unknown as Record<string, unknown>).status
  if (typeof d.status === 'string') (task.value as unknown as Record<string, unknown>).status = d.status
  if (prev !== d.status) announce(tt('common.announceStatus', '状态已更新：{status}', { status: String(d.status) }))
  if (typeof d.progress === 'number') (task.value as unknown as Record<string, unknown>).progress = d.progress
  if (typeof d.phase === 'string') (task.value as unknown as Record<string, unknown>).phase = d.phase
  if (typeof d.errorMessage === 'string') (task.value as unknown as Record<string, unknown>).errorMessage = d.errorMessage
})
const events = ref<BuildEventItem[]>([])
const builderLogs = ref<string[]>([])
const builderComponentId = ref<string | null>(null)
const builderLogsLoading = ref(false)
const dependency = ref<BuildDependencyQuery | null>(null)
const specDiff = ref<BuildSpecDiff | null>(null)
const specJson = ref('')
const dockerfile = ref('')
const artifact = ref<BuildArtifact | null>(null)
const artifactLocal = ref<LocalStatus | null>(null)
const artifactRef = computed(() => {
  const a = artifact.value
  if (!a) return ''
  return `${a.repository || ''}${a.tag ? ':' + a.tag : ''}${a.digest ? '@' + a.digest : ''}`
})
const stateMachine = ref<BuildStateMachine | null>(null)
let timer: ReturnType<typeof setInterval> | null = null

const running = computed(() => task.value?.status === 'running' || task.value?.status === 'pending')

async function load(): Promise<void> {
  try {
    task.value = await getBuild(id)
    const res = await listBuildEvents(id, { page: 1, size: 300 })
    events.value = res.items
    await loadBuilderLogs()
    getBuildDependencies(id).then((d) => { dependency.value = d }).catch(() => { /* ignore */ })
    getBuildSpecDiff(id).then((d) => { specDiff.value = d }).catch(() => { /* ignore */ })
    getBuildSpec(id).then((s) => { specJson.value = s }).catch(() => { /* ignore */ })
    getBuildDockerfile(id).then((d) => { dockerfile.value = d }).catch(() => { /* ignore */ })
    getBuildStateMachine().then((m) => { stateMachine.value = m }).catch(() => { /* ignore */ })
    getBuildArtifact(id).then(async (a) => {
      artifact.value = a
      if (a && a.artifactId != null) {
        artifactLocal.value = await verifyLocalArtifact(String(a.artifactId)).catch(() => null)
      }
    }).catch(() => { /* ignore */ })
  } catch (e) { toast.error((e as Error).message) }
}

/** 阶段步骤（ADR-0012 phase 规范化值）。 */
const PHASES = ['validating', 'planning', 'building', 'pushing']
const phaseIndex = computed(() => {
  const i = PHASES.indexOf(String(task.value?.phase || '').toLowerCase())
  return i < 0 ? 2 : i
})
const phaseFailed = computed(() => task.value?.status === 'failed' || task.value?.status === 'abandoned')
const retryLeft = computed(() => {
  const t = task.value
  if (!t) return 0
  return Math.max(0, (t.maxRetries ?? 3) - (t.retryCount ?? 0))
})
const reasonText = computed(() => {
  const r = task.value?.reason
  if (!r || r === 'ready') return ''
  return tt('images.reason.' + r, r === 'waiting_for_dependency' ? '等待依赖镜像'
    : r === 'paused' ? '已暂停' : r === 'waiting_for_resource' ? '等待资源' : r)
})
const errorHint = computed(() => {
  const t = task.value
  if (!t?.errorMessage) return ''
  return t.errorClass === 'fatal'
    ? tt('images.errorFatal', '不可重试错误：请修正规约后重建/复活')
    : tt('images.errorRetryable', '可重试错误：已安排自动重试（或手动重试）')
})
/** 构建耗时（时间+时长）。 */
const duration = computed(() => {
  const t = task.value
  if (!t?.startedAt) return ''
  const start = new Date(t.startedAt).getTime()
  const end = t.finishedAt ? new Date(t.finishedAt).getTime() : Date.now()
  const sec = Math.max(0, Math.round((end - start) / 1000))
  const h = Math.floor(sec / 3600); const m = Math.floor((sec % 3600) / 60); const s = sec % 60
  return (h ? h + 'h ' : '') + (m ? m + 'm ' : '') + s + 's'
})
/** 标准时间格式（yyyy-MM-dd HH:mm:ss）。 */
function fmtDateTime(v?: string): string {
  const d = v ? new Date(v) : new Date()
  const p = (n: number): string => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

/** 状态变化事件（仅 state）。 */
const stateEvents = computed(() => events.value.filter((e) => e.type === 'state'))

/** 合并日志：构建器容器日志 + 运行期事件（排除 dockerfile 大对象/状态事件，状态走时间线）。 */
const combinedLogs = computed(() => {
  const evLines = events.value
    .filter((e) => e.type !== 'dockerfile' && e.type !== 'state')
    .map((e) => `[${fmtDateTime(e.createdAt)}] [${e.type}] ${eventLine(e)}`)
  return [...builderLogs.value, ...evLines]
})
function eventLine(e: BuildEventItem): string {
  try {
    const p = JSON.parse(e.payload || '{}')
    if (e.type === 'log') return `[${p.level || 'INFO'}] ${p.message || ''}`
    if (e.type === 'progress') return `${p.phase || ''} ${p.percent ?? ''}%`
    if (e.type === 'result') return `result: ${p.status}`
    if (e.type === 'error') return `error: ${p.message}`
  } catch { /* ignore */ }
  return ''
}

/** 重试历史（由事件推导）。 */
function retryHistory(): BuildEventItem[] {
  return events.value.filter((e) => e.type === 'state' && (e.event === 'RETRY' || e.event === 'RETRY_EXHAUSTED'))
}

/** 解析该构建所在节点的 image-builder 组件（一次）。 */
async function resolveBuilder(): Promise<void> {
  const nodeId = task.value?.nodeId
  if (!nodeId || builderComponentId.value) return
  try {
    const comps = await listNodeComponents(nodeId)
    builderComponentId.value = comps.find((c) => c.role === 'image-builder')?.componentId
      || comps.find((c) => (c.image || '').includes('image-builder'))?.componentId
      || null
  } catch { /* ignore */ }
}

/** 拉取 image-builder 容器日志（tail）。 */
async function loadBuilderLogs(): Promise<void> {
  await resolveBuilder()
  if (!builderComponentId.value) return
  builderLogsLoading.value = true
  try {
    const r = await getComponentLogs(builderComponentId.value, { tail: 300 })
    builderLogs.value = r.lines
  } catch { /* ignore */ } finally { builderLogsLoading.value = false }
}
function stop(): void { if (timer) { clearInterval(timer); timer = null } }
onMounted(() => { void load(); timer = setInterval(() => { if (running.value && !stream.connected.value) void load() }, 2500) })
onBeforeUnmount(stop)

async function onCancel(): Promise<void> { await cancelBuild(id).catch((e) => toast.error((e as Error).message)); await load() }
async function onRetry(): Promise<void> { await retryBuild(id).catch((e) => toast.error((e as Error).message)); await load() }
async function onRevive(): Promise<void> { await reviveBuild(id).catch((e) => toast.error((e as Error).message)); await load() }

</script>

<template>
  <div>
    <PageHeader
      two-row
      sticky
      :title="`${tt('images.buildDetail', '构建详情')} #${id}`"
      :subtitle="task?.phase || ''"
      :breadcrumb="[
        { label: tt('images.title', '容器镜像'), to: '/images' },
        { label: tt('images.tab.builds', '构建任务'), to: '/images?tab=builds' },
        { label: `#${id}` }
      ]"
    >
      <template #nav>
        <RecordNav icon-only direction="horizontal" :has-prev="!!nav.prev.value" :has-next="!!nav.next.value" @prev="nav.goPrev" @next="nav.goNext" />
        <button class="btn" type="button" @click="goBack()"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
      </template>
      <template #actions>
        <button v-if="running" class="btn btn--danger" type="button" @click="onCancel">{{ tt('baseModel.cancel', '取消') }}</button>
        <button v-if="task?.status === 'failed'" class="btn btn--primary" type="button" @click="onRetry">{{ tt('images.retry', '重试') }}<template v-if="retryLeft"> ({{ tt('images.retryRemaining', '剩余 {n}', { n: retryLeft }) }})</template></button>
        <button v-if="task?.status === 'abandoned'" class="btn btn--primary" type="button" @click="onRevive">{{ tt('images.revive', '复活') }}</button>
      </template>
    </PageHeader>

    <section v-if="task" class="panel">
      <div class="row">
        <StatusTag :status="task.status" type="image-build" />
        <span v-if="reasonText" class="muted"> · {{ reasonText }}</span>
        <span v-if="task.status === 'failed' && task.nextRetryAt" class="muted"> · {{ tt('images.nextRetry', '下次重试') }} {{ formatDate(task.nextRetryAt) }}</span>
        <span class="muted">{{ task.progress }}%</span>
      </div>
      <ProgressBar :value="task.status === 'succeeded' ? 100 : task.progress" :status="running ? 'running' : task.status === 'succeeded' ? 'succeeded' : 'pending'" />

      <!-- 阶段步骤条 -->
      <ol class="steps">
        <li v-for="(ph, i) in PHASES" :key="ph"
          :class="{ done: i < phaseIndex || task.status === 'succeeded', active: i === phaseIndex && !phaseFailed && task.status !== 'succeeded', err: i === phaseIndex && phaseFailed }">
          <span class="steps__dot">{{ (i < phaseIndex || task.status === 'succeeded') ? '✓' : (i === phaseIndex && phaseFailed ? '✕' : i + 1) }}</span>
          <span class="steps__label">{{ tt('images.step.' + ph, ph) }}</span>
        </li>
      </ol>

      <!-- 基本信息 -->
      <dl class="kv">
        <dt>{{ tt('common.status', '状态') }}</dt><dd><StatusTag :status="task.status" type="image-build" /></dd>
        <dt>{{ tt('images.phase', '阶段') }}</dt><dd><StatusTag v-if="task.phase" :status="task.phase" type="build-phase" /><span v-else>—</span></dd>
        <dt>{{ tt('images.retryCount', '重试') }}</dt><dd>{{ task.retryCount ?? 0 }} / {{ task.maxRetries ?? 3 }}</dd>
        <dt>{{ tt('images.source', '来源') }}</dt><dd>{{ task.source || 'manual' }} · {{ task.actor || 'system' }}</dd>
        <dt>{{ tt('images.builder', '构建器') }}</dt><dd>{{ task.builderName || '—' }} @ {{ task.builderHost || task.nodeId || '—' }}</dd>
        <dt>{{ tt('images.submittedAt', '提交时间') }}</dt><dd>{{ task.submittedAt ? formatDate(task.submittedAt) : '—' }}</dd>
        <dt>{{ tt('images.finishedAt', '结束时间') }}</dt><dd>{{ task.finishedAt ? formatDate(task.finishedAt) : '—' }}</dd>
        <dt>{{ tt('images.duration', '耗时') }}</dt><dd>{{ duration || '—' }}</dd>

      </dl>

      <!-- 错误摘要 + 提示 -->
      <div v-if="task.errorMessage" class="error-box">
        <p class="bad">{{ task.errorCode }}: {{ task.errorMessage }}</p>
        <p class="muted">{{ errorHint }}</p>
      </div>

    </section>










    <section v-if="artifact && artifact.artifactId != null" class="panel">
      <h3 class="panel__title">{{ tt('images.imageArtifact', '镜像产物') }}</h3>
      <dl class="kv">
        <dt>{{ tt('images.baseImageInput', '基础镜像输入') }}</dt><dd class="mono">{{ dependency?.baseImage || '—' }}</dd>
        <dt>{{ tt('images.depSourceRepo', '依赖来源仓库') }}</dt><dd class="mono">{{ dependency?.repository || '—' }}</dd>
        <dt>{{ tt('images.depLockedDigests', '依赖锁定摘要') }}</dt><dd class="mono">{{ (dependency?.digests || []).join(', ') || '—' }}</dd>
        <dt>{{ tt('images.upstreamTask', '上游构建任务') }}</dt>
        <dd v-if="dependency?.producerId">
          <button class="link" type="button" @click="router.push(`/images/builds/${dependency.producerId}`)">#{{ dependency.producerId }}</button>
          <StatusTag v-if="dependency.producerStatus" :status="dependency.producerStatus" type="image-build" />
        </dd>
        <dd v-else>{{ tt('images.noDependencies', '无（依赖为已就绪基础镜像）') }}</dd>
        <dt>{{ tt('images.repository', '仓库') }}</dt>
        <dd>
          <button class="link mono" type="button" :title="tt('images.viewArtifact', '查看产物详情')"
            @click="router.push(`/images/artifacts/${artifact.artifactId}`)">
            {{ artifactRef }}
          </button>
          <CopyButton :text="artifactRef" :title="tt('images.copyRef', '复制镜像引用')" />
        </dd>
        <dt>{{ tt('images.pullCmd', '拉取命令') }}</dt>
        <dd class="cmd"><code class="code">docker pull {{ artifactRef }}</code>
          <CopyButton :text="'docker pull ' + artifactRef" :title="tt('images.pullCmd', '拉取命令')" /></dd>
        <dt>{{ tt('images.size', '大小') }}</dt><dd>{{ artifact.sizeBytes ? formatBytes(Number(artifact.sizeBytes)) : '—' }}</dd>
        <RegistryProbeBadge :available="artifactLocal?.available ?? null" :platforms="artifactLocal?.platforms || artifact?.platforms || []" :loading="artifactLocal === null" />
      </dl>
    </section>

    <div class="grid-2">
      <section v-if="specJson" class="panel">
        <h3 class="panel__title">{{ tt('images.specSection', '镜像规约') }}</h3>
        <CodeViewer :code="specJson" language="json" :max-height="280" />
      </section>
      <section class="panel">
        <h3 class="panel__title">{{ tt('images.generatedDockerfile', '生成的 Dockerfile') }}</h3>
        <CodeViewer :code="dockerfile" language="dockerfile" :max-height="420" />
      </section>
    </div>

    <section v-if="specDiff" class="panel">
      <h3 class="panel__title">{{ tt('images.specDiff', '配置对比') }}</h3>
      <p v-if="!specDiff.previousSpecJson" class="muted">{{ tt('images.noPrevSpec', '无历史成功构建可对比') }}</p>
      <div v-else class="diff">
        <div class="diff__col">
          <h4 class="muted">{{ tt('images.prevSpec', '上次成功') }}{{ specDiff.previousId ? ' #' + specDiff.previousId : '' }}</h4>
          <CodeViewer :code="specDiff.previousSpecJson || ''" language="json" :max-height="360" />
        </div>
        <div class="diff__col">
          <h4 class="muted">{{ tt('images.currSpec', '当前') }}</h4>
          <CodeViewer :code="specDiff.currentSpecJson || ''" language="json" :max-height="360" />
        </div>
      </div>
    </section>

    <div class="grid-state">
      <section v-if="stateMachine" class="panel">
        <h3 class="panel__title">{{ tt('images.stateFlow', '状态跃迁') }}</h3>
        <StateFlowDiagram :states="stateMachine.states" :transitions="stateMachine.transitions" :current="task?.status" />
      </section>
      <section v-if="stateEvents.length" class="panel">
        <h3 class="panel__title">{{ tt('images.stateChanges', '状态变化') }}</h3>
        <ul class="timeline">
          <li v-for="e in stateEvents" :key="e.id">
            <span class="muted">{{ new Date(e.createdAt).toLocaleString() }}</span>
            <span class="timeline__arrow"><span :style="{ color: flowColorOf(e.fromState) }">{{ e.fromState || '?' }}</span> → <span :style="{ color: flowColorOf(e.toState) }">{{ e.toState || '?' }}</span></span>
            <span class="badge">{{ e.event }}</span>
            <span class="muted">{{ e.operator || 'system' }}</span>
          </li>
          <li v-if="['succeeded','cancelled','abandoned'].includes(task?.status || '')" class="timeline__final">
            <span class="timeline__bullseye" /> {{ tt('images.finalState', '终态') }}
          </li>
        </ul>
      </section>
    </div>

    <section class="panel">
      <h3 class="panel__title">{{ tt('images.builderLogs', '构建器日志') }}</h3>
      <LogPanel :lines="combinedLogs" :loading="builderLogsLoading"
        :empty-text="tt('images.logEmpty', '暂无日志')" :height="320" />
    </section>


    <section v-if="retryHistory().length" class="panel">
      <h3 class="panel__title">{{ tt('images.retryHistory', '重试历史') }}</h3>
      <ul class="retry-list">
        <li v-for="e in retryHistory()" :key="e.id">
          <span class="muted">{{ new Date(e.createdAt).toLocaleString() }}</span> · {{ e.event }} · {{ e.operator || 'system' }}
        </li>
      </ul>
    </section>

    <div class="record-nav-bottom">
      <RecordNav :has-prev="!!nav.prev.value" :has-next="!!nav.next.value" @prev="nav.goPrev" @next="nav.goNext" />
    </div>
  </div>
</template>

<style scoped>
.record-nav-bottom { display: flex; justify-content: center; margin: var(--space-3) 0; }
.panel { border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); background: var(--bg-surface); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); }
.row { display: flex; gap: var(--space-3); align-items: center; margin-bottom: var(--space-2); }
.ok { color: var(--color-success); word-break: break-all; }
.bad { color: var(--color-danger); word-break: break-all; }
.log-window { max-height: 480px; overflow: auto; background: var(--bg-subtle, var(--bg-surface)); border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-2); font-family: var(--font-mono, monospace); font-size: var(--fs-small); }
.log-line { margin: 0; display: flex; gap: var(--space-2); }
.log-line__time { color: var(--text-secondary); }
.muted { color: var(--text-secondary); }
.retry-list { margin: 0; padding-left: var(--space-4); }
.grid-state { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); }
@media (max-width: 1100px) { .grid-state { grid-template-columns: 1fr; } }
.grid-2 { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); }
@media (max-width: 1100px) { .grid-2 { grid-template-columns: 1fr; } }
.diff { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); }
.diff__col pre { white-space: pre-wrap; word-break: break-word; background: var(--bg-subtle, transparent); padding: var(--space-1); border-radius: var(--radius-sm); max-height: 360px; overflow: auto; }
@media (max-width: 900px) { .diff { grid-template-columns: 1fr; } }
.timeline { margin: 0; padding-left: var(--space-4); }
.timeline li { display: flex; gap: var(--space-2); align-items: center; }
.timeline__final { color: var(--text-secondary); }
.timeline__bullseye { display: inline-block; width: 12px; height: 12px; border-radius: 50%; border: 2px solid var(--text-primary); background: radial-gradient(circle, var(--text-primary) 0 3px, transparent 3px); }
.timeline__arrow { font-family: var(--font-mono, monospace); }
.cmd { display: flex; align-items: center; gap: var(--space-2); }
.code-block { white-space: pre-wrap; word-break: break-word; background: var(--bg-subtle, transparent); padding: var(--space-2); border-radius: var(--radius-sm); max-height: 420px; overflow: auto; }

.steps { display: flex; gap: var(--space-4); list-style: none; padding: 0; margin: var(--space-3) 0; }
.steps li { display: flex; align-items: center; gap: var(--space-1); color: var(--text-secondary); }
.steps__dot { display: inline-flex; width: 22px; height: 22px; align-items: center; justify-content: center; border-radius: 50%; border: 1px solid var(--border); font-size: 12px; }
.steps li.done .steps__dot { background: var(--color-success); color: #fff; border-color: var(--color-success); }
.steps li.active .steps__dot { background: var(--color-primary); color: #fff; border-color: var(--color-primary); }
.steps li.err .steps__dot { background: var(--color-danger); color: #fff; border-color: var(--color-danger); }
.steps li.active .steps__label, .steps li.done .steps__label { color: var(--text-primary); }
.kv { display: grid; grid-template-columns: 96px 1fr; gap: var(--space-1) var(--space-3); margin: var(--space-2) 0; }
.kv dt { color: var(--text-secondary); }
.kv dd { margin: 0; word-break: break-all; }
.error-box { border: 1px solid var(--color-danger); border-radius: var(--radius-md); padding: var(--space-2); margin: var(--space-2) 0; background: var(--color-danger-soft, transparent); }
.output { display: flex; align-items: center; gap: var(--space-2); margin-top: var(--space-2); }
.detail { display: inline-block; margin-left: var(--space-2); }
.detail pre { white-space: pre-wrap; word-break: break-word; background: var(--bg-subtle, transparent); padding: var(--space-1); border-radius: var(--radius-sm); }
</style>
