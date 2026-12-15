<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 自由画布压缩方案编辑器：拖拽节点、连线、条件边、模板套用与预检。 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhCopy, PhFloppyDisk, PhPlay, PhTrash } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { listArtifacts, type Artifact } from '@/api/artifacts'
import { listBaseModels } from '@/api/baseModels'
import { listDatasets } from '@/api/datasets'
import { listEvalSets } from '@/api/eval'
import { listInferences } from '@/api/inference'
import { listCompressQualityReports, type QualityGateItem, type QualityReport } from '@/api/compressQuality'
import {
  createCompressionPlan,
  getCompressionPlan,
  preflightCompressionPlan,
  runCompressionPlan,
  updateCompressionPlan,
  validateCompressionPlan,
  type CompressionPlanDetail,
  type CompressionPlanPreflightIssue,
  type CreateCompressionPlanBody
} from '@/api/compressionPlan'
import {
  listCompressionPlanTemplates,
  type CompressionPlanTemplate
} from '@/api/compressionPlanTemplates'
import type { BaseModel, Dataset, EvalSet, InferenceInstance } from '@/api/types'
import { ApiError } from '@/api/client'
import { tt } from '@/utils/i18nText'
import { newIdempotencyKey, takePlanUpgrade } from '@/composables/useCompressionPlanCreate'
import SourceSelector, { type SourceValue } from '@/components/compress/SourceSelector.vue'

type StepType = 'TRANSFORM' | 'EVALUATE' | 'GATE' | 'REGISTER'

interface CanvasNode {
  key: string
  stepType: StepType
  subtype?: string
  displayName: string
  paramsText: string
  x: number
  y: number
}

interface CanvasEdge {
  fromStepKey: string
  toStepKey: string
  condition: string
}

interface TemplateSchema {
  source?: boolean
  calibration?: boolean
  [key: string]: unknown
}

interface ValidationIssue {
  id: string
  message: string
  severity: 'error' | 'warning'
  nodeKey?: string
  edgeKey?: string
}

const route = useRoute()
const router = useRouter()
const toast = useToast()
const planId = computed(() => String(route.params.id || ''))
const editing = computed(() => !!planId.value)

const name = ref('')
const sourceType = ref<'artifact' | 'model'>('artifact')
const sourceId = ref('')
const calibrationDatasetId = ref('')
const templateCode = ref('canvas')
const templateSchema = ref<TemplateSchema>({})
const artifacts = ref<Artifact[]>([])
const baseModels = ref<BaseModel[]>([])
const datasets = ref<Dataset[]>([])
const evalSets = ref<EvalSet[]>([])
const inferences = ref<InferenceInstance[]>([])
const qualityReports = ref<QualityReport<{ gate_items?: QualityGateItem[] }>[]>([])
const templates = ref<CompressionPlanTemplate[]>([])
const nodes = ref<CanvasNode[]>([])
const edges = ref<CanvasEdge[]>([])
const selectedKey = ref('')
const selectedEdgeKey = ref('')
const connectingFrom = ref('')
const connectCondition = ref('always')
const savedSnapshot = ref('')
const loading = ref(false)
const saving = ref(false)
const validating = ref(false)
const showValidation = ref(false)
const backendIssues = ref<CompressionPlanPreflightIssue[]>([])
const planRevision = ref<number | undefined>()
const idempotencyKey = ref(newIdempotencyKey())
const scale = ref(1)
const panX = ref(0)
const panY = ref(0)
let panDrag: { x: number; y: number; panX: number; panY: number } | null = null
const history = ref<string[]>([])
const redoStack = ref<string[]>([])
const MAX_HISTORY = 50
const canvasRef = ref<HTMLElement | null>(null)
let drag: { key: string; dx: number; dy: number } | null = null
let dragEvent: PointerEvent | null = null
let dragFrame = 0

const nodeByKey = computed(() => new Map(nodes.value.map((node) => [node.key, node])))
const selectedNode = computed(() => nodeByKey.value.get(selectedKey.value) || null)
const selectedEdge = computed(() => edges.value.find((e) => edgeKey(e) === selectedEdgeKey.value) || null)
const sourceSelection = computed<SourceValue>(() => ({
  type: sourceType.value,
  artifactId: sourceType.value === 'artifact' ? sourceId.value : '',
  modelId: sourceType.value === 'model' ? sourceId.value : ''
}))

/** 更新共享源选择。 */
function updateSource(value: SourceValue): void {
  sourceType.value = value.type
  sourceId.value = value.artifactId || value.modelId
}
const needsCalibration = computed(() => nodes.value.some((n) =>
  n.stepType === 'TRANSFORM' && ['awq', 'gptq', 'prune'].includes(n.subtype || '')))
const calibrationRequired = computed(() => needsCalibration.value || templateSchema.value.calibration === true)
const publishedTemplates = computed(() => templates.value.filter((t) => t.status === 'published'))
const selectedGateItems = computed<QualityGateItem[]>(() => {
  const id = String(paramValue('qualityReportId') || '')
  const report = qualityReports.value.find((item) => String(item.id) === id)
  return report?.payload?.gate_items || []
})
const selectedGateItemCodes = computed<string[]>(() => {
  const value = paramValue('gateItems')
  return Array.isArray(value) ? value.map(String) : []
})
const isDirty = computed(() => savedSnapshot.value !== '' && stateSnapshot() !== savedSnapshot.value)

const stepTypeOptions: StepType[] = ['TRANSFORM', 'EVALUATE', 'GATE', 'REGISTER']
const transformMethods = ['awq', 'gptq', 'gguf', 'prune']
const edgeConditions = [
  { value: 'always', label: tt('compressCanvas.condition.always', '总是') },
  { value: 'on_success', label: tt('compressCanvas.condition.success', '成功') },
  { value: 'on_failure', label: tt('compressCanvas.condition.failure', '失败') }
]

