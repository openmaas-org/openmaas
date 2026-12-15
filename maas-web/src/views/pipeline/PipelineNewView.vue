<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 新建流水线：目标 → 资源 → 模板 → 预检启动。 */
import { computed, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhCheckCircle, PhPlay, PhStack, PhPackage, PhDatabase, PhRocket, PhClipboardText } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import ResourcePicker, { type ResourceOption } from '@/components/pipeline/ResourcePicker.vue'
import { listBaseModels } from '@/api/baseModels'
import { listDatasets } from '@/api/datasets'
import { listArtifacts } from '@/api/artifacts'
import { listEvalSets } from '@/api/eval'
import {
  createPipelineRun,
  preflightPipelineRun,
  runPipelinePreflight,
  startPipelineRun,
  type PipelineRunRecord,
  type PipelineTemplate,
  listPipelineTemplates,
  createPipelineTemplate,
  updatePipelineTemplate,
  deletePipelineTemplate
} from '@/api/pipeline'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const toast = useToast()

const paths = [
  { key: 'TRAIN_DEPLOY', title: '训练并部署', desc: '训练后自动创建推理服务', icon: PhStack },
  { key: 'TRAIN_ONLY', title: '只训练，产出制品', desc: '训练完成后停在模型制品', icon: PhDatabase },
  { key: 'DEPLOY_ARTIFACT', title: '部署已有制品', desc: '从已有模型制品直接上线', icon: PhPackage },
  { key: 'DEPLOY_BASE', title: '直接部署基座', desc: '不训练，直接部署通用模型', icon: PhRocket },
  { key: 'EVAL_ARTIFACT', title: '评测制品', desc: '部署已有制品并创建评测任务', icon: PhClipboardText }
]
const templates = [
  { key: 'lora', label: 'LoRA', hint: '通用指令微调' },
  { key: 'qlora', label: 'QLoRA', hint: '显存受限' },
  { key: 'full', label: '全参', hint: '全参数微调' },
  { key: 'dpo', label: 'DPO', hint: '偏好对齐' }
]

const pathType = ref(String(route.query.path || 'TRAIN_DEPLOY'))
const template = ref('lora')
const baseModels = ref<Array<{ id: string; name: string; status?: string; modality?: string }>>([])
const datasets = ref<Array<{ id: string; name: string; status?: string; scanStatus?: string; rowCount?: number }>>([])
const artifacts = ref<Array<{ id: string; name: string; status?: string; artifactType?: string }>>([])
const evalSets = ref<Array<{ id: string; name: string; status?: string }>>([])
const baseModelId = ref(String(route.query.baseModelId || ''))
const datasetId = ref(String(route.query.datasetId || ''))
const artifactId = ref(String(route.query.artifactId || ''))
const evalSetId = ref(String(route.query.evalSetId || ''))
const departmentId = ref(String(route.query.departmentId || ''))
const projectId = ref(String(route.query.projectId || ''))
const priority = ref(0)
const requiresApproval = ref(false)
const templatesList = ref<PipelineTemplate[]>([])
const selectedTemplateId = ref('')
const requestedTemplateId = String(route.query.templateId || '')
const templateName = ref('')
const templateVisibility = ref<'PRIVATE' | 'TENANT' | 'GLOBAL'>('PRIVATE')
const keyword = ref('')
const loading = ref(false)
const previewing = ref(false)
const result = ref<Awaited<ReturnType<typeof preflightPipelineRun>> | null>(null)
const preview = ref<Awaited<ReturnType<typeof runPipelinePreflight>> | null>(null)
const createdRun = ref<PipelineRunRecord | null>(null)
const draftReady = ref(false)
const started = ref(false)
const DRAFT_KEY = 'maas.pipeline.newDraft'

