<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * 训练配置校验对话框：逐步校验（浅层前端 + 深层后端可开关），流式追加结果，可复制。
 */
import { computed, ref, watch } from 'vue'
import { Modal } from '@/components/common'
import { PhCheckCircle, PhWarning, PhXCircle, PhCopy, PhArrowsClockwise, PhStop } from '@phosphor-icons/vue'
import { validateTrainingJob, type TrainingValidationIssue, type CreateTrainingJobBody, type HyperparamSpec } from '@/api/training'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  visible: boolean
  payload: CreateTrainingJobBody
  schema: Record<string, HyperparamSpec>
  context: { gpuCountMax: number; hasNodes: boolean; nodeFitFits?: boolean | null; runtimeAvailable?: boolean }
}>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'update:visible', v: boolean): void }>()

const toast = useToast()
const issues = ref<TrainingValidationIssue[]>([])
const running = ref(false)
const deep = ref(false)
const done = ref(false)
const stopped = ref(false)
let controller: AbortController | null = null

const errorCount = computed(() => issues.value.filter((i) => i.level === 'error').length)
const warnCount = computed(() => issues.value.filter((i) => i.level === 'warn').length)

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms))

/** 浅层（前端本地）校验项。 */
function shallowChecks(): TrainingValidationIssue[] {
  const p = props.payload
  const out: TrainingValidationIssue[] = []
  const ok = (step: string, message: string): TrainingValidationIssue => ({ step, level: 'ok', message })
  const err = (step: string, message: string): TrainingValidationIssue => ({ step, level: 'error', message })
  const warn = (step: string, message: string): TrainingValidationIssue => ({ step, level: 'warn', message })

  const name = (p.name || '').trim()
  out.push(name ? ok('name', tt('trainingWizard.check.nameLabel', '名称：{name}', { name })) : err('name', tt('trainingWizard.check.nameRequired', '任务名不能为空')))
  out.push(p.baseModelId ? ok('base_model', tt('trainingWizard.check.baseOk', '已选择基座模型')) : err('base_model', tt('trainingWizard.check.baseRequired', '请选择基座模型')))
  out.push(p.datasetId ? ok('dataset', tt('trainingWizard.check.datasetOk', '已选择数据集')) : err('dataset', tt('trainingWizard.check.datasetRequired', '请选择数据集')))

  // 超参 schema
  const hp = (p.hyperparams || {}) as Record<string, unknown>
  let hpErr = 0
  for (const [key, spec] of Object.entries(props.schema)) {
    const v = hp[key]
    if (spec.required && (v === undefined || v === null || v === '')) { hpErr++; continue }
    if (v === undefined || v === null || v === '') continue
    if (spec.type === 'number' || spec.type === 'integer') {
      const n = Number(v)
      if (Number.isNaN(n) || (spec.minimum !== undefined && n < spec.minimum) || (spec.maximum !== undefined && n > spec.maximum)) hpErr++
    } else if (spec.enum && !spec.enum.includes(v as never)) hpErr++
  }
  out.push(hpErr === 0 ? ok('hyperparams', tt('trainingWizard.check.hyperOk', '超参符合配方 schema')) : err('hyperparams', tt('trainingWizard.check.hyperErr', '{n} 个超参不符合配方 schema', { n: hpErr })))

  // 采样范围
  const sampling = hp.sampling as Record<string, { enabled?: boolean; mode?: string; ratio?: number; count?: number }> | undefined
  let sErr = 0
  if (sampling && typeof sampling === 'object') {
    for (const split of Object.keys(sampling)) {
      const s = sampling[split]
      if (!s?.enabled) continue
      if (s.mode === 'count' ? !(Number(s.count) > 0) : !(Number(s.ratio) > 0 && Number(s.ratio) <= 1)) sErr++
    }
  }
  out.push(sErr === 0 ? ok('sampling', tt('trainingWizard.check.samplingOk', '采样参数范围合法')) : err('sampling', tt('trainingWizard.check.samplingErr', '采样比例/条数越界')))

  // 卡数上限
  const gc = Number(p.gpuCount || 0)
  out.push(gc <= props.context.gpuCountMax ? ok('gpu_count', tt('trainingWizard.check.gpuOk', 'GPU 卡数 {gc} ≤ 上限 {max}', { gc, max: props.context.gpuCountMax })) : err('gpu_count', tt('trainingWizard.check.gpuErr', 'GPU 卡数 {gc} 超过上限 {max}', { gc, max: props.context.gpuCountMax })))

  // 输出
  const on = (p.outputName || '').trim()
  if (on && !/^[A-Za-z0-9._-]+$/.test(on)) out.push(err('output_name', tt('trainingWizard.check.outputNameInvalid', '输出名仅允许 [A-Za-z0-9._-]')))
  else out.push(ok('output_name', on ? tt('trainingWizard.check.outputName', '输出名：{name}', { name: on }) : tt('trainingWizard.check.outputNameDefault', '输出名将使用默认')))
  const op = (p.outputPath || '').trim()
  if (op && (op.startsWith('/') || op.includes('..') || !/^[A-Za-z0-9._/-]+$/.test(op))) out.push(err('output_path', tt('trainingWizard.check.outputPathInvalid', '输出路径须为相对子路径')))
  else if (op) out.push(ok('output_path', tt('trainingWizard.check.outputPath', '输出子路径：{path}', { path: op })))
  else out.push(ok('output_path', tt('trainingWizard.check.outputPathNone', '未指定输出子路径')))

  // 节点/镜像
  out.push(props.context.hasNodes ? ok('online_node', tt('trainingWizard.check.nodeOk', '存在在线计算节点')) : warn('online_node', tt('trainingWizard.check.nodeWarn', '当前无在线计算节点（容器化下发可能失败）')))
  if (props.context.runtimeAvailable === false) out.push(warn('runtime_image', tt('trainingWizard.check.runtimeWarn', '默认运行时镜像在本地 registry 不可达，可构建或换选')))
  else if (props.context.runtimeAvailable) out.push(ok('runtime_image', tt('trainingWizard.check.runtimeOk', '运行时镜像可达')))
  if (props.context.nodeFitFits === false) out.push(warn('node_fit', tt('trainingWizard.check.nodeFitWarn', '所选节点可能无法承载该模型')))
  return out
}

