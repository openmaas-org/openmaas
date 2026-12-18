<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * PullDialog 拉取基座模型对话框 —— 对照规划文档 §2.2（简化版）
 *
 * 主表单：来源 + 仓库 ID + 只读目标路径；文件筛选降级为折叠“高级选项”。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { PhCaretRight, PhLockSimple } from '@phosphor-icons/vue'
import { FormDialog } from '@/components/common'
import { pullBaseModel, estimatePull, listModelPullers, querySourceRefs, type PullEstimate, type ModelPuller } from '@/api/baseModels'
import { listNodes, type Node, type NodeComponent } from '@/api/nodes'
import { listComponents } from '@/api/components'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import type { BaseModel } from '@/api/types'
import { tt } from '@/utils/i18nText'
import { getTenant } from '@/utils/token'
import { useDraftFields } from '@/composables/useDraftForm'
import { resolvePuller, usePullerMetrics } from '@/composables/usePullerInfo'
import PullerDetailDialog from '@/components/basemodel/PullerDetailDialog.vue'

const props = defineProps<{
  visible: boolean
  model?: BaseModel | null
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success', taskId: string): void
}>()

const toast = useToast()
const { formatBytes, formatDate } = useLocale()

/** 体积“较大”阈值（1GiB）。 */
const LARGE_BYTES = 1024 * 1024 * 1024

const source = ref<'hf' | 'modelscope'>('hf')
const repoId = ref('')
const revision = ref('')
const endpoint = ref('')
const filesText = ref('')
const excludeText = ref('')
const secretRef = ref('')
const advancedOpen = ref(false)
const revisions = ref<string[]>([])
const submitting = ref(false)
const touched = ref(false)

// 体积估算 + 一次性确认（勾选后按钮可用）
const confirmed = ref(false)
const pullers = ref<ModelPuller[]>([])
const nodes = ref<Node[]>([])
const components = ref<NodeComponent[]>([])

/** 行内拉取：源站/仓库 ID 取自注册信息，锁定不可改。 */
const locked = computed(() => !!props.model)
const pullerNodeId = ref(localStorage.getItem('maas.modelPuller.default') || 'auto')
const estimating = ref(false)
// 草稿仅用于“手动拉取”（无绑定模型）；行内拉取绑定当前模型，禁用草稿避免覆盖
const draftEnabled = computed(() => !props.model)
const draft = useDraftFields('pull-model', { source, repoId, revision, endpoint, filesText, excludeText, secretRef }, draftEnabled)
const estimate = ref<PullEstimate | null>(null)
const estimateSeq = ref(0)

/** 拉取器标签：节点 · 容器 · 在线/队列/磁盘。 */
function pullerLabel(p: ModelPuller): string {
  const r = resolvePuller(p, nodes.value, components.value)
  const node = nodes.value.find((n) => n.nodeId === p.nodeId)
  const disk = node?.env?.diskFreeBytes
  const parts = [r.label || p.nodeId]
  if (!p.online) {
    parts.push(tt('baseModel.pullerOffline', '离线'))
  } else {
    parts.push(tt('baseModel.pullerOnline', '在线'))
    parts.push(tt('baseModel.pullerQueue', '队列 {n}', { n: p.activeTaskCount ?? 0 }))
    if (disk) parts.push(tt('baseModel.pullerDisk', '剩余 {size}', { size: formatBytes(disk) }))
  }
  return parts.join(' · ')
}

/** 在线/离线拉取器分组。 */
const onlinePullerOptions = computed(() => pullers.value.filter((p) => p.online)
  .sort((a, b) => (a.activeTaskCount || 0) - (b.activeTaskCount || 0))
  .map((p) => ({ nodeId: p.nodeId, label: pullerLabel(p), online: true })))
const offlinePullerOptions = computed(() => pullers.value.filter((p) => !p.online)
  .map((p) => ({ nodeId: p.nodeId, label: pullerLabel(p), online: false })))