const needBase = computed(() => pathType.value !== 'DEPLOY_ARTIFACT')
const needDataset = computed(() => pathType.value === 'TRAIN_DEPLOY' || pathType.value === 'TRAIN_ONLY')
const needArtifact = computed(() => pathType.value === 'DEPLOY_ARTIFACT' || pathType.value === 'EVAL_ARTIFACT')
const needEvalSet = computed(() => pathType.value === 'EVAL_ARTIFACT')
const canSaveTemplate = computed(() => !!templateName.value.trim())
const canCheck = computed(() => (!needBase.value || !!baseModelId.value)
  && (!needDataset.value || !!datasetId.value)
  && (!needArtifact.value || !!artifactId.value)
  && (!needEvalSet.value || !!evalSetId.value))
const selectedBase = computed(() => baseModels.value.find((m) => m.id === baseModelId.value))
const selectedDataset = computed(() => datasets.value.find((d) => d.id === datasetId.value))
const selectedArtifact = computed(() => artifacts.value.find((a) => a.id === artifactId.value))
const selectedEvalSet = computed(() => evalSets.value.find((e) => e.id === evalSetId.value))
const baseOptions = computed<ResourceOption[]>(() => filterByKeyword(baseModels.value).map((m) => ({
  id: m.id, label: m.name, hint: `${m.modality || 'text'} · ${m.status || ''}`
})))
const datasetOptions = computed<ResourceOption[]>(() => filterByKeyword(datasets.value).map((d) => ({
  id: d.id, label: d.name, hint: `${d.rowCount ?? '—'} rows · ${d.status || ''}`
})))
const artifactOptions = computed<ResourceOption[]>(() => filterByKeyword(artifacts.value).map((a) => ({
  id: a.id, label: a.name, hint: `${a.artifactType || ''} · ${a.status || ''}`
})))
const evalSetOptions = computed<ResourceOption[]>(() => filterByKeyword(evalSets.value).map((e) => ({
  id: e.id, label: e.name, hint: e.status || ''
})))

/** 关键字过滤。 */
function filterByKeyword<T extends { name: string; id: string }>(items: T[]): T[] {
  const q = keyword.value.trim().toLowerCase()
  return q ? items.filter((item) => item.name.toLowerCase().includes(q) || item.id.includes(q)) : items
}

/** 保存草稿。 */
function saveDraft(): void {
  if (!draftReady.value || started.value) return
  localStorage.setItem(DRAFT_KEY, JSON.stringify({
    pathType: pathType.value, template: template.value,
    baseModelId: baseModelId.value, datasetId: datasetId.value, artifactId: artifactId.value,
    evalSetId: evalSetId.value, departmentId: departmentId.value, projectId: projectId.value,
    requiresApproval: requiresApproval.value, priority: priority.value
  }))
}

/** 恢复草稿。 */
function restoreDraft(): void {
  try {
    const raw = localStorage.getItem(DRAFT_KEY)
    if (!raw) return
    const draft = JSON.parse(raw) as Record<string, any>
    pathType.value = draft.pathType || pathType.value
    template.value = draft.template || template.value
    baseModelId.value = draft.baseModelId || baseModelId.value
    datasetId.value = draft.datasetId || datasetId.value
    artifactId.value = draft.artifactId || artifactId.value
    evalSetId.value = draft.evalSetId || evalSetId.value
    departmentId.value = draft.departmentId || departmentId.value
    projectId.value = draft.projectId || projectId.value
    requiresApproval.value = draft.requiresApproval === true
    priority.value = Number(draft.priority || 0)
  } catch {
    localStorage.removeItem(DRAFT_KEY)
  }
}

/** 加载用户模板。 */
async function loadTemplates(): Promise<void> {
  templatesList.value = await listPipelineTemplates().catch(() => [])
}

/** 套用模板。 */
function applyTemplate(): void {
  const item = templatesList.value.find((t) => String(t.id) === selectedTemplateId.value)
  if (!item) return
  pathType.value = item.pathType
  template.value = item.templateKey || 'lora'
  try {
    const cfg = JSON.parse(item.configJson || '{}') as Record<string, any>
    if (cfg.baseModelId != null) baseModelId.value = String(cfg.baseModelId)
    if (cfg.datasetId != null) datasetId.value = String(cfg.datasetId)
    if (cfg.artifactId != null) artifactId.value = String(cfg.artifactId)
    if (cfg.evalSetId != null) evalSetId.value = String(cfg.evalSetId)
    if (cfg.departmentId != null) departmentId.value = String(cfg.departmentId)
    if (cfg.projectId != null) projectId.value = String(cfg.projectId)
    if (cfg.priority != null) priority.value = Number(cfg.priority)
    requiresApproval.value = cfg.requiresApproval === true
  } catch {
    // 旧模板只含训练配置时仍允许套用路径与模板键。
  }
  toast.success(tt('pipelineNew.templateApplied', '已套用流水线定义'))
}