const localIssues = computed<ValidationIssue[]>(() => {
  const out: ValidationIssue[] = []
  const add = (id: string, message: string, nodeKey?: string, edgeKeyValue?: string) => {
    out.push({ id, message, severity: 'error', nodeKey, edgeKey: edgeKeyValue })
  }
  if (!name.value.trim()) add('name', tt('compressCanvas.needName', '请填写方案名称'))
  if (!sourceId.value) add('source', tt('compressCanvas.needSource', '请选择源'))
  if (!nodes.value.length) add('nodes', tt('compressCanvas.needNode', '至少需要一个步骤'))
  const keyCount = new Map<string, number>()
  for (const node of nodes.value) {
    keyCount.set(node.key, (keyCount.get(node.key) || 0) + 1)
    try { JSON.parse(node.paramsText || '{}') } catch {
      add(`json:${node.key}`, tt('compressCanvas.badNodeJson', '节点参数不是合法 JSON'), node.key)
    }
    if (!node.key.trim()) add(`empty-key:${node.key}`, tt('compressCanvas.needKey', 'stepKey 不能为空'), node.key)
    if (node.key.length > 64) add(`long-key:${node.key}`, tt('compressCanvas.longKey', 'stepKey 不能超过 64 字符'), node.key)
  }
  for (const [key, count] of keyCount) {
    if (count > 1) add(`dup-key:${key}`, tt('compressCanvas.dupKey', 'stepKey 重复: {key}', { key }), key)
  }
  const keys = new Set(nodes.value.map((n) => n.key))
  const seenEdges = new Set<string>()
  const preds = new Map<string, string[]>()
  const children = new Map<string, string[]>()
  for (const edge of edges.value) {
    const key = edgeKey(edge)
    const condition = edge.condition || 'always'
    if (!keys.has(edge.fromStepKey) || !keys.has(edge.toStepKey)) {
      add(`edge-missing:${key}`, tt('compressCanvas.edgeMissing', '连线引用了不存在的步骤'), undefined, key)
      continue
    }
    if (edge.fromStepKey === edge.toStepKey) {
      add(`edge-self:${key}`, tt('compressCanvas.edgeSelf', '步骤不能连接自身'), undefined, key)
    }
    if (seenEdges.has(key)) add(`edge-dup:${key}`, tt('compressCanvas.edgeDup', '重复连线'), undefined, key)
    seenEdges.add(key)
    if (!['always', 'on_success', 'on_failure', 'on_fail'].includes(condition)) {
      add(`edge-condition:${key}`, tt('compressCanvas.edgeConditionBad', '非法边条件: {value}', { value: condition }), undefined, key)
    }
    const fromNode = nodes.value.find((n) => n.key === edge.fromStepKey)
    const toNode = nodes.value.find((n) => n.key === edge.toStepKey)
    if (fromNode && toNode && !edgeCompatible(fromNode.stepType, toNode.stepType)) {
      add(`edge-port:${key}`, tt('compressCanvas.edgePortBad', '端口类型不兼容: {from} → {to}',
        { from: fromNode.stepType, to: toNode.stepType }), undefined, key)
    }
    preds.set(edge.toStepKey, [...(preds.get(edge.toStepKey) || []), edge.fromStepKey])
    children.set(edge.fromStepKey, [...(children.get(edge.fromStepKey) || []), edge.toStepKey])
  }
  const roots = nodes.value.filter((node) => (preds.get(node.key) || []).length === 0)
  if (nodes.value.length && roots.length !== 1) {
    add('roots', tt('compressCanvas.rootCount', '必须且只能有一个入口步骤，当前 {count} 个', { count: roots.length }))
  }
  const root = roots[0]
  if (root && root.stepType !== 'TRANSFORM') {
    add(`root-type:${root.key}`, tt('compressCanvas.rootTransform', '入口步骤必须是 TRANSFORM'), root.key)
  }
  for (const node of nodes.value) {
    const parents = preds.get(node.key) || []
    const params = paramsOf(node)
    const sourceStepKey = typeof params.sourceStepKey === 'string' ? params.sourceStepKey : ''
    if (node.stepType === 'TRANSFORM') {
      if (parents.length > 1 && !sourceStepKey) {
        add(`transform-source:${node.key}`, tt('compressCanvas.needSourceStep', '多前驱 TRANSFORM 必须指定 sourceStepKey'), node.key)
      }
    } else if (node.stepType === 'EVALUATE' || node.stepType === 'GATE') {
      if (parents.length !== 1) {
        add(`single-pred:${node.key}`, tt('compressCanvas.singlePred', '{type} 必须且只能有一个前驱', { type: node.stepType }), node.key)
      }
      if (node.stepType === 'EVALUATE' && !params.evalTaskId
          && (!params.evalSetId || !params.inferenceInstanceId)) {
        add(`eval-config:${node.key}`, tt('compressCanvas.evalRequired', 'EVALUATE 需配置 evalTaskId 或金标集+推理实例'), node.key)
      }
    } else if (node.stepType === 'REGISTER') {
      if (parents.length < 1) {
        add(`register-pred:${node.key}`, tt('compressCanvas.registerPred', 'REGISTER 至少需要一个前驱'), node.key)
      }
      if (parents.length > 1 && !sourceStepKey) {
        add(`register-source:${node.key}`, tt('compressCanvas.needSourceStep', '多前驱 REGISTER 必须指定 sourceStepKey'), node.key)
      }
    }
    if (sourceStepKey && !parents.includes(sourceStepKey)) {
      add(`source-not-pred:${node.key}`, tt('compressCanvas.sourceNotPred', 'sourceStepKey 必须是直接前驱'), node.key)
    }
  }
  const indegree = new Map(nodes.value.map((n) => [n.key, (preds.get(n.key) || []).length]))
  const queue = nodes.value.filter((n) => (indegree.get(n.key) || 0) === 0).map((n) => n.key)
  let visited = 0
  while (queue.length) {
    const key = queue.shift() as string
    visited++
    for (const child of children.get(key) || []) {
      indegree.set(child, (indegree.get(child) || 0) - 1)
      if (indegree.get(child) === 0) queue.push(child)
    }
  }
  if (nodes.value.length && visited < nodes.value.length) {
    add('cycle', tt('compressCanvas.cycle', '方案存在环或不可达步骤'))
  }
  if (calibrationRequired.value && !calibrationDatasetId.value) {
    add('calibration', tt('compressCanvas.needCalibration', '方案需要校准集'))
  }
  return out
})

const allIssues = computed<ValidationIssue[]>(() => [
  ...localIssues.value,
  ...backendIssues.value.map((issue) => ({
    id: `backend:${issue.code}:${issue.stepKey || ''}:${issue.edgeKey || ''}`,
    message: issue.message,
    severity: issue.severity || 'error',
    nodeKey: issue.stepKey,
    edgeKey: issue.edgeKey
  }))
])
const errorNodeKeys = computed(() => new Set(allIssues.value.map((issue) => issue.nodeKey).filter(Boolean)))
const errorEdgeKeys = computed(() => new Set(allIssues.value.map((issue) => issue.edgeKey).filter(Boolean)))

/** 步骤输入端口。 */
function inputPorts(type: StepType): string[] {
  if (type === 'TRANSFORM') return ['model', 'calibration']
  if (type === 'EVALUATE') return ['checkpoint']
  if (type === 'GATE') return ['eval_report']
  return ['artifact']
}

/** 步骤输出端口。 */
function outputPorts(type: StepType): string[] {
  if (type === 'TRANSFORM') return ['checkpoint']
  if (type === 'EVALUATE') return ['eval_report']
  if (type === 'GATE') return ['gate_report', 'artifact_ref']
  return ['registered_artifact']
}

/** 边端口兼容性。 */
function edgeCompatible(fromType: StepType, toType: StepType): boolean {
  if (toType === 'TRANSFORM' || toType === 'EVALUATE') return fromType === 'TRANSFORM'
  if (toType === 'GATE') return fromType === 'TRANSFORM' || fromType === 'EVALUATE'
  if (toType === 'REGISTER') return ['TRANSFORM', 'EVALUATE', 'GATE'].includes(fromType)
  return false
}

function defaultParams(type: StepType): string {
  if (type === 'EVALUATE') return '{"maxAttempts":1,"evalTimeoutSeconds":1800}'
  if (type === 'GATE') return '{"metric":"score","min":0.8,"requireGatePassed":true,"maxAttempts":1}'
  if (type === 'TRANSFORM') return '{"maxAttempts":1}'
  return '{"maxAttempts":1}'
}

function edgeKey(edge: CanvasEdge): string {
  return `${edge.fromStepKey}->${edge.toStepKey}`
}

/** 当前画布状态快照，用于离开拦截。 */
function stateSnapshot(): string {
  return JSON.stringify({
    name: name.value,
    sourceType: sourceType.value,
    sourceId: sourceId.value,
    calibrationDatasetId: calibrationDatasetId.value,
    templateCode: templateCode.value,
    nodes: nodes.value,
    edges: edges.value
  })
}