/** 推荐节点：在线优先，队列少、磁盘多。 */
const recommendedPuller = computed<ModelPuller | null>(() => {
  const online = pullers.value.filter((p) => p.online)
  if (!online.length) return null
  return [...online].sort((a, b) => {
    const qa = a.activeTaskCount || 0
    const qb = b.activeTaskCount || 0
    if (qa !== qb) return qa - qb
    const da = nodes.value.find((n) => n.nodeId === a.nodeId)?.env?.diskFreeBytes || 0
    const db = nodes.value.find((n) => n.nodeId === b.nodeId)?.env?.diskFreeBytes || 0
    return db - da
  })[0]
})
const recommendedLabel = computed(() => recommendedPuller.value
  ? tt('baseModel.pullerAutoRecommended', '自动选择（推荐：{label}）', { label: pullerLabel(recommendedPuller.value) })
  : tt('baseModel.pullerAuto', '自动分配'))
const effectivePullerNodeId = computed(() => pullerNodeId.value === 'auto'
  ? recommendedPuller.value?.nodeId : pullerNodeId.value)

/** 当前选中的拉取器解析（宿主节点/容器）。 */
const selectedPuller = computed(() => pullers.value.find((p) => p.nodeId === effectivePullerNodeId.value))
const selectedNode = computed(() => nodes.value.find((n) => n.nodeId === effectivePullerNodeId.value))
const selectedResolved = computed(() => resolvePuller(
  selectedPuller.value, nodes.value, components.value))
const selectedOffline = computed(() => !!selectedPuller.value && !selectedPuller.value.online)
const diskFreeBytes = computed(() => selectedNode.value?.env?.diskFreeBytes || 0)
const diskInsufficient = computed(() => !!estimate.value?.known && diskFreeBytes.value > 0
  && estimate.value.totalBytes > diskFreeBytes.value)
const detailVisible = ref(false)
const pullerMetrics = usePullerMetrics(5000)

const repoError = computed(() => (touched.value && !repoId.value.trim() ? tt('baseModel.repoRequired', '请输入仓库 ID') : ''))

/** 估算状态文案。 */
const estimateStatus = computed(() => {
  if (estimating.value) return tt('estimate.estimating', '正在估算体积...')
  if (estimate.value) {
    return estimate.value.known
      ? tt('estimate.queryDone', '已获取')
      : tt('estimate.queryFailed', '获取失败')
  }
  return tt('estimate.queryIdle', '未查询')
})

/** 目标路径只读预览。 */
const targetPath = computed(() => {
  const tenant = getTenant()
  const repo = repoId.value.trim() || '{org}/{model}'
  const rev = revision.value.trim() || 'main'
  return `s3://maas-models/base-models/tenant-${tenant}/${repo}/${rev}/`
})

watch(
  [() => props.visible, () => props.model?.id],
  ([open]) => {
    if (open) {
      // 先清空为默认，再按当前模型填充（避免残留/草稿串模型）
      source.value = 'hf'
      repoId.value = ''
      revision.value = ''
      endpoint.value = ''
      filesText.value = ''
      excludeText.value = ''
      secretRef.value = ''
      advancedOpen.value = false
      touched.value = false
      submitting.value = false
      confirmed.value = false
      estimate.value = null
      estimating.value = false
      revisions.value = []
      pullerNodeId.value = localStorage.getItem('maas.modelPuller.default') || 'auto'
      if (props.model) {
        const src = String(props.model.source || '').toLowerCase()
        source.value = src.includes('modelscope') ? 'modelscope' : 'hf'
        repoId.value = props.model.sourceRepoId ?? ''
        revision.value = props.model.version ?? ''
      } else {
        // 手动拉取：恢复用户草稿
        draft.restore()
      }
      void loadPullers()
      window.addEventListener('keydown', onKey)
    } else {
      window.removeEventListener('keydown', onKey)
    }
  }
)

/** Esc 关闭。 */
function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape') emit('close')
}
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))

function parseFiles(): string[] | undefined {
  const list = filesText.value
    .split(/[,\n\s]+/)
    .map((s) => s.trim())
    .filter(Boolean)
  return list.length ? list : undefined
}

/** 解析排除通配。 */
function parseExclude(): string[] | undefined {
  const list = excludeText.value
    .split(/[,\n\s]+/)
    .map((s) => s.trim())
    .filter(Boolean)
  return list.length ? list : undefined
}

/** 来源展示名。 */
const sourceLabel = computed(() => (source.value === 'modelscope' ? 'ModelScope' : 'HuggingFace'))