async function start(): Promise<void> {
  running.value = true
  done.value = false
  stopped.value = false
  issues.value = []
  controller = new AbortController()
  const shallow = shallowChecks()
  for (const it of shallow) {
    if (stopped.value) break
    issues.value = [...issues.value, it]
    await sleep(120)
  }
  if (deep.value && !stopped.value) {
    try {
      const deepIssues = await validateTrainingJob(props.payload, controller.signal)
      for (const it of deepIssues) {
        if (stopped.value) break
        issues.value = [...issues.value, it]
        await sleep(120)
      }
    } catch (e) {
      if (!stopped.value) {
        issues.value = [...issues.value, { step: 'deep', level: 'error', message: (e as Error).message }]
      }
    }
  }
  running.value = false
  done.value = true
}

/** 停止/取消正在进行的校验（中断请求，保留已得结果）。 */
function stop(): void {
  stopped.value = true
  try { controller?.abort() } catch { /* ignore */ }
  running.value = false
  done.value = true
}

watch(() => props.visible, (v) => { if (v) void start() })
watch(deep, () => { /* 深度开关仅切换，不自动校验；由「重新校验」触发 */ })

function levelIcon(level: string) {
  if (level === 'error') return PhXCircle
  if (level === 'warn') return PhWarning
  return PhCheckCircle
}
function lineText(i: TrainingValidationIssue): string {
  return `[${i.level}] ${i.step}: ${i.message}`
}
async function copyAll(): Promise<void> {
  await navigator.clipboard.writeText(issues.value.map(lineText).join('\n'))
  toast.success(tt('trainingWizard.validate.copied', '已复制校验结果'))
}
async function copyLine(i: TrainingValidationIssue): Promise<void> {
  await navigator.clipboard.writeText(lineText(i))
  toast.success(tt('trainingWizard.validate.copiedOne', '已复制该条'))
}
function close(): void {
  emit('update:visible', false)
  emit('close')
}
</script>

