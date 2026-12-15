<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** DeployComponentDialog 组件部署弹窗（目录化镜像/版本、资源校验、高级配置、结果确认）。 */
import { computed, ref, watch } from 'vue'
import {
  deployComponent, listComponentImageCatalog, listComponentPresets,
  type ComponentCatalogItem, type ComponentPreset
} from '@/api/components'
import { listNodes } from '@/api/nodes'
import type { ComponentDeployBody, Node } from '@/api/nodes'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import { useDraftForm } from '@/composables/useDraftForm'
import { roleIcon, roleLabel, roleLabelEn } from '@/utils/componentRole'
import { FormDialog } from '@/components/common'

const props = defineProps<{ visible: boolean; nodeId?: string | null }>()
const emit = defineEmits<{ (e: 'update:visible', v: boolean): void; (e: 'deployed'): void }>()

const toast = useToast()
const submitting = ref(false)
const presets = ref<ComponentPreset[]>([])
const nodes = ref<Node[]>([])
const catalog = ref<ComponentCatalogItem[]>([])
const advanced = ref(false)

const roleOptions = computed(() => catalog.value.length
  ? catalog.value.map((c) => ({ value: c.role, label: `${c.nameZh || roleLabel(c.role)} · ${c.nameEn || roleLabelEn(c.role)}` }))
  : ['image-builder', 'model-server', 'model-trainer', 'model-compressor', 'dataset-importer', 'model-puller', 'inference-worker']
    .map((r) => ({ value: r, label: `${roleLabel(r)} · ${roleLabelEn(r)}` })))

const form = ref({
  nodeId: props.nodeId || '',
  role: 'model-server',
  name: 'model-server',
  image: 'maas/model-server',
  tag: '0.1.0',
  replicas: 1,
  containerPort: 8000,
  cpu: 4,
  memory: 8192,
  gpuCount: 0,
  env: {} as Record<string, string>,
  volumesText: '',
  restartPolicy: 'unless-stopped',
  logLevel: 'INFO'
})
const draftEnabled = ref(false)
const draft = useDraftForm('deploy-component', form, draftEnabled)

const fixedNode = computed(() => !!(props.nodeId && props.nodeId.length))
const selectedNode = computed(() => nodes.value.find((n) => n.nodeId === (props.nodeId || form.value.nodeId)))
const nodeCpu = computed(() => Number(selectedNode.value?.env?.cpuCores || 0))
const nodeMemMib = computed(() => Math.floor(Number(selectedNode.value?.env?.memTotalBytes || 0) / 1024 / 1024))
const nodeGpu = computed(() => selectedNode.value?.env?.gpus?.length ?? selectedNode.value?.gpuCount ?? 0)
const catalogItem = computed(() => catalog.value.find((c) => c.role === form.value.role))
const versions = computed(() => catalogItem.value?.versions || [form.value.tag])
const volumes = computed(() => form.value.volumesText.split('\n').map((s) => s.trim()).filter(Boolean))
const resourceIssues = computed(() => {
  const issues: string[] = []
  if (nodeCpu.value && form.value.cpu > nodeCpu.value) issues.push(tt('node.res.cpuExceed', `CPU 超过节点 ${nodeCpu.value} 核`))
  if (nodeMemMib.value && form.value.memory > nodeMemMib.value) issues.push(tt('node.res.memExceed', `内存超过节点 ${nodeMemMib.value}MiB`))
  if (form.value.gpuCount > 0 && nodeGpu.value <= 0) issues.push(tt('node.res.noGpu', '节点无可用 GPU'))
  else if (nodeGpu.value && form.value.gpuCount > nodeGpu.value) issues.push(tt('node.res.gpuExceed', `GPU 超过节点 ${nodeGpu.value} 张`))
  return issues
})
const canSubmit = computed(() => !submitting.value && !!form.value.name.trim() && !!form.value.image.trim() && resourceIssues.value.length === 0)

async function loadMeta(): Promise<void> {
  try {
    const tasks: Promise<unknown>[] = []
    if (!presets.value.length) tasks.push(listComponentPresets().then((r) => { presets.value = r }))
    if (!nodes.value.length) tasks.push(listNodes().then((r) => { nodes.value = r }))
    if (!catalog.value.length) tasks.push(listComponentImageCatalog().then((r) => { catalog.value = r }))
    await Promise.all(tasks)
  } catch { /* ignore */ }
}