function snapshot(): void {
  history.value.push(JSON.stringify({ nodes: nodes.value, edges: edges.value }))
  if (history.value.length > MAX_HISTORY) history.value.shift()
  redoStack.value = []
}

function restore(snapshotJson: string): void {
  const data = JSON.parse(snapshotJson) as { nodes: CanvasNode[]; edges: CanvasEdge[] }
  nodes.value = data.nodes
  edges.value = data.edges
  selectedKey.value = ''
  selectedEdgeKey.value = ''
}

function undo(): void {
  const last = history.value.pop()
  if (!last) return
  redoStack.value.push(JSON.stringify({ nodes: nodes.value, edges: edges.value }))
  restore(last)
}

function redo(): void {
  const next = redoStack.value.pop()
  if (!next) return
  history.value.push(JSON.stringify({ nodes: nodes.value, edges: edges.value }))
  restore(next)
}

function layoutGrid(): void {
  const indegree = new Map<string, number>()
  const children = new Map<string, string[]>()
  for (const node of nodes.value) indegree.set(node.key, 0)
  for (const edge of edges.value) {
    if (!indegree.has(edge.fromStepKey) || !indegree.has(edge.toStepKey)) continue
    indegree.set(edge.toStepKey, (indegree.get(edge.toStepKey) || 0) + 1)
    children.set(edge.fromStepKey, [...(children.get(edge.fromStepKey) || []), edge.toStepKey])
  }
  const depth = new Map<string, number>()
  const queue = nodes.value.filter((n) => (indegree.get(n.key) || 0) === 0).map((n) => n.key)
  queue.forEach((key) => depth.set(key, 0))
  while (queue.length) {
    const key = queue.shift() as string
    for (const child of children.get(key) || []) {
      depth.set(child, Math.max(depth.get(child) ?? 0, (depth.get(key) ?? 0) + 1))
      indegree.set(child, (indegree.get(child) || 0) - 1)
      if (indegree.get(child) === 0) queue.push(child)
    }
  }
  const byDepth = new Map<number, string[]>()
  for (const node of nodes.value) {
    const d = depth.get(node.key) ?? 0
    byDepth.set(d, [...(byDepth.get(d) ?? []), node.key])
  }
  for (const [d, keys] of byDepth) {
    keys.forEach((key, index) => {
      const node = nodeByKey.value.get(key)
      if (node) { node.x = 40 + d * 240; node.y = 40 + index * 120 }
    })
  }
}

function autoLayout(): void {
  snapshot()
  layoutGrid()
}

function zoom(factor: number): void {
  scale.value = Math.max(0.4, Math.min(2, scale.value * factor))
}

function resetView(): void {
  scale.value = 1
  panX.value = 0
  panY.value = 0
}

function startPan(event: PointerEvent): void {
  panDrag = { x: event.clientX, y: event.clientY, panX: panX.value, panY: panY.value }
  window.addEventListener('pointermove', onPan)
  window.addEventListener('pointerup', stopPan, { once: true })
}

function onPan(event: PointerEvent): void {
  if (!panDrag) return
  panX.value = panDrag.panX + event.clientX - panDrag.x
  panY.value = panDrag.panY + event.clientY - panDrag.y
}

function stopPan(): void {
  panDrag = null
  window.removeEventListener('pointermove', onPan)
}

function addNode(type: StepType): void {
  snapshot()
  let n = 1
  while (nodes.value.some((node) => node.key === `${type.toLowerCase()}-${n}`)) n++
  const key = `${type.toLowerCase()}-${n}`
  nodes.value.push({
    key, stepType: type, subtype: type === 'TRANSFORM' ? 'awq' : undefined,
    displayName: key, paramsText: defaultParams(type),
    x: 40 + (nodes.value.length % 5) * 220, y: 40 + Math.floor(nodes.value.length / 5) * 130
  })
  selectedKey.value = key
  selectedEdgeKey.value = ''
}

function removeNode(key: string): void {
  snapshot()
  nodes.value = nodes.value.filter((n) => n.key !== key)
  edges.value = edges.value.filter((e) => e.fromStepKey !== key && e.toStepKey !== key)
  if (selectedKey.value === key) selectedKey.value = ''
}

/** 复制节点；生成唯一 stepKey，并放在原节点右下。 */
function copyNode(key: string): void {
  const source = nodes.value.find((n) => n.key === key)
  if (!source) return
  snapshot()
  const base = `${source.key}-copy`
  let next = base
  let index = 2
  while (nodes.value.some((n) => n.key === next)) next = `${base}-${index++}`
  nodes.value.push({
    ...source,
    key: next,
    displayName: `${source.displayName}-copy`,
    x: source.x + 36,
    y: source.y + 72
  })
  selectedKey.value = next
  selectedEdgeKey.value = ''
}

function beginConnect(key: string): void {
  connectingFrom.value = key
  toast.info(tt('compressCanvas.connectHint', '请选择目标节点完成连线'))
}

/** 从输出端口拖拽到目标节点完成连线。 */
function beginConnectDrag(event: PointerEvent, key: string): void {
  event.stopPropagation()
  event.preventDefault()
  connectingFrom.value = key
  window.addEventListener('pointerup', finishConnectDrag, { once: true })
}

function finishConnectDrag(event: PointerEvent): void {
  const element = event.target instanceof Element
    ? event.target.closest('[data-node-key]') as HTMLElement | null : null
  const target = element?.dataset.nodeKey
  if (target) {
    finishConnect(target)
  } else {
    connectingFrom.value = ''
  }
}

function finishConnect(toKey: string, condition = connectCondition.value): void {
  const from = connectingFrom.value
  connectingFrom.value = ''
  if (!from || from === toKey) return
  if (edges.value.some((e) => e.fromStepKey === from && e.toStepKey === toKey)) return
  snapshot()
  const edge = { fromStepKey: from, toStepKey: toKey, condition }
  edges.value.push(edge)
  selectedEdgeKey.value = edgeKey(edge)
  selectedKey.value = ''
}

function selectNode(key: string): void {
  selectedKey.value = key
  selectedEdgeKey.value = ''
  finishConnect(key)
}

function selectEdge(edge: CanvasEdge): void {
  selectedEdgeKey.value = edgeKey(edge)
  selectedKey.value = ''
}

function removeEdge(edge: CanvasEdge): void {
  snapshot()
  edges.value = edges.value.filter((e) => e !== edge)
  if (selectedEdgeKey.value === edgeKey(edge)) selectedEdgeKey.value = ''
}

function setEdgeCondition(value: string): void {
  if (!selectedEdge.value) return
  snapshot()
  selectedEdge.value.condition = value
}

function nodeCenter(key: string): { x: number; y: number } {
  const node = nodeByKey.value.get(key)
  return node ? { x: node.x + 88, y: node.y + 40 } : { x: 0, y: 0 }
}

function edgePath(edge: CanvasEdge): string {
  const a = nodeCenter(edge.fromStepKey)
  const b = nodeCenter(edge.toStepKey)
  const mid = (a.x + b.x) / 2
  return `M ${a.x} ${a.y} C ${mid} ${a.y}, ${mid} ${b.y}, ${b.x} ${b.y}`
}

function edgeMidpoint(edge: CanvasEdge): { x: number; y: number } {
  const a = nodeCenter(edge.fromStepKey)
  const b = nodeCenter(edge.toStepKey)
  return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 - 6 }
}