/** 选择模板时回填编辑字段。 */
function onTemplateSelect(): void {
  const item = templatesList.value.find((t) => String(t.id) === selectedTemplateId.value)
  if (item) {
    templateName.value = item.name
    templateVisibility.value = item.visibility
  }
}

/** 更新当前选中模板。 */
async function updateTemplate(): Promise<void> {
  if (!selectedTemplateId.value || !templateName.value.trim()) {
    toast.error(tt('pipelineNew.templateNameRequired', '请填写流水线名称'))
    return
  }
  try {
    await updatePipelineTemplate(selectedTemplateId.value, {
      name: templateName.value.trim(),
      pathType: pathType.value,
      templateKey: template.value,
      visibility: templateVisibility.value,
      config: currentPipelineConfig()
    })
    await loadTemplates()
    toast.success(tt('pipelineNew.templateUpdated', '流水线定义已更新'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 删除当前选中模板。 */
async function removeTemplate(): Promise<void> {
  if (!selectedTemplateId.value) return
  if (!window.confirm(tt('pipelineNew.deleteTemplateConfirm', '确认删除该模板？'))) return
  try {
    await deletePipelineTemplate(selectedTemplateId.value)
    selectedTemplateId.value = ''
    templateName.value = ''
    await loadTemplates()
    toast.success(tt('pipelineNew.templateDeleted', '模板已删除'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 当前“流水线定义”的完整配置；触发器通过 template.id 引用。 */
function currentPipelineConfig(): Record<string, unknown> {
  const config: Record<string, unknown> = {
    pathType: pathType.value,
    templateKey: template.value,
    engine: 'vllm',
    priority: Math.max(0, Math.min(100, Number(priority.value || 0))),
    requiresApproval: requiresApproval.value,
    deploy: { gpuCount: 1 }
  }
  if (needBase.value && baseModelId.value) config.baseModelId = baseModelId.value
  if (needDataset.value && datasetId.value) config.datasetId = datasetId.value
  if (needArtifact.value && artifactId.value) config.artifactId = artifactId.value
  if (needEvalSet.value && evalSetId.value) config.evalSetId = evalSetId.value
  if (departmentId.value.trim()) config.departmentId = departmentId.value.trim()
  if (projectId.value.trim()) config.projectId = projectId.value.trim()
  if (needDataset.value) {
    config.training = {
      method: template.value,
      hyperparams: { epochs: 1, max_seq_len: 512 }
    }
  }
  return config
}

/** 保存当前配置为模板。 */
async function saveTemplate(): Promise<void> {
  if (!canSaveTemplate.value) {
    toast.error(tt('pipelineNew.templateNameRequired', '请填写流水线名称'))
    return
  }
  try {
    await createPipelineTemplate({
      name: templateName.value.trim(),
      pathType: pathType.value,
      templateKey: template.value,
      visibility: templateVisibility.value,
      config: currentPipelineConfig()
    })
    templateName.value = ''
    await loadTemplates()
    toast.success(tt('pipelineNew.templateSaved', '流水线定义已保存，可在触发器中引用'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 加载资源选项。 */
async function loadOptions(): Promise<void> {
  const [basePage, datasetPage, artifactPage, evalPage] = await Promise.all([
    listBaseModels({ page: 1, size: 100, status: 'available' }),
    listDatasets({ page: 1, size: 100, status: 'ready' }),
    listArtifacts({ page: 1, size: 100 }),
    listEvalSets({ page: 1, size: 100 })
  ])
  baseModels.value = basePage.items.map((m) => ({ id: String(m.id), name: m.name, status: m.status, modality: m.modality }))
  datasets.value = datasetPage.items.map((d) => ({ id: String(d.id), name: d.name, status: d.status, rowCount: d.sampleCount }))
  artifacts.value = artifactPage.items.map((a) => ({ id: String(a.id), name: a.name, status: a.status, artifactType: a.artifactType }))
  evalSets.value = evalPage.items.map((e) => ({ id: String(e.id), name: e.name, status: e.status }))
}

/** 自动预览（不创建运行）。 */
let previewTimer: number | undefined
watch([pathType, baseModelId, datasetId, artifactId, evalSetId], () => {
  result.value = null
  createdRun.value = null
  if (previewTimer) window.clearTimeout(previewTimer)
  if (!canCheck.value) {
    preview.value = null
    return
  }
  previewTimer = window.setTimeout(async () => {
    previewing.value = true
    try {
      preview.value = await runPipelinePreflight({
        baseModelId: needBase.value ? baseModelId.value : undefined,
        datasetId: needDataset.value ? datasetId.value : undefined,
        artifactId: needArtifact.value ? artifactId.value : undefined,
        engine: 'vllm'
      })
    } catch {
      preview.value = null
    } finally {
      previewing.value = false
    }
  }, 350)
})

/** 创建运行并执行运行绑定预检。 */
async function checkRun(): Promise<void> {
  loading.value = true
  try {
    const training = needDataset.value
      ? { method: template.value, hyperparams: { epochs: 1, max_seq_len: 512, lr: template.value === 'qlora' ? 0.0001 : 0.0002 } }
      : undefined
    const run = await createPipelineRun({
      pathType: pathType.value,
      templateKey: template.value,
      baseModelId: needBase.value ? baseModelId.value : undefined,
      datasetId: needDataset.value ? datasetId.value : undefined,
      artifactId: needArtifact.value ? artifactId.value : undefined,
      evalSetId: needEvalSet.value ? evalSetId.value : undefined,
      departmentId: departmentId.value.trim() || undefined,
      projectId: projectId.value.trim() || undefined,
      priority: Math.max(0, Math.min(100, Number(priority.value || 0))),
      requiresApproval: requiresApproval.value || undefined,
      engine: 'vllm',
      training,
      deploy: { gpuCount: 1 }
    })
    createdRun.value = run
    result.value = await preflightPipelineRun(run.runId)
    if (result.value.status === 'BLOCK') toast.error(tt('pipelineNew.blocked', '预检存在阻断项，请先修复'))
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 启动运行。 */
async function startRun(): Promise<void> {
  if (!createdRun.value || !result.value) return
  loading.value = true
  try {
    await startPipelineRun(createdRun.value.runId, result.value.snapshotId)
    started.value = true
    localStorage.removeItem(DRAFT_KEY)
    toast.success(tt('pipelineNew.started', '流水线已启动'))
    await router.push(`/pipeline/runs/${createdRun.value.runId}`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

watch([pathType, template, baseModelId, datasetId, artifactId, evalSetId, departmentId, projectId, priority, requiresApproval], saveDraft)

onBeforeRouteLeave(() => {
  if (!started.value && (baseModelId.value || datasetId.value || artifactId.value)) {
    return window.confirm(tt('pipelineNew.leaveConfirm', '当前配置已自动保存为草稿，确认离开？'))
  }
  return true
})

onMounted(async () => {
  await loadOptions()
  if (!route.query.baseModelId && !route.query.datasetId && !route.query.artifactId) restoreDraft()
  await loadTemplates()
  if (requestedTemplateId) {
    selectedTemplateId.value = requestedTemplateId
    onTemplateSelect()
    applyTemplate()
  }
  draftReady.value = true
})
</script>

<template>
  <div>
    <PageHeader :title="tt('pipelineNew.title', '新建流水线')" :subtitle="tt('pipelineNew.subtitle', '选择目标与资源，预检通过后启动')">
      <template #actions><button class="btn" type="button" @click="router.push('/pipeline')"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button></template>
    </PageHeader>

    <div class="wizard">
      <main class="wizard__main">
        <section class="panel step">
          <div class="step__head"><span class="step__no">1</span><div><b>{{ tt('pipelineNew.goal', '选择目标') }}</b><p>{{ tt('pipelineNew.goalHint', '先从结果出发，不必先理解每个阶段。') }}</p></div></div>
          <div class="path-grid">
            <button v-for="p in paths" :key="p.key" type="button" class="path-card" :class="{ 'is-active': pathType === p.key }" @click="pathType = p.key">
              <component :is="p.icon" :size="22" weight="duotone" /><b>{{ tt(`pipelineNew.path.${p.key}.title`, p.title) }}</b><span>{{ tt(`pipelineNew.path.${p.key}.desc`, p.desc) }}</span>
            </button>
          </div>
        </section>

        <section class="panel step">
          <div class="step__head"><span class="step__no">2</span><div><b>{{ tt('pipelineNew.resources', '选择资源') }}</b><p>{{ tt('pipelineNew.resourcesHint', '支持搜索；不可用资源不会被默认选中。') }}</p></div></div>
          <label class="field"><span class="field__label">{{ tt('pipelineNew.search', '搜索名称或 ID') }}</span><input v-model="keyword" class="field__control" placeholder="Qwen / alpaca / 2104..." /></label>
          <div class="resource-grid">
            <ResourcePicker v-if="needBase" v-model="baseModelId" :label="tt('pipelineNew.base', '基座模型')" :placeholder="tt('pipelineNew.chooseBase', '请选择基座')" :options="baseOptions" />
            <ResourcePicker v-if="needDataset" v-model="datasetId" :label="tt('pipelineNew.dataset', '数据集')" :placeholder="tt('pipelineNew.chooseDataset', '请选择数据集')" :options="datasetOptions" />
            <ResourcePicker v-if="needArtifact" v-model="artifactId" :label="tt('pipelineNew.artifact', '模型制品')" :placeholder="tt('pipelineNew.chooseArtifact', '请选择制品')" :options="artifactOptions" />
            <ResourcePicker v-if="needEvalSet" v-model="evalSetId" :label="tt('pipelineNew.evalSet', '评测金标集')" :placeholder="tt('pipelineNew.chooseEvalSet', '请选择金标集')" :options="evalSetOptions" />
          </div>
          <div class="resource-grid">
            <label class="field"><span class="field__label">{{ tt('pipelineNew.department', '成本归属部门（可选）') }}</span><input v-model="departmentId" class="field__control" placeholder="dept-ml" /></label>
            <label class="field"><span class="field__label">{{ tt('pipelineNew.project', '成本归属项目（可选）') }}</span><input v-model="projectId" class="field__control" placeholder="project-alpha" /></label>
            <label class="field"><span class="field__label">{{ tt('pipelineNew.priority', '队列优先级（0-100）') }}</span><input v-model.number="priority" type="number" min="0" max="100" class="field__control" /></label>
          </div>
          <label class="warn-check"><input v-model="requiresApproval" type="checkbox" />{{ tt('pipelineNew.requiresApproval', '启动前需要管理员审批') }}</label>
          <p class="muted">{{ tt('pipelineNew.autoNode', '计算节点由平台自动调度；需要指定节点时请联系管理员。') }}</p>
        </section>

        <section class="panel step">
          <div class="step__head"><span class="step__no">3</span><div><b>{{ tt('pipelineNew.template', '流水线定义') }}</b><p>{{ tt('pipelineNew.templateHint', '先保存完整流水线定义；触发器只需选择这里保存的流水线。') }}</p></div></div>
          <div class="template-grid">
            <button v-for="t in templates" :key="t.key" type="button" class="template-card" :class="{ 'is-active': template === t.key }" @click="template = t.key">
              <b>{{ tt(`pipelineNew.tpl.${t.key}.label`, t.label) }}</b><span>{{ tt(`pipelineNew.tpl.${t.key}.hint`, t.hint) }}</span>
            </button>
          </div>
          <div class="template-tools">
            <div class="template-tools__row">
              <select v-model="selectedTemplateId" class="field__control" @change="onTemplateSelect"><option value="">{{ tt('pipelineNew.myTemplates', '我的/共享模板') }}</option><option v-for="t in templatesList" :key="t.id" :value="String(t.id)">{{ t.name }} · {{ t.visibility === 'GLOBAL' ? '全局' : t.visibility === 'TENANT' ? '共享' : '私有' }} · v{{ t.version || 1 }}</option></select>
              <button class="btn" type="button" :disabled="!selectedTemplateId" @click="applyTemplate">{{ tt('pipelineNew.applyTemplate', '套用') }}</button>
              <button class="btn" type="button" :disabled="!selectedTemplateId" @click="updateTemplate">{{ tt('common.update', '更新') }}</button>
              <button class="btn" type="button" :disabled="!selectedTemplateId" @click="removeTemplate">{{ tt('common.delete', '删除') }}</button>
            </div>
            <div class="template-tools__row">
              <input v-model="templateName" class="field__control" :placeholder="tt('pipelineNew.templateName', '流水线名称')" />
              <select v-model="templateVisibility" class="field__control"><option value="PRIVATE">{{ tt('pipelineNew.private', '私有') }}</option><option value="TENANT">{{ tt('pipelineNew.tenantShare', '租户共享') }}</option><option value="GLOBAL">{{ tt('pipelineNew.globalShare', '平台共享') }}</option></select>
              <button class="btn" type="button" :disabled="!canSaveTemplate" @click="saveTemplate">{{ tt('pipelineNew.saveTemplate', '保存流水线') }}</button>
            </div>
          </div>
        </section>
      </main>

      <aside class="wizard__side">
        <section class="panel summary">
          <div class="summary__head"><b>{{ tt('pipelineNew.summary', '本次运行') }}</b><span v-if="preview" class="badge" :class="'badge--' + preview.status.toLowerCase()">{{ preview.status }}</span></div>
          <p class="muted">{{ pathType }} · {{ tt('pipelineNew.draftSaved', '草稿自动保存') }}</p>
          <div class="summary__row"><span>{{ tt('pipelineNew.base', '基座模型') }}</span><b>{{ selectedBase?.name || '—' }}</b></div>
          <div class="summary__row"><span>{{ tt('pipelineNew.dataset', '数据集') }}</span><b>{{ selectedDataset?.name || '—' }}</b></div>
          <div class="summary__row"><span>{{ tt('pipelineNew.artifact', '模型制品') }}</span><b>{{ selectedArtifact?.name || '—' }}</b></div>
          <div v-if="needEvalSet" class="summary__row"><span>{{ tt('pipelineNew.evalSet', '评测金标集') }}</span><b>{{ selectedEvalSet?.name || '—' }}</b></div>
          <div class="summary__row"><span>{{ tt('pipelineNew.templateLabel', '模板') }}</span><b>{{ template }}</b></div>
          <div class="summary__row"><span>{{ tt('pipelineNew.node', '计算节点') }}</span><b>{{ tt('pipelineNew.auto', '自动调度') }}</b></div>
          <p v-if="previewing" class="muted">{{ tt('pipelineNew.previewing', '正在检查资源…') }}</p>
          <div v-if="preview" class="checks">
            <div v-for="c in preview.checks" :key="c.key" class="check"><span :class="'status--' + c.status.toLowerCase()">{{ c.status }}</span><span>{{ c.label }}</span><small class="muted">{{ c.message }}</small></div>
          </div>
          <button class="btn btn--primary summary__button" type="button" :disabled="!canCheck || loading" @click="checkRun"><PhCheckCircle :size="15" />{{ loading ? tt('common.loading', '处理中…') : tt('pipelineNew.check', '创建并预检') }}</button>
        </section>

        <section v-if="result" class="panel summary">
          <div class="summary__head"><b>{{ tt('pipelineNew.result', '预检结果') }}</b><span class="badge" :class="'badge--' + result.status.toLowerCase()">{{ result.status }}</span></div>
          <div class="plan-summary">
            <span>{{ tt('pipelineNew.plannedNode', '计划节点：') }}<b>{{ result.plannedNodeName || tt('pipelineNew.autoSelect', '自动选择') }}</b></span>
            <span>{{ tt('pipelineNew.plannedImage', '计划镜像：') }}<b>{{ result.plannedImage || tt('pipelineNew.unresolved', '未解析') }}</b></span>
          </div>
          <div class="checks">
            <div v-for="c in result.checks" :key="c.key" class="check"><span :class="'status--' + c.status.toLowerCase()">{{ c.status }}</span><span>{{ c.label }}</span><small class="muted">{{ c.message }}</small></div>
          </div>
          <p v-if="createdRun?.approvalStatus === 'PENDING'" class="muted">{{ tt('pipelineNew.approvalPending', '已提交审批，审批通过后才能启动') }}</p>
          <button class="btn btn--primary summary__button" type="button" :disabled="createdRun?.approvalStatus === 'PENDING' || result.status === 'BLOCK' || loading" @click="startRun"><PhPlay :size="15" />{{ tt('pipelineNew.start', '开始运行') }}</button>
        </section>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.wizard { display: grid; grid-template-columns: minmax(0, 1fr) 340px; gap: var(--space-4); align-items: start; }
.wizard__main { display: flex; flex-direction: column; gap: var(--space-4); min-width: 0; }
.step__head { display: flex; gap: var(--space-3); margin-bottom: var(--space-4); }
.step__head p { margin: 4px 0 0; color: var(--text-secondary); font-size: var(--fs-small); }
.step__no { display: grid; place-items: center; width: 26px; height: 26px; border-radius: 50%; background: var(--color-primary); color: #fff; font-size: var(--fs-small); font-weight: 700; }
.path-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: var(--space-2); }
.path-card, .template-card { display: flex; flex-direction: column; gap: var(--space-1); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); text-align: left; cursor: pointer; }
.path-card span, .template-card span { color: var(--text-secondary); font-size: var(--fs-small); }
.path-card.is-active, .template-card.is-active { border-color: var(--color-primary); box-shadow: 0 0 0 2px var(--focus-ring); }
.resource-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: var(--space-3); margin-top: var(--space-3); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { color: var(--text-secondary); font-size: var(--fs-small); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.template-tools { display: flex; flex-direction: column; gap: var(--space-2); margin-top: var(--space-3); padding-top: var(--space-3); border-top: 1px solid var(--border); }
.template-tools__row { display: flex; gap: var(--space-2); align-items: center; flex-wrap: wrap; }
.template-tools__row .field__control { min-width: 160px; flex: 1; }
.template-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); gap: var(--space-2); }
.wizard__side { display: flex; flex-direction: column; gap: var(--space-3); position: sticky; top: var(--space-4); }
.summary__head { display: flex; justify-content: space-between; align-items: center; margin-bottom: var(--space-2); }
.summary__row { display: flex; justify-content: space-between; gap: var(--space-2); padding: var(--space-1) 0; font-size: var(--fs-small); }
.summary__row span { color: var(--text-secondary); }
.summary__row b { max-width: 60%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.summary__button { width: 100%; margin-top: var(--space-3); }
.checks { display: flex; flex-direction: column; gap: var(--space-1); margin-top: var(--space-2); }
.check { display: grid; grid-template-columns: 48px 1fr; gap: var(--space-1) var(--space-2); align-items: start; font-size: var(--fs-small); }
.check small { grid-column: 2; }
.status--pass { color: var(--color-success); font-weight: 600; }
.status--warn { color: var(--color-warning); font-weight: 600; }
.status--block { color: var(--color-danger); font-weight: 600; }
.plan-summary { display: flex; flex-direction: column; gap: var(--space-1); margin-bottom: var(--space-2); padding: var(--space-2); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); }
.plan-summary b { font-family: var(--font-mono); font-weight: 500; }
@media (max-width: 1000px) { .wizard { grid-template-columns: 1fr; } .wizard__side { position: static; } }
@media (max-width: 640px) {
  .path-grid, .template-grid { grid-template-columns: 1fr; }
  .resource-grid { grid-template-columns: 1fr; }
  .step__head { align-items: flex-start; }
  .step__no { flex: 0 0 26px; }
  .summary__row b { max-width: 55%; }
}
</style>