function defaultName(): string {
  // 规范：<role>-<4位小写十六进制>（短、好记、占位少）
  const suffix = Math.floor(Math.random() * 0x10000).toString(16).padStart(4, '0')
  return `${form.value.role}-${suffix}`
}

function applyRole(role: string, resetName = true): void {
  const c = catalog.value.find((x) => x.role === role)
  const p = presets.value.find((x) => x.role === role)
  if (c) {
    form.value.image = c.repository
    form.value.tag = c.defaultTag || c.versions[0] || form.value.tag
  } else if (p) {
    form.value.image = p.image
    form.value.tag = p.tag
  }
  if (p) {
    form.value.env = { ...(p.env || {}) }
    form.value.volumesText = (p.volumes || []).join('\n')
    form.value.cpu = Number(p.resources?.cpu ?? form.value.cpu)
    form.value.memory = Number(p.resources?.memoryMib ?? form.value.memory)
    form.value.gpuCount = Number(p.resources?.gpuCount ?? 0)
  }
  if (resetName) form.value.name = defaultName()
}

watch(() => form.value.role, (r) => applyRole(r, true))
watch(() => form.value.nodeId, () => { if (!fixedNode.value) form.value.name = defaultName() })

watch(() => props.visible, (open) => {
  if (!open) return
  form.value.nodeId = props.nodeId || ''
  draftEnabled.value = false
  void loadMeta().then(() => {
    applyRole(form.value.role, true)
    draft.restore()
    if (!props.nodeId) { form.value.nodeId = '' }
    draftEnabled.value = true
  })
})

function close(): void { emit('update:visible', false) }