function edgeClass(edge: CanvasEdge): string {
  const condition = edge.condition || 'always'
  return [
    condition === 'on_failure' || condition === 'on_fail' ? 'edge--failure' : '',
    condition === 'on_success' ? 'edge--success' : '',
    selectedEdgeKey.value === edgeKey(edge) ? 'is-selected' : '',
    showValidation.value && errorEdgeKeys.value.has(edgeKey(edge)) ? 'has-error' : ''
  ].filter(Boolean).join(' ')
}

function conditionLabel(condition?: string): string {
  if (condition === 'on_failure' || condition === 'on_fail') return tt('compressCanvas.condition.failure', '失败')
  if (condition === 'on_success') return tt('compressCanvas.condition.success', '成功')
  return tt('compressCanvas.condition.always', '总是')
}

function startDrag(event: PointerEvent, node: CanvasNode): void {
  const rect = canvasRef.value?.getBoundingClientRect()
  if (!rect) return
  snapshot()
  drag = {
    key: node.key,
    dx: (event.clientX - rect.left - panX.value) / scale.value - node.x,
    dy: (event.clientY - rect.top - panY.value) / scale.value - node.y
  }
  selectedKey.value = node.key
  selectedEdgeKey.value = ''
  window.addEventListener('pointermove', onDrag)
  window.addEventListener('pointerup', stopDrag, { once: true })
}

function onDrag(event: PointerEvent): void {
  dragEvent = event
  if (dragFrame) return
  dragFrame = requestAnimationFrame(() => {
    dragFrame = 0
    const rect = canvasRef.value?.getBoundingClientRect()
    const node = drag ? nodeByKey.value.get(drag.key) : null
    if (!rect || !node || !drag || !dragEvent) return
    const x = (dragEvent.clientX - rect.left - panX.value) / scale.value - drag.dx
    const y = (dragEvent.clientY - rect.top - panY.value) / scale.value - drag.dy
    node.x = Math.max(0, Math.min(rect.width / scale.value - 176, x))
    node.y = Math.max(0, Math.min(rect.height / scale.value - 80, y))
    dragEvent = null
  })
}

function stopDrag(): void {
  if (dragFrame) cancelAnimationFrame(dragFrame)
  dragFrame = 0
  dragEvent = null
  drag = null
  window.removeEventListener('pointermove', onDrag)
}

async function loadOptions(): Promise<void> {
  const [a, m, d, es, inf, qr, tpl] = await Promise.all([
    listArtifacts({ page: 1, size: 200, status: 'available' }).catch(() => ({ items: [] as Artifact[] })),
    listBaseModels({ page: 1, size: 200, status: 'available' }).catch(() => ({ items: [] as BaseModel[] })),
    listDatasets({ page: 1, size: 200, status: 'ready' }).catch(() => ({ items: [] as Dataset[] })),
    listEvalSets({ page: 1, size: 100 }).catch(() => ({ items: [] as EvalSet[] })),
    listInferences({ page: 1, size: 100, status: 'running' }).catch(() => ({ items: [] as InferenceInstance[] })),
    listCompressQualityReports({ limit: 100 }).catch(() => [] as QualityReport[]),
    listCompressionPlanTemplates().catch(() => [] as CompressionPlanTemplate[])
  ])
  artifacts.value = a.items.filter((item) => (item.format || '').toLowerCase() !== 'gguf'
    && item.artifactType !== 'adapter')
  baseModels.value = m.items
  datasets.value = d.items
  evalSets.value = es.items
  inferences.value = inf.items.filter((i) => i.status === 'running')
  qualityReports.value = qr as QualityReport<{ gate_items?: QualityGateItem[] }>[]
  templates.value = tpl
}

/** 当前选中节点参数对象。 */
function paramsOf(node: CanvasNode): Record<string, unknown> {
  try { return JSON.parse(node.paramsText || '{}') } catch { return {} }
}

/** 读取参数。 */
function paramValue(key: string): unknown {
  return selectedNode.value ? paramsOf(selectedNode.value)[key] ?? '' : ''
}

/** 文本参数值。 */
function textParam(key: string): string {
  const value = paramValue(key)
  return value === null || value === undefined ? '' : String(value)
}

/** 写入参数。 */
function setParam(key: string, value: unknown): void {
  if (!selectedNode.value) return
  const params = paramsOf(selectedNode.value)
  if (value === '' || value === null || value === undefined) delete params[key]
  else params[key] = value
  selectedNode.value.paramsText = JSON.stringify(params, null, 2)
}

/** thresholds JSON 文本。 */
function thresholdsText(): string {
  const value = paramValue('thresholds')
  return value && typeof value === 'object' ? JSON.stringify(value) : ''
}

/** 更新 thresholds。 */
function setThresholds(text: string): void {
  try {
    setParam('thresholds', text.trim() ? JSON.parse(text) : undefined)
  } catch {
    toast.error(tt('compressCanvas.badThresholds', '阈值 JSON 不合法'))
  }
}

/** 切换质量报告时清空旧的门禁项选择。 */
function setQualityReport(value: string): void {
  setParam('qualityReportId', value)
  setParam('gateItems', undefined)
}

/** 勾选/取消 GATE 必需门禁项。 */
function toggleGateItem(code: string): void {
  const values = new Set(selectedGateItemCodes.value)
  if (values.has(code)) values.delete(code)
  else values.add(code)
  setParam('gateItems', values.size ? [...values] : undefined)
}

/** 重命名 stepKey，并同步连线与 sourceStepKey。 */
function renameNode(event: Event, node: CanvasNode): void {
  const target = event.target as HTMLInputElement
  const next = target.value.trim()
  if (!next || next.length > 64 || nodes.value.some((n) => n !== node && n.key === next)) {
    toast.error(tt('compressCanvas.badKey', 'stepKey 为空、重复或超过 64 字符'))
    target.value = node.key
    return
  }
  if (next === node.key) return
  const old = node.key
  snapshot()
  node.key = next
  for (const edge of edges.value) {
    if (edge.fromStepKey === old) edge.fromStepKey = next
    if (edge.toStepKey === old) edge.toStepKey = next
  }
  for (const item of nodes.value) {
    const params = paramsOf(item)
    if (params.sourceStepKey === old) {
      params.sourceStepKey = next
      item.paramsText = JSON.stringify(params, null, 2)
    }
  }
  selectedKey.value = next
  if (connectingFrom.value === old) connectingFrom.value = next
}

/** 套用模板定义到当前画布。 */
function applyTemplateByCode(code: string): void {
  const previous = templateCode.value
  const template = templates.value.find((t) => t.code === code)
  if (!template) {
    templateCode.value = code
    templateSchema.value = {}
    return
  }
  if (nodes.value.length && !window.confirm(tt('compressCanvas.templateOverwrite', '套用模板会覆盖当前画布，继续？'))) {
    templateCode.value = previous
    return
  }
  templateCode.value = code
  snapshot()
  templateSchema.value = (template.inputSchema || {}) as TemplateSchema
  nodes.value = (template.definition?.steps || []).map((step, index) => ({
    key: step.stepKey,
    stepType: step.stepType as StepType,
    subtype: step.subtype,
    displayName: step.displayName || step.stepKey,
    paramsText: JSON.stringify(step.params || {}, null, 2),
    x: 40 + (index % 5) * 220,
    y: 40 + Math.floor(index / 5) * 130
  }))
  edges.value = (template.definition?.edges || []).map((edge) => ({
    fromStepKey: edge.fromStepKey,
    toStepKey: edge.toStepKey,
    condition: edge.condition || 'always'
  }))
  if (!name.value.trim()) name.value = `${template.name}-instance`
  selectedKey.value = ''
  selectedEdgeKey.value = ''
  layoutGrid()
  backendIssues.value = []
}