<template>
  <Modal :visible="visible" :title="tt('trainingWizard.validate.title', '校验训练配置')" size="lg" @close="close">
    <div class="val">
      <div class="val__bar">
        <label class="val__deep">
          <input v-model="deep" type="checkbox" />
          {{ tt('trainingWizard.validate.deep', '深度校验（调用后端护栏）') }}
          <span class="muted">{{ tt('trainingWizard.validate.deepHint', '切换后点「重新校验」执行') }}</span>
        </label>
        <div class="val__spacer" />
        <span v-if="running" class="val__running">{{ tt('common.loading', '校验中…') }}</span>
        <button v-if="running" class="btn btn--sm" type="button" @click="stop"><PhStop :size="13" weight="fill" /> {{ tt('trainingWizard.validate.stop', '停止') }}</button>
        <span v-else-if="done" class="val__sum">
          <span class="val__ok">{{ tt('trainingWizard.validate.pass', '通过 {n}', { n: issues.length - errorCount - warnCount }) }}</span>
          <span v-if="warnCount" class="val__warn">{{ tt('trainingWizard.validate.warn', '警告 {n}', { n: warnCount }) }}</span>
          <span v-if="errorCount" class="val__err">{{ tt('trainingWizard.validate.err', '错误 {n}', { n: errorCount }) }}</span>
        </span>
      </div>
      <ul class="val__list">
        <li v-for="(i, idx) in issues" :key="idx" class="val__item" :class="`is-${i.level}`">
          <component :is="levelIcon(i.level)" :size="15" weight="fill" class="val__icon" />
          <span class="val__step">{{ i.step }}</span>
          <span class="val__msg">{{ i.message }}</span>
          <span v-if="i.code" class="val__code">#{{ i.code }}</span>
          <button class="val__copy" type="button" :title="tt('trainingWizard.validate.copyOne', '复制该条')" @click="copyLine(i)">
            <PhCopy :size="13" />
          </button>
        </li>
        <li v-if="!issues.length" class="val__empty">{{ tt('trainingWizard.validate.empty', '尚未产生校验结果') }}</li>
      </ul>
    </div>
    <template #footer>
      <button class="btn" type="button" @click="close">{{ tt('common.close', '关闭') }}</button>
      <button class="btn" type="button" :disabled="running" @click="start"><PhArrowsClockwise :size="14" /> {{ tt('trainingWizard.validate.revalidate', '重新校验') }}</button>
      <button class="btn btn--primary" type="button" :disabled="!issues.length" @click="copyAll"><PhCopy :size="14" /> {{ tt('trainingWizard.validate.copyAll', '复制全部') }}</button>
    </template>
  </Modal>
</template>

<style scoped>
.val { font-size: var(--fs-small); }
.val__bar { display: flex; align-items: center; gap: var(--space-2); margin-bottom: var(--space-2); }
.val__deep { display: inline-flex; align-items: center; gap: 4px; color: var(--text-secondary); }
.val__spacer { flex: 1; }
.val__running { color: var(--text-tertiary); }
.val__sum { display: inline-flex; gap: 10px; }
.val__ok { color: var(--color-success); }
.val__warn { color: var(--color-warning); }
.val__err { color: var(--color-danger); }
.val__list { list-style: none; margin: 0; padding: 0; max-height: 52vh; overflow: auto; }
.val__item { display: flex; align-items: center; gap: 8px; padding: 6px 8px; border-radius: 6px; }
.val__item.is-ok { color: var(--color-success); }
.val__item.is-warn { color: var(--color-warning); }
.val__item.is-error { color: var(--color-danger); }
.val__icon { flex: 0 0 auto; }
.val__step { min-width: 130px; font-family: ui-monospace, monospace; color: var(--text-secondary); }
.val__msg { flex: 1; color: var(--text-primary); }
.val__code { color: var(--text-tertiary); }
.val__copy { border: 0; background: none; color: var(--text-tertiary); cursor: pointer; }
.val__copy:hover { color: var(--color-primary); }
.val__empty { padding: 10px; color: var(--text-tertiary); }
</style>