async function submit(): Promise<void> {
  if (!canSubmit.value) return
  const targetNode = props.nodeId || form.value.nodeId
  if (!targetNode) { toast.error(tt('node.deploySelectNode', '请选择目标节点')); return }
  if (resourceIssues.value.length) { toast.error(resourceIssues.value[0]); return }
  submitting.value = true
  try {
    const body: ComponentDeployBody = {
      role: form.value.role,
      name: form.value.name,
      image: form.value.image,
      tag: form.value.tag,
      replicas: form.value.replicas,
      env: form.value.env,
      volumes: volumes.value,
      ports: form.value.role === 'image-builder' ? [] : [{ name: 'http', containerPort: form.value.containerPort, protocol: 'tcp' }],
      resources: { cpu: form.value.cpu, memory: form.value.memory, gpuCount: form.value.gpuCount },
      restartPolicy: form.value.restartPolicy,
      logLevel: form.value.logLevel
    }
    // 异步部署：仅提交（wait=false），立即关闭对话框，由后台执行
    await deployComponent(targetNode, body, false)
    toast.success(tt('node.deploySubmitted', '部署已提交，后台执行中'))
    draft.clear()
    emit('deployed')
    close()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="overlay" @mousedown.self="close">
      <FormDialog :title="`${tt('node.deploy', '部署组件')}${props.nodeId ? ' · ' + props.nodeId : ''}`" :busy="submitting" @close="close">
        <div class="dialog__body">
        <label v-if="!fixedNode" class="field"><span>{{ tt('node.target', '目标节点') }}</span>
          <select v-model="form.nodeId" class="control">
            <option value="">{{ tt('node.deploySelectNode', '请选择节点') }}</option>
            <option v-for="n in nodes" :key="n.nodeId" :value="n.nodeId">
              {{ n.hostname || n.nodeId }} · {{ n.architecture || n.env?.arch || '?' }} · {{ n.vendor || 'cpu' }}
            </option>
          </select>
        </label>

        <label class="field"><span>{{ tt('node.comp.role', '组件类型') }}</span>
          <div class="role-row">
            <component :is="roleIcon(form.role)" :size="18" />
            <select v-model="form.role" class="control">
              <option v-for="r in roleOptions" :key="r.value" :value="r.value">{{ r.label }}</option>
            </select>
          </div>
        </label>

        <label class="field"><span>{{ tt('node.comp.name', '实例名') }}</span><input v-model="form.name" class="control" disabled :title="tt('node.nameAuto', '自动生成，不可修改')" /></label>

        <div class="grid">
          <label class="field"><span>{{ tt('node.comp.image', '镜像（本地仓）') }}</span><input v-model="form.image" class="control mono" readonly /></label>
          <label class="field"><span>{{ tt('node.comp.version', '版本') }}</span>
            <select v-model="form.tag" class="control">
              <option v-for="v in versions" :key="v" :value="v">{{ v }}</option>
            </select>
          </label>
        </div>
        <p class="muted mono">{{ form.image }}:{{ form.tag }}<span v-if="!catalog.length"> · {{ tt('node.catalogFallback', '目录不可达，使用默认') }}</span></p>

        <div class="grid">
          <label class="field"><span>CPU ({{ tt('node.comp.cores', '核') }}<em v-if="nodeCpu"> / {{ nodeCpu }}</em>)</span><input v-model.number="form.cpu" type="number" min="0" step="0.5" class="control" /></label>
          <label class="field"><span>{{ tt('node.comp.memory', '内存(MB)') }}<em v-if="nodeMemMib"> / {{ nodeMemMib }}</em></span><input v-model.number="form.memory" type="number" min="0" step="128" class="control" /></label>
        </div>
        <div class="grid">
          <label class="field"><span>{{ tt('node.comp.gpu', 'GPU 卡数') }}<em v-if="nodeGpu"> / {{ nodeGpu }}</em></span><input v-model.number="form.gpuCount" type="number" min="0" class="control" /></label>
          <label v-if="form.role !== 'image-builder'" class="field"><span>{{ tt('node.comp.port', '容器端口') }}</span><input v-model.number="form.containerPort" type="number" class="control" /></label>
        </div>
        <p v-if="resourceIssues.length" class="issue">{{ resourceIssues[0] }}</p>

        <button class="link adv-toggle" type="button" @click="advanced = !advanced">
          {{ advanced ? '▾' : '▸' }} {{ tt('node.advanced', '高级配置') }}
        </button>
        <div v-if="advanced" class="advanced">
          <label class="field"><span>{{ tt('node.comp.volumes', '挂载卷（每行一条）') }}</span>
            <textarea v-model="form.volumesText" class="control area" rows="2" /></label>
          <div class="grid">
            <label class="field"><span>{{ tt('node.comp.restartPolicy', '重启策略') }}</span>
              <select v-model="form.restartPolicy" class="control">
                <option value="unless-stopped">unless-stopped</option>
                <option value="always">always</option>
                <option value="on-failure">on-failure</option>
                <option value="no">no</option>
              </select>
            </label>
            <label class="field"><span>{{ tt('node.comp.logLevel', '日志级别') }}</span>
              <select v-model="form.logLevel" class="control">
                <option v-for="l in ['DEBUG', 'INFO', 'WARN', 'ERROR']" :key="l" :value="l">{{ l }}</option>
              </select>
            </label>
          </div>
          <label class="field"><span>{{ tt('node.comp.env', '环境变量') }}</span>
            <textarea :value="Object.entries(form.env).map(([k, v]) => `${k}=${v}`).join('\n')" class="control area" rows="3"
              @input="($event) => { form.env = Object.fromEntries(($event.target as HTMLTextAreaElement).value.split('\n').filter((l) => l.trim()).map((l) => { const i = l.indexOf('='); return i > 0 ? [l.slice(0, i).trim(), l.slice(i + 1)] : [l.trim(), ''] })) }" />
          </label>
        </div>
        </div>

        <template #footer>
          <button class="btn" type="button" @click="close">{{ tt('common.cancel', '取消') }}</button>
          <button class="btn btn--primary" type="button" :disabled="!canSubmit" @click="submit">
            {{ submitting ? tt('node.deploying', '部署中…') : tt('node.deployConfirm', '确认部署') }}
          </button>
        </template>
      </FormDialog>
    </div>
  </Teleport>
</template>

<style scoped>
.overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog { width: 560px; max-height: calc(100vh - 32px); overflow: auto; background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-3); }
.dialog__title { margin: 0; font-size: var(--fs-h3); }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-2); }
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.field em { font-style: normal; color: var(--text-tertiary); }
.grid { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); }
.role-row { display: flex; align-items: center; gap: var(--space-2); color: var(--text-primary); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.area { height: auto; padding: var(--space-2) var(--space-3); font-family: var(--font-mono, monospace); resize: vertical; }
.mono { font-family: var(--font-mono, monospace); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.muted { color: var(--text-secondary); font-size: var(--fs-small); word-break: break-all; margin: 0; }
.issue { color: var(--color-danger); font-size: var(--fs-small); margin: 0; }
.adv-toggle { align-self: flex-start; }
.advanced { display: flex; flex-direction: column; gap: var(--space-3); }
</style>