/** 应用向导升级载荷。 */
function applyUpgrade(): void {
  if (editing.value || route.query.from !== 'wizard') return
  const upgrade = takePlanUpgrade()
  if (!upgrade) return
  name.value = upgrade.name || ''
  sourceType.value = upgrade.sourceType || 'artifact'
  sourceId.value = String(upgrade.sourceArtifactId || upgrade.sourceModelId || '')
  calibrationDatasetId.value = upgrade.calibrationDatasetId || ''
  templateCode.value = upgrade.templateId || 'canvas'
  nodes.value = upgrade.steps.map((step, index) => ({
    key: step.stepKey,
    stepType: step.stepType as StepType,
    subtype: step.subtype,
    displayName: step.displayName || step.stepKey,
    paramsText: JSON.stringify(step.params || {}, null, 2),
    x: 40 + (index % 5) * 220,
    y: 40 + Math.floor(index / 5) * 130
  }))
  edges.value = (upgrade.edges || []).map((edge) => ({
    fromStepKey: edge.fromStepKey,
    toStepKey: edge.toStepKey,
    condition: edge.condition || 'always'
  }))
  layoutGrid()
}

async function loadPlan(): Promise<void> {
  if (!editing.value) return
  const detail = await getCompressionPlan(planId.value)
  nodes.value = []
  edges.value = []
  selectedKey.value = ''
  selectedEdgeKey.value = ''
  backendIssues.value = []
  showValidation.value = false
  name.value = detail.plan.name
  planRevision.value = detail.plan.revision
  templateCode.value = detail.plan.templateId || 'canvas'
  const knownTemplate = templates.value.find((t) => t.code === templateCode.value)
  templateSchema.value = knownTemplate ? ((knownTemplate.inputSchema || {}) as TemplateSchema) : {}
  const inputs = detail.plan.inputs || {}
  sourceType.value = inputs.sourceArtifactId ? 'artifact' : 'model'
  sourceId.value = String(inputs.sourceArtifactId || inputs.sourceModelId || '')
  calibrationDatasetId.value = inputs.calibrationDatasetId ? String(inputs.calibrationDatasetId) : ''
  const idToKey = new Map<string, string>()
  const positions = detail.plan.layout?.positions || {}
  detail.steps.forEach((step, index) => {
    idToKey.set(step.id, step.stepKey)
    const position = positions[step.stepKey]
    nodes.value.push({
      key: step.stepKey, stepType: step.stepType as StepType, subtype: step.subtype,
      displayName: step.displayName || step.stepKey,
      paramsText: JSON.stringify(step.params || {}, null, 2),
      x: position && Number.isFinite(position.x) ? position.x : 40 + (index % 5) * 220,
      y: position && Number.isFinite(position.y) ? position.y : 40 + Math.floor(index / 5) * 130
    })
  })
  edges.value = (detail.edges || []).map((edge) => ({
    fromStepKey: idToKey.get(edge.fromStepId) || String(edge.fromStepId),
    toStepKey: idToKey.get(edge.toStepId) || String(edge.toStepId),
    condition: edge.condition || 'always'
  }))
}

function buildBody(): CreateCompressionPlanBody | null {
  const steps = []
  for (const node of nodes.value) {
    let params: Record<string, unknown>
    try {
      params = JSON.parse(node.paramsText || '{}')
    } catch {
      toast.error(tt('compressCanvas.badJson', '节点参数不是合法 JSON: {key}', { key: node.key }))
      return null
    }
    steps.push({
      stepKey: node.key, stepType: node.stepType, subtype: node.subtype,
      displayName: node.displayName || node.key, params
    })
  }
  const positions: Record<string, { x: number; y: number }> = {}
  for (const node of nodes.value) {
    positions[node.key] = { x: Math.round(node.x), y: Math.round(node.y) }
  }
  return {
    name: name.value.trim(),
    templateId: templateCode.value || 'canvas',
    sourceArtifactId: sourceType.value === 'artifact' ? sourceId.value : undefined,
    sourceModelId: sourceType.value === 'model' ? sourceId.value : undefined,
    calibrationDatasetId: calibrationRequired.value ? calibrationDatasetId.value || undefined : undefined,
    steps,
    edges: edges.value.map((edge) => ({
      fromStepKey: edge.fromStepKey,
      toStepKey: edge.toStepKey,
      condition: edge.condition || 'always'
    })),
    revision: editing.value ? planRevision.value : undefined,
    layout: { positions }
  }
}

async function runPreflight(body: CreateCompressionPlanBody): Promise<boolean> {
  backendIssues.value = []
  showValidation.value = true
  if (localIssues.value.length) {
    toast.error(tt('compressCanvas.localInvalid', '画布校验未通过，请先处理错误'))
    return false
  }
  validating.value = true
  try {
    const result = await preflightCompressionPlan(body)
    backendIssues.value = result.issues || []
    if (!result.valid) {
      toast.error(tt('compressCanvas.preflightInvalid', '预检未通过，请查看问题列表'))
      return false
    }
    return true
  } catch (e) {
    toast.error((e as Error).message)
    return false
  } finally {
    validating.value = false
  }
}

async function validateCanvas(): Promise<void> {
  const body = buildBody()
  if (!body) return
  if (await runPreflight(body)) {
    toast.success(tt('compressCanvas.valid', '校验通过'))
  }
}

/** 预检并落库；返回最新详情，失败返回 null。 */
async function persist(): Promise<CompressionPlanDetail | null> {
  const body = buildBody()
  if (!body || !await runPreflight(body)) return null
  saving.value = true
  try {
    const detail = editing.value
      ? await updateCompressionPlan(planId.value, body)
      : await createCompressionPlan(body, idempotencyKey.value)
    planRevision.value = detail.plan.revision
    savedSnapshot.value = stateSnapshot()
    toast.success(tt('compressCanvas.saved', '方案已保存'))
    return detail
  } catch (e) {
    if (e instanceof ApiError && e.code === 40900) {
      if (window.confirm(tt('compressCanvas.conflictReload', '方案已被其他会话修改，是否重新加载？'))) {
        await reloadPlan()
      }
      return null
    }
    toast.error((e as Error).message)
    return null
  } finally {
    saving.value = false
  }
}

async function save(): Promise<void> {
  const detail = await persist()
  if (detail) void router.push(`/compress/plans/${detail.plan.id}`)
}

