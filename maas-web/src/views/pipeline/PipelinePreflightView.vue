<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 训推流水线统一预检页：聚合模型/数据集/许可证/运行时/资源/推理兼容。 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { PhPlay } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import { getPipelineBaseline, getPipelineLineage, getPipelineRun, listPipelineArchives, listPipelineRuns, retryPipelineRun, runPipelinePreflight, streamPipelineLogs, type PipelineBaseline, type PipelineLineage, type PipelineRun, type PreflightResult } from '@/api/pipeline'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const toast = useToast()
const baseModelId = ref('')
const datasetId = ref('')
const artifactId = ref('')
const nodeId = ref('')
const engine = ref('vllm')
const template = ref('lora')
const templates = [
  { key: 'lora', label: 'LoRA', desc: '通用指令微调' },
  { key: 'qlora', label: 'QLoRA', desc: '显存受限场景' },
  { key: 'full', label: 'Full', desc: '全参数微调' },
  { key: 'dpo', label: 'DPO', desc: '偏好对齐' }
]
const loading = ref(false)
const result = ref<PreflightResult | null>(null)
const lineage = ref<PipelineLineage | null>(null)
const runs = ref<PipelineRun[]>([])
const selectedRun = ref<PipelineRun | null>(null)
const runLoading = ref(false)
const baseline = ref<PipelineBaseline | null>(null)
let logAbort: AbortController | null = null
const tone = computed(() => result.value?.status === 'PASS' ? 'is-pass'
  : result.value?.status === 'WARN' ? 'is-warn' : 'is-block')

/** 加载运行列表；已选运行同步刷新。 */
async function loadRuns(): Promise<void> {
  try {
    runs.value = await listPipelineRuns(20)
    baseline.value = await getPipelineBaseline(20).catch(() => null)
    if (selectedRun.value) {
      selectedRun.value = await getPipelineRun(selectedRun.value.runId)
    }
  } catch {
    runs.value = []
  }
}

/** 加载归档记录。 */
async function loadArchives(): Promise<void> {
  try {
    runs.value = await listPipelineArchives(20)
    selectedRun.value = null
    stopLogStream()
  } catch {
    toast.error(tt('pipeline.archiveLoadFailed', '归档加载失败'))
  }
}

/** 打开运行详情。 */
async function openRun(runId: string): Promise<void> {
  runLoading.value = true
  stopLogStream()
  try {
    selectedRun.value = await getPipelineRun(runId)
    startLogStream(runId)
  } finally {
    runLoading.value = false
  }
}

/** 停止日志流。 */
function stopLogStream(): void {
  logAbort?.abort()
  logAbort = null
}

/** 开启日志增量流。 */
function startLogStream(runId: string): void {
  const current = selectedRun.value
  if (!current) return
  logAbort = new AbortController()
  const after = (current.logs || []).length
  void streamPipelineLogs(runId, after, (entry) => {
    if (!selectedRun.value || selectedRun.value.runId !== runId) return
    const logs = selectedRun.value.logs || []
    selectedRun.value = { ...selectedRun.value, logs: [...logs, entry.line] }
  }, logAbort.signal).catch(() => { /* 保持轮询兜底 */ })
}

/** 请求重试。 */
async function requestRetry(runId: string): Promise<void> {
  await retryPipelineRun(runId)
  toast.success(tt('pipeline.retryRequested', '重试请求已提交，等待 Runner 领取'))
  await loadRuns()
}

let timer: number | undefined
onMounted(() => {
  void loadRuns()
  timer = window.setInterval(() => { void loadRuns() }, 8000)
})
onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
  stopLogStream()
})