async function loadEstimate(): Promise<void> {
  if (!repoId.value.trim() || !props.model) return
  const seq = ++estimateSeq.value
  estimating.value = true
  try {
    const timeout = new Promise<PullEstimate>((_, reject) =>
      setTimeout(() => reject(new Error('estimate timeout')), 10000))
    const result = await Promise.race([
      estimatePull(repoId.value.trim(), revision.value.trim() || undefined, source.value),
      timeout
    ])
    if (seq === estimateSeq.value) estimate.value = result
  } catch {
    if (seq === estimateSeq.value) estimate.value = null
  } finally {
    if (seq === estimateSeq.value) estimating.value = false
  }
}

/** 加载版本（分支/tag）。 */
async function loadRefs(): Promise<void> {
  if (!repoId.value.trim()) return
  try { revisions.value = await querySourceRefs(source.value, repoId.value.trim()) } catch { revisions.value = [] }
}

let estimateTimer: ReturnType<typeof setTimeout> | null = null
onBeforeUnmount(() => { if (estimateTimer) clearTimeout(estimateTimer) })
watch([repoId, revision, source], () => {
  confirmed.value = false
  estimate.value = null
  if (estimateTimer) clearTimeout(estimateTimer)
  if (repoId.value.trim()) estimateTimer = setTimeout(() => void loadEstimate(), 500)
})

// 选中拉取器时轮询容器指标（关闭弹窗即停）
watch(
  [() => props.visible, () => pullerNodeId.value, () => selectedResolved.value.component?.componentId],
  ([open]) => {
    if (open && pullerNodeId.value !== 'auto') {
      pullerMetrics.start(selectedResolved.value.component?.componentId)
    } else {
      pullerMetrics.stop()
    }
  }
)

function onRepoBlur(): void {
  touched.value = true
  void loadEstimate()
  void loadRefs()
}

async function loadPullers(): Promise<void> {
  try {
    const [ps, ns, cs] = await Promise.all([
      listModelPullers().catch(() => []),
      listNodes().catch(() => []),
      listComponents().catch(() => [])
    ])
    pullers.value = ps
    nodes.value = ns
    components.value = cs
    if (pullerNodeId.value !== 'auto') {
      const selected = ps.find((p) => p.nodeId === pullerNodeId.value)
      if (!selected || !selected.online) pullerNodeId.value = 'auto'
    }
  } catch { pullers.value = [] }
}