/** 保存后执行；validateFirst=true 时额外走一次服务端校验。 */
async function saveAndRun(validateFirst: boolean): Promise<void> {
  const detail = await persist()
  if (!detail) return
  saving.value = true
  try {
    if (validateFirst) await validateCompressionPlan(detail.plan.id)
    const running = await runCompressionPlan(detail.plan.id)
    toast.success(tt('compressCanvas.started', '方案已启动'))
    void router.push(`/compress/plans/${running.plan.id}`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}

/** revision 冲突后重新加载服务端版本。 */
async function reloadPlan(): Promise<void> {
  try {
    await loadPlan()
    savedSnapshot.value = stateSnapshot()
    toast.success(tt('compressCanvas.reloaded', '已重新加载最新方案'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function focusIssue(issue: ValidationIssue): void {
  if (issue.nodeKey) {
    selectedKey.value = issue.nodeKey
    selectedEdgeKey.value = ''
  } else if (issue.edgeKey) {
    selectedEdgeKey.value = issue.edgeKey
    selectedKey.value = ''
  }
}

function beforeUnload(event: BeforeUnloadEvent): void {
  if (!isDirty.value) return
  event.preventDefault()
  event.returnValue = ''
}

onBeforeRouteLeave(() => {
  if (!isDirty.value || saving.value) return true
  return window.confirm(tt('compressCanvas.leaveConfirm', '有未保存修改，确定离开？'))
})

onMounted(async () => {
  loading.value = true
  try {
    await loadOptions()
    applyUpgrade()
    await loadPlan()
    await nextTick()
    savedSnapshot.value = stateSnapshot()
    window.addEventListener('beforeunload', beforeUnload)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
})
onBeforeUnmount(() => {
  stopDrag()
  window.removeEventListener('pointerup', finishConnectDrag)
  window.removeEventListener('beforeunload', beforeUnload)
})
</script>

<template>
  <div>
    <PageHeader :title="tt('compressCanvas.title', '自由画布压缩方案')"
      :subtitle="tt('compressCanvas.subtitle', '拖拽节点、连线定义 DAG，保存为草稿')">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/compress')"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
        <button class="btn" type="button" :disabled="validating || saving" @click="validateCanvas">{{ tt('compressCanvas.validate', '校验') }}</button>
        <button class="btn" type="button" :disabled="validating || saving" @click="saveAndRun(true)"><PhPlay :size="15" />{{ tt('compressCanvas.validateRun', '校验并运行') }}</button>
        <button class="btn" type="button" :disabled="validating || saving" @click="saveAndRun(false)">{{ tt('compressCanvas.saveRun', '保存并运行') }}</button>
        <button class="btn btn--primary" type="button" :disabled="saving || validating" @click="save"><PhFloppyDisk :size="15" />{{ tt('common.save', '保存') }}</button>
      </template>
    </PageHeader>

    <div v-if="loading" class="panel">{{ tt('common.loading', '加载中...') }}</div>
    <template v-else>
      <section class="panel meta">
        <label class="field"><span>{{ tt('compressCanvas.name', '方案名') }}</span><input v-model="name" class="field__control"></label>
        <label class="field"><span>{{ tt('compressCanvas.template', '方案模板') }}</span>
          <select :value="templateCode" class="field__control" @change="applyTemplateByCode(($event.target as HTMLSelectElement).value)">
            <option value="canvas">{{ tt('compressCanvas.blank', '空白画布') }}</option>
            <option v-for="t in publishedTemplates" :key="t.id" :value="t.code">{{ t.name }} · v{{ t.version }}</option>
          </select>
        </label>
        <SourceSelector :model-value="sourceSelection" :artifacts="artifacts" :base-models="baseModels"
          :loading="loading" compact @update:model-value="updateSource" />
        <label v-if="calibrationRequired" class="field"><span>{{ tt('compressCanvas.calibration', '校准集') }}</span>
          <select v-model="calibrationDatasetId" class="field__control">
            <option value="">{{ tt('compressCanvas.select', '请选择') }}</option>
            <option v-for="d in datasets" :key="d.id" :value="String(d.id)">{{ d.name }}</option>
          </select>
        </label>
      </section>

      <section v-if="showValidation" class="panel validation">
        <div class="validation__head" aria-live="polite">
          <strong>{{ tt('compressCanvas.validation', '校验结果') }}</strong>
          <span v-if="validating" class="hint">{{ tt('compressCanvas.checking', '预检中...') }}</span>
          <span v-else-if="!allIssues.length" class="validation__ok">{{ tt('compressCanvas.valid', '校验通过') }}</span>
          <span v-else class="validation__bad">{{ tt('compressCanvas.issueCount', '{count} 个问题', { count: allIssues.length }) }}</span>
        </div>
        <button v-for="issue in allIssues" :key="issue.id" class="issue" type="button" @click="focusIssue(issue)">
          <span :class="['issue__dot', `is-${issue.severity}`]"></span>
          <span>{{ issue.message }}</span>
          <span v-if="issue.nodeKey" class="issue__target">{{ issue.nodeKey }}</span>
          <span v-if="issue.edgeKey" class="issue__target">{{ issue.edgeKey }}</span>
        </button>
      </section>

      <div class="layout">
        <section class="canvas-wrap">
          <div class="toolbar">
            <button v-for="t in stepTypeOptions" :key="t" class="btn" type="button" @click="addNode(t)">+ {{ t }}</button>
            <button class="btn" type="button" :aria-label="tt('compressCanvas.undo', '撤销')" @click="undo">↶</button>
            <button class="btn" type="button" :aria-label="tt('compressCanvas.redo', '重做')" @click="redo">↷</button>
            <button class="btn" type="button" :aria-label="tt('compressCanvas.zoomIn', '放大')" @click="zoom(1.2)">+</button>
            <button class="btn" type="button" :aria-label="tt('compressCanvas.zoomOut', '缩小')" @click="zoom(0.8)">−</button>
            <button class="btn" type="button" :aria-label="tt('compressCanvas.resetZoom', '恢复 1:1')" @click="resetView">1:1</button>
            <button class="btn" type="button" @click="autoLayout">{{ tt('compressCanvas.autoLayout', '自动布局') }}</button>
            <label class="toolbar__cond"><span>{{ tt('compressCanvas.edgeCondition', '连线条件') }}</span>
              <select v-model="connectCondition" class="field__control">
                <option v-for="item in edgeConditions" :key="item.value" :value="item.value">{{ item.label }}</option>
              </select>
            </label>
            <span class="hint">{{ tt('compressCanvas.serialHint', 'DAG 按拓扑串行执行，分支不会并行。') }}</span>
            <span v-if="connectingFrom" class="hint">{{ tt('compressCanvas.connecting', '连接中') }} {{ connectingFrom }}</span>
          </div>
          <div ref="canvasRef" class="canvas" @pointerdown.self="startPan">
            <div class="canvas-content" :style="{ transform: `translate(${panX}px, ${panY}px) scale(${scale})` }">
            <svg class="edges">
              <g v-for="edge in edges" :key="edgeKey(edge)">
                <path :d="edgePath(edge)" :class="['edge', edgeClass(edge)]" />
                <path :d="edgePath(edge)" class="edge-hit" @click.stop="selectEdge(edge)" />
                <text :x="edgeMidpoint(edge).x" :y="edgeMidpoint(edge).y"
                  :class="['edge-label', edgeClass(edge)]">{{ conditionLabel(edge.condition) }}</text>
              </g>
            </svg>
            <div v-for="node in nodes" :key="node.key" class="node"
              :data-node-key="node.key"
              :class="{ 'is-selected': selectedKey === node.key,
                'is-connecting': connectingFrom === node.key,
                'has-error': showValidation && errorNodeKeys.has(node.key) }"
              :style="{ left: `${node.x}px`, top: `${node.y}px` }"
              role="button" tabindex="0" :aria-label="`${node.stepType} ${node.displayName}`"
              @pointerdown="startDrag($event, node)" @click="selectNode(node.key)"
              @keydown.enter.prevent="selectNode(node.key)" @keydown.space.prevent="selectNode(node.key)">
              <strong>{{ node.displayName }}</strong>
              <span>{{ node.stepType }}<template v-if="node.subtype"> · {{ node.subtype }}</template></span>
              <span class="port" role="button" tabindex="0" :aria-label="tt('compressCanvas.connectPort', '拖拽连线')"
                :title="tt('compressCanvas.connectPort', '拖拽连线')" @pointerdown="beginConnectDrag($event, node.key)"></span>
              <div class="node__actions" @pointerdown.stop @click.stop>
                <button class="link" type="button" @click="beginConnect(node.key)">{{ tt('compressCanvas.connect', '连线') }}</button>
                <button class="link" type="button" :title="tt('compressCanvas.copy', '复制节点')" @click="copyNode(node.key)"><PhCopy :size="13" /></button>
                <button class="link link--danger" type="button" @click="removeNode(node.key)"><PhTrash :size="13" /></button>
              </div>
            </div>
            </div>
          </div>
        </section>

        <aside class="panel inspector">
          <template v-if="selectedEdge">
            <h3>{{ tt('compressCanvas.edgeInspector', '连线条件') }}</h3>
            <p class="hint mono">{{ selectedEdge.fromStepKey }} → {{ selectedEdge.toStepKey }}</p>
            <label class="field"><span>{{ tt('compressCanvas.conditionLabel', '条件') }}</span>
              <select :value="selectedEdge.condition || 'always'" class="field__control" @change="setEdgeCondition(($event.target as HTMLSelectElement).value)">
                <option v-for="item in edgeConditions" :key="item.value" :value="item.value">{{ item.label }}</option>
              </select>
            </label>
            <p class="hint">{{ tt('compressCanvas.conditionHint', 'always/成功要求上游成功；失败分支在上游失败或取消后执行。') }}</p>
            <button class="btn btn--danger" type="button" @click="removeEdge(selectedEdge)"><PhTrash :size="13" />{{ tt('common.delete', '删除') }}</button>
          </template>

          <template v-else-if="selectedNode">
            <h3>{{ tt('compressCanvas.inspector', '节点参数') }}</h3>
            <label class="field"><span>stepKey</span><input :value="selectedNode.key" class="field__control" @change="renameNode($event, selectedNode)"></label>
            <label class="field"><span>stepType</span>
              <select v-model="selectedNode.stepType" class="field__control">
                <option v-for="t in stepTypeOptions" :key="t" :value="t">{{ t }}</option>
              </select>
            </label>
            <label v-if="selectedNode.stepType === 'TRANSFORM'" class="field"><span>subtype</span>
              <select v-model="selectedNode.subtype" class="field__control">
                <option v-for="m in transformMethods" :key="m" :value="m">{{ m }}</option>
              </select>
            </label>
            <label class="field"><span>{{ tt('compressCanvas.displayName', '显示名') }}</span><input v-model="selectedNode.displayName" class="field__control"></label>
            <p class="hint mono">in: {{ inputPorts(selectedNode.stepType).join(' / ') }} → out: {{ outputPorts(selectedNode.stepType).join(' / ') }}</p>
            <label v-if="selectedNode.stepType === 'TRANSFORM' || selectedNode.stepType === 'REGISTER'" class="field">
              <span>sourceStepKey</span>
              <input :value="paramValue('sourceStepKey')" class="field__control"
                @input="setParam('sourceStepKey', ($event.target as HTMLInputElement).value)">
            </label>
            <template v-if="selectedNode.stepType === 'EVALUATE'">
              <label class="field"><span>{{ tt('compressCanvas.evalMode', '已有 evalTaskId（优先）') }}</span>
                <input :value="paramValue('evalTaskId')" class="field__control" @input="setParam('evalTaskId', ($event.target as HTMLInputElement).value)">
              </label>
              <label class="field"><span>{{ tt('compressCanvas.evalSet', '自动评测金标集') }}</span>
                <select :value="paramValue('evalSetId')" class="field__control" @change="setParam('evalSetId', ($event.target as HTMLSelectElement).value)">
                  <option value="">{{ tt('compressCanvas.select', '请选择') }}</option>
                  <option v-for="item in evalSets" :key="item.id" :value="item.id">{{ item.name }}</option>
                </select>
              </label>
              <label class="field"><span>{{ tt('compressCanvas.inference', '运行中推理实例') }}</span>
                <select :value="paramValue('inferenceInstanceId')" class="field__control" @change="setParam('inferenceInstanceId', ($event.target as HTMLSelectElement).value)">
                  <option value="">{{ tt('compressCanvas.select', '请选择') }}</option>
                  <option v-for="item in inferences" :key="item.id" :value="item.id">{{ item.name }} · {{ item.status }}</option>
                </select>
              </label>
              <p v-if="!inferences.length" class="hint hint--warning">{{ tt('compressCanvas.noInference', '当前无 running 推理实例，自动评测需先启动实例') }}</p>
              <div class="grid2">
                <label class="field"><span>{{ tt('compressCanvas.evalMethod', '打分方法') }}</span>
                  <select :value="paramValue('method') || 'contains'" class="field__control" @change="setParam('method', ($event.target as HTMLSelectElement).value)">
                    <option value="contains">contains</option><option value="exact">exact</option>
                  </select>
                </label>
                <label class="field"><span>{{ tt('compressCanvas.threshold', '阈值') }}</span>
                  <input :value="paramValue('threshold')" type="number" step="0.01" class="field__control" @input="setParam('threshold', ($event.target as HTMLInputElement).value)">
                </label>
                <label class="field"><span>{{ tt('compressCanvas.evalTimeout', '评测超时(s)') }}</span>
                  <input :value="paramValue('evalTimeoutSeconds')" type="number" class="field__control" @input="setParam('evalTimeoutSeconds', ($event.target as HTMLInputElement).value)">
                </label>
                <label class="field"><span>{{ tt('compressCanvas.maxAttempts', '最大尝试') }}</span>
                  <input :value="paramValue('maxAttempts')" type="number" min="1" max="5" class="field__control" @input="setParam('maxAttempts', ($event.target as HTMLInputElement).value)">
                </label>
              </div>
            </template>
            <template v-if="selectedNode.stepType === 'GATE'">
              <label class="field"><span>{{ tt('compressCanvas.qualityReport', '质量报告') }}</span>
                <select :value="paramValue('qualityReportId')" class="field__control" @change="setQualityReport(($event.target as HTMLSelectElement).value)">
                  <option value="">{{ tt('compressCanvas.none', '不使用报告') }}</option>
                  <option v-for="r in qualityReports" :key="r.id" :value="r.id">{{ r.reportType }} · {{ r.profileRef || '—' }} · {{ r.id }}</option>
                </select>
              </label>
              <label class="field"><span>profile</span>
                <input :value="paramValue('profile')" class="field__control" @input="setParam('profile', ($event.target as HTMLInputElement).value)">
              </label>
              <div class="grid2">
                <label class="field"><span>metric</span>
                  <input :value="paramValue('metric') || 'score'" class="field__control" @input="setParam('metric', ($event.target as HTMLInputElement).value)">
                </label>
                <label class="field"><span>min</span>
                  <input :value="paramValue('min')" type="number" step="0.01" class="field__control" @input="setParam('min', ($event.target as HTMLInputElement).value)">
                </label>
                <label class="field"><span>max</span>
                  <input :value="paramValue('max')" type="number" step="0.01" class="field__control" @input="setParam('max', ($event.target as HTMLInputElement).value)">
                </label>
              </div>
              <label class="field"><span>{{ tt('compressCanvas.thresholds', '多指标阈值 JSON') }}</span>
                <textarea :value="thresholdsText()" class="field__control mono" rows="3" placeholder='{"mmlu":0.5,"ceval":0.5}' @change="setThresholds(($event.target as HTMLTextAreaElement).value)" />
              </label>
              <label class="check"><input type="checkbox"
                :checked="paramValue('requireGatePassed') !== false"
                @change="setParam('requireGatePassed', ($event.target as HTMLInputElement).checked)">
                {{ tt('compressCanvas.requireGatePassed', '要求 gatePassed=true') }}
              </label>
              <div v-if="selectedGateItems.length" class="field">
                <span>{{ tt('compressCanvas.gateItems', '必需门禁项') }}</span>
                <label v-for="item in selectedGateItems" :key="item.code" class="check">
                  <input type="checkbox" :checked="selectedGateItemCodes.includes(item.code)"
                    @change="toggleGateItem(item.code)">
                  {{ item.code }} · {{ item.status }}
                </label>
              </div>
              <p v-else class="hint">{{ tt('compressCanvas.gateItemsHint', '选择质量报告后可勾选必需门禁项 gate_items；不勾选则按报告 required 项判定。') }}</p>
              <p class="hint">{{ tt('compressCanvas.gateFailureHint', 'GATE 失败后的动作由出边的 on_failure 条件决定。') }}</p>
            </template>
            <template v-if="selectedNode.stepType === 'REGISTER'">
              <label class="field"><span>{{ tt('compressCanvas.registerStage', '发布阶段') }}</span>
                <select :value="paramValue('stage') || 'STAGING'" class="field__control"
                  @change="setParam('stage', ($event.target as HTMLSelectElement).value)">
                  <option value="DEV">DEV</option>
                  <option value="STAGING">STAGING</option>
                  <option value="PROD">PROD</option>
                </select>
              </label>
              <p v-if="paramValue('stage') === 'PROD'" class="hint hint--warning">{{ tt('compressCanvas.prodWarning', 'PROD 受 artifact release gate 约束，必须已通过质量门禁。') }}</p>
              <label class="field"><span>{{ tt('compressCanvas.modelCard.intendedUse', 'Model Card · 用途') }}</span>
                <textarea :value="textParam('intendedUse')" class="field__control" rows="2"
                  @input="setParam('intendedUse', ($event.target as HTMLTextAreaElement).value)" />
              </label>
              <label class="field"><span>{{ tt('compressCanvas.modelCard.outOfScope', 'Model Card · 不适用范围') }}</span>
                <textarea :value="textParam('outOfScope')" class="field__control" rows="2"
                  @input="setParam('outOfScope', ($event.target as HTMLTextAreaElement).value)" />
              </label>
              <label class="field"><span>{{ tt('compressCanvas.modelCard.trainingData', 'Model Card · 训练数据') }}</span>
                <textarea :value="textParam('trainingData')" class="field__control" rows="2"
                  @input="setParam('trainingData', ($event.target as HTMLTextAreaElement).value)" />
              </label>
              <label class="field"><span>{{ tt('compressCanvas.modelCard.limitations', 'Model Card · 限制') }}</span>
                <textarea :value="textParam('limitations')" class="field__control" rows="2"
                  @input="setParam('limitations', ($event.target as HTMLTextAreaElement).value)" />
              </label>
              <label class="field"><span>{{ tt('compressCanvas.modelCard.license', 'Model Card · 许可证') }}</span>
                <input :value="paramValue('license')" class="field__control"
                  @input="setParam('license', ($event.target as HTMLInputElement).value)">
              </label>
            </template>
            <label class="field"><span>{{ tt('compressCanvas.params', '参数 JSON') }}</span><textarea v-model="selectedNode.paramsText" class="field__control mono" rows="10" /></label>
          </template>
          <p v-else class="hint">{{ tt('compressCanvas.selectNode', '选择节点或连线编辑参数') }}</p>
        </aside>
      </div>
    </template>
  </div>
</template>

<style scoped>
.meta { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: var(--space-3); margin-bottom: var(--space-3); }
.field { display: flex; flex-direction: column; gap: 4px; font-size: var(--fs-small); color: var(--text-secondary); }
.grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: 6px; }
.hint--warning { color: var(--color-warning); }
.field__control { padding: 6px 8px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.layout { display: grid; grid-template-columns: minmax(0, 1fr) 300px; gap: var(--space-3); }
.canvas-wrap { min-width: 0; }
.toolbar { display: flex; gap: 6px; align-items: center; margin-bottom: 8px; flex-wrap: wrap; }
.canvas { position: relative; height: 560px; overflow: hidden; border: 1px solid var(--border); border-radius: var(--radius-lg); background-image: radial-gradient(var(--border) 1px, transparent 1px); background-size: 20px 20px; touch-action: none; overscroll-behavior: contain; }
.canvas-content { position: absolute; inset: 0; transform-origin: 0 0; will-change: transform; }
.edges { position: absolute; inset: 0; width: 100%; height: 100%; pointer-events: none; }
.edge { fill: none; stroke: var(--color-primary); stroke-width: 2; }
.edge--success { stroke: var(--color-success); }
.edge--failure { stroke: var(--color-danger); stroke-dasharray: 6 4; }
.edge.is-selected { stroke-width: 3; }
.edge.has-error { stroke: var(--color-danger); stroke-width: 3; }
.edge-hit { fill: none; stroke: transparent; stroke-width: 14; pointer-events: stroke; cursor: pointer; }
.edge-label { fill: var(--text-secondary); font-size: 11px; text-anchor: middle; pointer-events: none; }
.edge-label.edge--failure { fill: var(--color-danger); }
.edge-label.edge--success { fill: var(--color-success); }
.node { position: absolute; width: 176px; min-height: 76px; padding: 8px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); box-shadow: var(--shadow-sm); display: flex; flex-direction: column; gap: 3px; cursor: grab; user-select: none; touch-action: none; contain: layout style; }
.node.is-selected { border-color: var(--color-primary); }
.node.is-connecting { outline: 2px dashed var(--color-primary); }
.node.has-error { border-color: var(--color-danger); }
.node span { color: var(--text-secondary); font-size: var(--fs-small); }
.node__actions { display: flex; gap: 6px; justify-content: flex-end; margin-top: auto; }
.node .port { position: absolute; right: -7px; top: 50%; width: 14px; height: 14px; margin-top: -7px; border: 2px solid var(--color-primary); border-radius: 50%; background: var(--bg-surface); cursor: crosshair; }
.toolbar__cond { display: flex; align-items: center; gap: 4px; font-size: var(--fs-small); color: var(--text-secondary); }
.toolbar__cond .field__control { padding: 4px 6px; }
.check { display: flex; align-items: center; gap: 6px; margin: 4px 0; font-size: var(--fs-small); color: var(--text-secondary); }
.inspector h3 { margin-top: 0; }
.validation { margin-bottom: var(--space-3); }
.validation__head { display: flex; gap: var(--space-2); align-items: center; margin-bottom: 6px; }
.validation__ok { color: var(--color-success); font-size: var(--fs-small); }
.validation__bad { color: var(--color-danger); font-size: var(--fs-small); }
.issue { display: flex; width: 100%; gap: 8px; align-items: center; padding: 6px 0; border: 0; border-top: 1px solid var(--border); background: transparent; color: var(--text-primary); text-align: left; cursor: pointer; }
.issue__dot { width: 7px; height: 7px; border-radius: 50%; background: var(--color-warning); flex: none; }
.issue__dot.is-error { background: var(--color-danger); }
.issue__target { margin-left: auto; color: var(--text-tertiary); font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-caption); }
@media (max-width: 1100px) { .meta { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 900px) { .layout { grid-template-columns: 1fr; } }
</style>