async function run(): Promise<void> {
  loading.value = true
  try {
    lineage.value = null
    result.value = await runPipelinePreflight({
      baseModelId: baseModelId.value.trim() || undefined,
      datasetId: datasetId.value.trim() || undefined,
      artifactId: artifactId.value.trim() || undefined,
      nodeId: nodeId.value.trim() || undefined,
      engine: engine.value
    })
    lineage.value = await getPipelineLineage({
      baseModelId: baseModelId.value.trim() || undefined,
      datasetId: datasetId.value.trim() || undefined,
      artifactId: artifactId.value.trim() || undefined
    }).catch(() => null)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div>
    <PageHeader :title="tt('pipeline.preflightTitle', '训推流水线预检')" :subtitle="tt('pipeline.preflightSubtitle', '提交前检查模型、数据集、许可证、运行时、资源与推理兼容性')" />
    <section class="panel runs">
      <div class="runs__head"><b>{{ tt('pipeline.runs', '运行记录') }}</b><span v-if="baseline" class="muted">{{ tt('pipeline.baseline', '基线') }}: {{ baseline.runs }} runs · TTFT p95 {{ baseline.chat.p95FirstTokenMs }} ms · {{ baseline.serving.avgTokensPerSecond }} tok/s · {{ baseline.cost.avgTotalCny }} CNY</span><button class="btn btn--ghost" type="button" @click="loadArchives">{{ tt('pipeline.archives', '归档') }}</button><button class="btn btn--ghost" type="button" @click="loadRuns">{{ tt('common.refresh', '刷新') }}</button></div>
      <div class="runs__body">
        <div class="runs__list">
          <button v-for="r in runs" :key="r.runId" type="button" class="run-row" :class="{ 'is-active': selectedRun?.runId === r.runId }" @click="openRun(r.runId)">
            <span class="run-row__id">{{ r.runId }}</span>
            <span class="run-row__status" :class="'status--' + String(r.status).toLowerCase()">{{ r.status }}</span>
            <span class="muted">{{ r.currentStage || r.template || '' }}</span>
          </button>
          <p v-if="!runs.length" class="muted">{{ tt('pipeline.noRuns', '暂无运行记录') }}</p>
        </div>
        <div v-if="selectedRun" class="run-detail">
          <div class="run-detail__head"><b>{{ selectedRun.runId }}</b><span>{{ selectedRun.status }}</span><button v-if="selectedRun.status === 'FAIL'" class="btn btn--primary" type="button" @click="requestRetry(selectedRun.runId)">{{ tt('pipeline.retry', '重试') }}</button></div>
          <div class="run-stages">
            <div v-for="s in selectedRun.stages || []" :key="s.at + s.name" class="stage-row">
              <span class="stage-row__name">{{ s.name }}</span><span :class="'status--' + String(s.status).toLowerCase()">{{ s.status }}</span><span class="muted">{{ s.message || s.id || '' }}</span>
            </div>
          </div>
          <div v-if="selectedRun.metrics" class="metrics"><b>{{ tt('pipeline.metrics', '资源与指标') }}</b><pre>{{ JSON.stringify(selectedRun.metrics, null, 2) }}</pre></div>
          <div class="logs"><b>{{ tt('pipeline.logs', '日志') }}</b><pre>{{ (selectedRun.logs || []).join('\n') || '—' }}</pre></div>
        </div>
      </div>
    </section>
    <section class="panel templates">
      <div class="templates__title">{{ tt('pipeline.templateTitle', '流水线模板') }}</div>
      <div class="template-grid">
        <button v-for="item in templates" :key="item.key" type="button" class="template-card" :class="{ 'is-active': template === item.key }" @click="template = item.key">
          <b>{{ tt(`pipelineNew.tpl.${item.key}.label`, item.label) }}</b><span>{{ tt(`pipelineNew.tpl.${item.key}.hint`, item.desc) }}</span>
        </button>
      </div>
      <p class="muted">Runner: <code>PIPELINE_TEMPLATE={{ template }}</code></p>
    </section>
    <section class="panel form">
      <label class="field"><span class="field__label">{{ tt('pipeline.baseModelId', '基座模型 ID') }}</span><input v-model="baseModelId" class="field__control" placeholder="2104207370320146434" /></label>
      <label class="field"><span class="field__label">{{ tt('pipeline.datasetId', '数据集 ID') }}</span><input v-model="datasetId" class="field__control" placeholder="2119995644023873538" /></label>
      <label class="field"><span class="field__label">{{ tt('pipeline.artifactId', '制品 ID（可选）') }}</span><input v-model="artifactId" class="field__control" placeholder="2120014273634025474" /></label>
      <label class="field"><span class="field__label">{{ tt('pipeline.nodeId', '计算节点 ID（可选）') }}</span><input v-model="nodeId" class="field__control" placeholder="9c06c0cc55fb" /></label>
      <label class="field"><span class="field__label">{{ tt('pipeline.engine', '推理引擎') }}</span><select v-model="engine" class="field__control"><option value="vllm">vLLM</option><option value="ollama">Ollama</option><option value="llama-cpp">llama.cpp</option></select></label>
      <div class="actions"><button class="btn btn--primary" type="button" :disabled="loading" @click="run"><PhPlay :size="15" />{{ loading ? tt('common.loading', '检查中…') : tt('pipeline.run', '开始预检') }}</button></div>
    </section>
    <section v-if="result" class="panel result" :class="tone">
      <div class="result__head"><b>{{ tt('pipeline.result', '预检结论') }}</b><span class="badge">{{ result.status }}</span><span class="muted">{{ result.generatedAt }}</span></div>
      <table class="checks">
        <thead><tr><th>{{ tt('pipeline.item', '检查项') }}</th><th>{{ tt('pipeline.status', '结果') }}</th><th>{{ tt('pipeline.detail', '说明') }}</th></tr></thead>
        <tbody><tr v-for="c in result.checks" :key="c.key"><td>{{ c.label }}</td><td><span class="status" :class="'status--' + c.status.toLowerCase()">{{ c.status }}</span></td><td>{{ c.message }}</td></tr></tbody>
      </table>
    </section>
    <section v-if="lineage" class="panel lineage">
      <div class="result__head"><b>{{ tt('pipeline.lineage', '全链路血缘') }}</b><span class="muted">{{ lineage.generatedAt }}</span></div>
      <div class="lineage__chain">
        <template v-for="(n, i) in lineage.nodes" :key="n.type">
          <span v-if="i" class="lineage__arrow">→</span>
          <div class="lineage__node" :class="{ 'is-missing': n.status === 'MISSING' }">
            <small>{{ n.label }}</small><b>{{ n.name || n.id || '—' }}</b><span>{{ n.status }}</span>
          </div>
        </template>
      </div>
      <div v-if="lineage.evalTasks.length" class="eval-list">
        <b>{{ tt('pipeline.evals', '关联评测') }}</b>
        <div v-for="e in lineage.evalTasks" :key="e.id" class="eval-row">
          <span>{{ e.name || e.id }}</span><span>{{ e.status }}</span><span>{{ e.score ?? '—' }}</span>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.runs { margin-bottom: var(--space-4); }
.runs__head, .run-detail__head { display: flex; align-items: center; gap: var(--space-3); margin-bottom: var(--space-3); }
.runs__body { display: grid; grid-template-columns: minmax(220px, 1fr) 2fr; gap: var(--space-4); }
.runs__list { display: flex; flex-direction: column; gap: var(--space-1); max-height: 280px; overflow: auto; }
.run-row { display: grid; grid-template-columns: 1fr auto; gap: 2px 8px; padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); text-align: left; cursor: pointer; }
.run-row.is-active { border-color: var(--color-primary); }
.run-row__id { font-weight: 600; }
.run-detail { min-width: 0; }
.run-stages { display: flex; flex-direction: column; gap: var(--space-1); margin-bottom: var(--space-3); }
.stage-row { display: grid; grid-template-columns: 90px 80px 1fr; gap: var(--space-2); font-size: var(--fs-small); }
.metrics pre, .logs pre { max-height: 180px; overflow: auto; padding: var(--space-2); background: var(--bg-muted); border-radius: var(--radius-md); font-size: var(--fs-caption); }
.templates { margin-bottom: var(--space-4); }
.templates__title { font-weight: 600; margin-bottom: var(--space-3); }
.template-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); gap: var(--space-3); }
.template-card { display: flex; flex-direction: column; gap: var(--space-1); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); text-align: left; cursor: pointer; }
.template-card span { color: var(--text-secondary); font-size: var(--fs-small); }
.template-card.is-active { border-color: var(--color-primary); box-shadow: 0 0 0 2px var(--focus-ring); }
.form { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: var(--space-4); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { color: var(--text-secondary); font-size: var(--fs-small); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.actions { display: flex; align-items: flex-end; }
.result { margin-top: var(--space-4); }
.result__head { display: flex; align-items: center; gap: var(--space-3); margin-bottom: var(--space-3); }
.badge { padding: 2px 8px; border-radius: var(--radius-full); background: var(--bg-muted); font-size: var(--fs-caption); }
.result.is-pass .badge { color: var(--color-success); }
.result.is-warn .badge { color: var(--color-warning); }
.result.is-block .badge { color: var(--color-danger); }
.checks { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.checks th, .checks td { padding: var(--space-2); border-bottom: 1px solid var(--border); text-align: left; }
.status { font-weight: 600; }
.status--pass { color: var(--color-success); }
.status--warn { color: var(--color-warning); }
.status--block { color: var(--color-danger); }
.lineage { margin-top: var(--space-4); }
.lineage__chain { display: flex; align-items: stretch; gap: var(--space-2); overflow-x: auto; padding-bottom: var(--space-2); }
.lineage__arrow { align-self: center; color: var(--text-secondary); }
.lineage__node { min-width: 140px; display: flex; flex-direction: column; gap: 2px; padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); }
.lineage__node small { color: var(--text-secondary); }
.lineage__node span { color: var(--text-secondary); font-size: var(--fs-caption); }
.lineage__node.is-missing { opacity: .5; }
.eval-list { margin-top: var(--space-4); display: flex; flex-direction: column; gap: var(--space-2); }
.eval-row { display: grid; grid-template-columns: 2fr 1fr 1fr; gap: var(--space-2); font-size: var(--fs-small); }
</style>