async function submit(): Promise<void> {
  touched.value = true
  if (!repoId.value.trim() || !props.model || !confirmed.value) return
  submitting.value = true
  try {
    const res = await pullBaseModel(props.model.id, {
      source: source.value,
      repoId: repoId.value.trim(),
      revision: revision.value.trim() || undefined,
      files: parseFiles(),
      excludePatterns: parseExclude(),
      endpoint: endpoint.value.trim() || undefined,
      secretRef: secretRef.value.trim() || undefined,
      pullerNodeId: effectivePullerNodeId.value || undefined
    })
    draft.clear()
    emit('success', res.taskId)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('baseModel.pullTitle', '拉取基座模型')" :busy="submitting" width="520px" @close="emit('close')">
          <div class="dialog__body">
            <label class="field">
              <span class="field__label">{{ tt('baseModel.puller', '基模拉取器') }}</span>
              <select v-model="pullerNodeId" class="field__control">
                <option value="auto">{{ recommendedLabel }}</option>
                <optgroup v-if="onlinePullerOptions.length" :label="tt('baseModel.pullerOnlineGroup', '在线节点')">
                  <option v-for="p in onlinePullerOptions" :key="p.nodeId" :value="p.nodeId">{{ p.label }}</option>
                </optgroup>
                <optgroup v-if="offlinePullerOptions.length" :label="tt('baseModel.pullerOfflineGroup', '离线节点')">
                  <option v-for="p in offlinePullerOptions" :key="p.nodeId" :value="p.nodeId">{{ p.label }}</option>
                </optgroup>
              </select>
            </label>

            <div v-if="selectedPuller" class="puller-card" :class="{ 'is-offline': selectedOffline }">
              <div class="puller-card__head">
                <span class="dot" :class="selectedPuller.online ? 'dot--on' : 'dot--off'"></span>
                <b>{{ selectedResolved.label }}</b>
                <span class="muted">{{ selectedPuller.online ? tt('baseModel.pullerDetail.online', '在线') : tt('baseModel.pullerOffline', '离线') }}</span>
                <button class="link" type="button" @click="detailVisible = true">{{ tt('baseModel.pullerMore', '更多') }}</button>
              </div>
              <div class="puller-card__body">
                <span v-if="selectedResolved.node?.env?.cpuCores">{{ tt('baseModel.pullerDetail.cpu', 'CPU') }} {{ selectedResolved.node.env.cpuCores }} 核</span>
                <span v-if="selectedResolved.node?.env?.memTotalBytes">{{ tt('baseModel.pullerDetail.mem', '内存') }} {{ formatBytes((selectedResolved.node.env.memTotalBytes||0)-(selectedResolved.node.env.memFreeBytes||0)) }}/{{ formatBytes(selectedResolved.node.env.memTotalBytes||0) }}</span>
                <span>{{ 'GPU' }} {{ selectedResolved.node?.env?.gpus?.length ?? 0 }}</span>
                <span v-if="selectedResolved.component">{{ tt('baseModel.pullerDetail.container', '拉取器容器') }} {{ selectedResolved.component.status }}</span>
                <span v-if="pullerMetrics.metrics.value">{{ tt('baseModel.pullerDetail.cpuUsage', 'CPU') }} {{ pullerMetrics.metrics.value.cpuPercent.toFixed(0) }}% · {{ formatBytes(pullerMetrics.metrics.value.memUsedBytes) }}</span>
                <span>{{ tt('baseModel.pullerDetail.tasks', '在途任务') }} {{ selectedPuller.activeTaskCount ?? 0 }}</span>
                <span>{{ tt('baseModel.pullerDetail.heartbeat', '最近心跳') }} {{ formatDate(selectedPuller.lastHeartbeatAt) }}</span>
              </div>
              <p v-if="selectedOffline" class="puller-card__warn">{{ tt('baseModel.pullerOfflineHint', '该拉取器离线，无法发起拉取') }}</p>
            </div>

            <label class="field">
              <span class="field__label">{{ tt('baseModel.sourceLabel', '来源') }}</span>
              <select v-model="source" class="field__control" :disabled="locked">
                <option value="hf">HuggingFace</option>
                <option value="modelscope">ModelScope</option>
              </select>
            </label>

            <label class="field">
              <span class="field__label">{{ tt('baseModel.repoLabel', '仓库 ID') }}</span>
              <input
                v-model="repoId"
                class="field__control"
                :class="{ 'is-error': repoError }"
                placeholder="Qwen/Qwen2.5-7B"
                :readonly="locked"
                @blur="onRepoBlur"
              />
              <span v-if="repoError" class="field__error">{{ repoError }}</span>
              <span class="field__hint">{{ tt('estimate.queryHint', '输入仓库 ID 后（移出输入框或点击「查询大小」）将访问来源估算下载体积') }}</span>
            </label>

            <div class="repo-actions">
              <button class="btn" type="button" :disabled="estimating || !repoId.trim()" @click="loadEstimate">
                {{ tt('estimate.queryButton', '查询大小') }}
              </button>
              <span class="muted">{{ estimateStatus }}</span>
            </div>

            <label class="field">
              <span class="field__label">{{ tt('baseModel.version', '版本/commit') }}</span>
              <select v-if="revisions.length" v-model="revision" class="field__control">
                <option value="">{{ tt('baseModel.defaultBranch', '默认分支') }}</option>
                <option v-for="r in revisions" :key="r" :value="r">{{ r }}</option>
              </select>
              <input v-else v-model="revision" class="field__control" placeholder="main / master" />
            </label>

            <div class="model-summary">
              <span>{{ tt('baseModel.parameterScale', '参数档位') }}: <b>{{ props.model?.parameterScale || tt('baseModel.waitScan', '待扫描') }}</b></span>
              <span>
                {{ tt('baseModel.contextLength', '上下文长度') }}:
                <b :class="{ 'summary-warn': !props.model?.contextLength }">
                  {{ props.model?.contextLength || tt('baseModel.contextUnknown', '未识别（部署估算按 4096）') }}
                </b>
              </span>
              <span>{{ tt('baseModel.weightFormat', '权重格式') }}: <b>{{ props.model?.weightFormat || '-' }}</b></span>
            </div>

            <label class="field">
              <span class="field__label">{{ tt('baseModel.targetLabel', '目标路径') }}</span>
              <span class="field__readonly">
                <PhLockSimple :size="14" />
                <span class="field__readonly-value">{{ targetPath }}</span>
              </span>
              <span class="field__hint">{{ tt('baseModel.targetHint', '自动生成，只读') }}</span>
            </label>

            <div class="advanced">
              <button type="button" class="advanced__toggle" @click="advancedOpen = !advancedOpen">
                <PhCaretRight :size="14" :class="{ 'is-open': advancedOpen }" />
                {{ tt('baseModel.advanced', '高级选项（文件筛选）') }}
              </button>
              <div v-if="advancedOpen" class="advanced__body">
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.endpointLabel', '来源端点（可空）') }}</span>
                  <input v-model="endpoint" class="field__control" placeholder="https://modelscope.cn" />
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.filesLabel', '包含文件通配') }}</span>
                  <input
                    v-model="filesText"
                    class="field__control"
                    :placeholder="tt('baseModel.filesPlaceholder', '例如：*.safetensors, *.json（留空=全部）')"
                  />
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.excludeFiles', '排除文件通配') }}</span>
                  <input
                    v-model="excludeText"
                    class="field__control"
                    :placeholder="tt('baseModel.excludePlaceholder', '例如：*.bin, *.h5（留空=不排除）')"
                  />
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('baseModel.secretRef', 'Token Secret 引用') }}</span>
                  <input v-model="secretRef" class="field__control" placeholder="hf-token" />
                </label>
              </div>
            </div>

            <div v-if="repoId.trim()" class="estimate">
              <div class="estimate__head">
                <p class="estimate__title">{{ tt('estimate.confirmTitle', '确认拉取') }}</p>
                <span class="muted">{{ tt('estimate.sourceLine', '来源：{source}', { source: sourceLabel }) }}</span>
              </div>
              <p v-if="estimating" class="muted">{{ tt('estimate.estimating', '正在估算体积...') }}</p>
              <template v-else-if="estimate?.known">
                <p>{{ tt('estimate.size', '预计大小：{size}（{count} 个文件）', { size: formatBytes(estimate.totalBytes), count: estimate.fileCount }) }}</p>
                <p v-if="estimate.totalBytes >= LARGE_BYTES" class="warn">
                  {{ tt('estimate.largeWarning', '该仓库较大，下载可能耗时并占用存储空间') }}
                </p>
                <p v-if="diskFreeBytes > 0" class="muted">
                  {{ tt('estimate.diskFree', '目标节点剩余磁盘：{size}', { size: formatBytes(diskFreeBytes) }) }}
                </p>
                <p v-if="diskInsufficient" class="warn">
                  {{ tt('estimate.diskInsufficient', '目标节点磁盘不足，请选择其他节点或清理空间') }}
                </p>
                <div v-if="estimate.largeFiles.length" class="estimate__files">
                  <span class="muted">{{ tt('estimate.largeFiles', '较大文件') }}</span>
                  <ul>
                    <li v-for="f in estimate.largeFiles" :key="f.path">
                      <code>{{ f.path }}</code>
                      <span>{{ formatBytes(f.size) }}</span>
                    </li>
                  </ul>
                </div>
              </template>
              <p v-else class="muted">{{ estimate?.note || tt('estimate.unknown', '无法获取体积信息，可直接继续') }}</p>
              <label class="confirm-check">
                <input v-model="confirmed" type="checkbox" />
                <span>{{ tt('estimate.iUnderstand', '我已了解，继续拉取') }}</span>
              </label>
            </div>
          </div>

          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">
              {{ tt('common.cancel', '取消') }}
            </button>
            <button
              type="button"
              class="btn btn--primary"
              :disabled="submitting || estimating || !repoId.trim() || !confirmed || selectedOffline || diskInsufficient"
              @click="submit"
            >
              {{ submitting ? tt('common.loading', '加载中...') : tt('baseModel.confirmPull', '确认拉取') }}
            </button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>

  <PullerDetailDialog
    v-model:visible="detailVisible"
    :resolved="selectedResolved"
    :metrics="pullerMetrics.metrics.value"
  />
</template>

<style scoped>
.dialog-overlay {
  position: fixed;
  inset: 0;
  z-index: 1000;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--overlay);
}
.dialog {
  width: 520px;
  max-width: calc(100vw - var(--space-8));
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.dialog__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--border);
}
.dialog__title {
  margin: 0;
  font-size: var(--fs-h3);
  font-weight: var(--fw-semibold);
}
.dialog__close {
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
}
.dialog__close:hover {
  background: var(--bg-hover);
}
.dialog__body {
  padding: var(--space-5);
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}
.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}
.field__label {
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.field__control {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-body);
}
.field__control:focus {
  outline: none;
  border-color: var(--color-primary);
  box-shadow: 0 0 0 3px var(--focus-ring);
}
.field__control.is-error {
  border-color: var(--color-danger);
}
.field__error {
  color: var(--color-danger);
  font-size: var(--fs-small);
}
.field__readonly {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px dashed var(--border-strong);
  border-radius: var(--radius-md);
  background: var(--bg-muted);
  color: var(--text-tertiary);
  font-size: var(--fs-mono);
}
.field__readonly-value {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.field__hint {
  font-size: var(--fs-small);
  color: var(--text-tertiary);
}
.advanced__toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  border: none;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  padding: 0;
}
.advanced__toggle :deep(svg),
.advanced__toggle svg {
  transition: transform var(--transition-fast);
}
.advanced__toggle svg.is-open {
  transform: rotate(90deg);
}
.advanced__body {
  margin-top: var(--space-2);
}
.dialog__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border);
}
.btn {
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  font-size: var(--fs-body);
  font-weight: var(--fw-medium);
  cursor: pointer;
}
.btn--ghost {
  background: var(--bg-surface);
  border-color: var(--border);
  color: var(--text-primary);
}
.btn--primary {
  background: var(--color-primary);
  color: var(--color-text-inverse);
}
.btn--primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.dialog-enter-active,
.dialog-leave-active {
  transition: opacity var(--transition-normal);
}
.dialog-enter-from,
.dialog-leave-to {
  opacity: 0;
}
.estimate {
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-muted);
  font-size: var(--fs-body);
}
.estimate__title {
  margin: 0 0 var(--space-2);
  font-weight: var(--fw-semibold);
}
.estimate__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
}
.estimate__head .estimate__title {
  margin-bottom: var(--space-2);
}
.repo-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-top: calc(-1 * var(--space-2));
}
.repo-actions .btn {
  height: 32px;
  padding: 0 var(--space-3);
  font-size: var(--fs-small);
}
.estimate p {
  margin: var(--space-1) 0;
}
.estimate__files ul {
  list-style: none;
  margin: var(--space-1) 0 0;
  padding: 0;
}
.estimate__files li {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  padding: 2px 0;
}
.estimate__files code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.confirm-check {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-3);
  cursor: pointer;
}
.warn {
  color: var(--color-warning);
}
.muted {
  color: var(--text-tertiary);
}
.model-summary { display: flex; flex-wrap: wrap; gap: var(--space-2) var(--space-4); padding: var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); color: var(--text-secondary); }
.model-summary b { color: var(--text-primary); }
.summary-warn { color: var(--color-warning); }
.puller-card {
  border: 1px solid var(--border);
  border-inline-start: 3px solid var(--color-success);
  border-radius: var(--radius-md);
  padding: var(--space-3);
  background: var(--bg-muted);
}
.puller-card.is-offline { border-inline-start-color: var(--color-danger); }
.puller-card__head { display: flex; align-items: center; gap: var(--space-2); font-size: var(--fs-small); }
.puller-card__head .link { margin-inline-start: auto; }
.puller-card__body { display: flex; flex-wrap: wrap; gap: var(--space-1) var(--space-4); margin-top: var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.puller-card__warn { margin: var(--space-2) 0 0; color: var(--color-danger); font-size: var(--fs-small); }
.dot { width: 8px; height: 8px; border-radius: 50%; flex: none; }
.dot--on { background: var(--color-success); }
.dot--off { background: var(--color-danger); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; }
</style>
