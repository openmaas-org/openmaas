<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * CreateEvalTaskDialog 创建评测任务 —— 对照评测模块 第 2 步
 *
 * 选择制品 + 在线推理实例 + 金标集，配置评测类型/打分方法/门禁阈值。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { PhInfo, PhWarning } from '@phosphor-icons/vue'
import { FormDialog } from '@/components/common'
import { listArtifacts, type Artifact } from '@/api/artifacts'
import { listInferences } from '@/api/inference'
import { createEvalTask, listEvalSets } from '@/api/eval'
import { useToast } from '@/composables/useToast'
import type { EvalMethod, EvalSet, EvalType, InferenceInstance } from '@/api/types'
import { tt } from '@/utils/i18nText'
import { useDraftFields } from '@/composables/useDraftForm'

const props = defineProps<{ visible: boolean; initialArtifactId?: string; lockArtifact?: boolean }>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success', taskId?: string): void
}>()

const toast = useToast()

const name = ref('')
const artifactId = ref('')
const inferenceInstanceId = ref('')
const evalSetId = ref('')
const evalType = ref<EvalType>('auto')
const method = ref<EvalMethod>('exact')
const threshold = ref(0.8)
const submitting = ref(false)
const touched = ref(false)
const draft = useDraftFields('create-evaltask', { name, artifactId, inferenceInstanceId, evalSetId, evalType, method, threshold })

const artifacts = ref<Artifact[]>([])
const inferences = ref<InferenceInstance[]>([])
const evalSets = ref<EvalSet[]>([])
const loadingOptions = ref(false)

const methods: EvalMethod[] = ['exact', 'contains', 'choice']

const nameError = computed(() => {
  if (!touched.value) return ''
  const n = name.value.trim()
  if (!n) return tt('createEvalTask.nameRequired', '请输入任务名称')
  if (n.length > 128) return tt('createEvalTask.nameRule', '名称不超过 128 字符')
  return ''
})
const runningInferences = computed(() => inferences.value.filter((item) => item.status === 'running'
  && (!artifactId.value || !item.artifactId || String(item.artifactId) === String(artifactId.value))))
const activeEvalSets = computed(() => evalSets.value.filter((item) => item.status !== 'archived'))
const stoppedForArtifact = computed(() => artifactId.value
  ? inferences.value.filter((item) => item.status !== 'running'
    && String(item.artifactId || '') === String(artifactId.value))
  : [])
const valid = computed(
  () => !!name.value.trim() && !nameError.value && !!artifactId.value && !!inferenceInstanceId.value && !!evalSetId.value
)

/** 根据制品生成默认任务名。 */
function defaultName(artifactIdValue: string): string {
  const artifact = artifacts.value.find((item) => String(item.id) === String(artifactIdValue))
  if (!artifact) return ''
  const safe = artifact.name.replace(/[^a-zA-Z0-9\u4e00-\u9fa5._-]+/g, '-').slice(0, 80)
  const date = new Date().toISOString().slice(0, 10).replace(/-/g, '')
  return `eval-${safe}-${date}`.slice(0, 128)
}

function applyDefaultName(): void {
  if (!name.value.trim() && artifactId.value) name.value = defaultName(artifactId.value)
}

async function loadOptions(): Promise<void> {
  loadingOptions.value = true
  try {
    const [a, i, s] = await Promise.all([
      listArtifacts({ page: 1, size: 200 }),
      listInferences({ page: 1, size: 200 }),
      listEvalSets({ page: 1, size: 200 })
    ])
    artifacts.value = a.items
    inferences.value = i.items
    evalSets.value = s.items
    if (props.initialArtifactId && !artifactId.value) artifactId.value = props.initialArtifactId
    applyDefaultName()
  } catch {
    /* 选项加载失败时保持空，提交前有必填校验兜底 */
  } finally {
    loadingOptions.value = false
  }
}

watch(artifactId, () => { if (!name.value.trim()) applyDefaultName() })

watch(
  () => props.visible,
  (open) => {
    if (open) {
      name.value = ''
      artifactId.value = ''
      inferenceInstanceId.value = ''
      evalSetId.value = ''
      evalType.value = 'auto'
      method.value = 'exact'
      threshold.value = 0.8
      touched.value = false
      submitting.value = false
      void loadOptions()
      draft.restore()
      if (props.initialArtifactId) artifactId.value = props.initialArtifactId
      inferenceInstanceId.value = ''
      evalSetId.value = ''
      window.addEventListener('keydown', onKey)
    } else {
      window.removeEventListener('keydown', onKey)
    }
  }
)

function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape') emit('close')
}
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))

async function submit(): Promise<void> {
  touched.value = true
  if (!valid.value) return
  submitting.value = true
  try {
    const created = await createEvalTask({
      name: name.value.trim(),
      artifactId: artifactId.value,
      inferenceInstanceId: inferenceInstanceId.value,
      evalSetId: evalSetId.value,
      evalType: evalType.value,
      method: method.value,
      threshold: threshold.value
    })
    draft.clear()
    toast.success(tt('createEvalTask.success', '评测任务已创建'))
    emit('success', created?.id ? String(created.id) : undefined)
  } catch (e) {
    toast.error((e as Error).message || tt('createEvalTask.error', '创建失败'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('createEvalTask.title', '创建评测任务')" :subtitle="tt('createEvalTask.subtitle', '选择制品、worker 和金标集，自动生成评测结果')" :busy="submitting" width="720px" @close="emit('close')">
          <div class="dialog__body">
            <section class="form-section">
              <h4 class="form-section__title">{{ tt('createEvalTask.basic', '基本信息') }}</h4>
            <label class="field">
              <span class="field__label">{{ tt('createEvalTask.name', '任务名称') }} *</span>
              <input v-model="name" class="field__control" :class="{ 'is-error': nameError }" placeholder="eval-finance-v1" @blur="touched = true" />
              <span v-if="nameError" class="field__error">{{ nameError }}</span>
            </label>
            </section>

            <section class="form-section">
              <h4 class="form-section__title">{{ tt('createEvalTask.target', '评测对象') }}</h4>
            <label class="field">
              <span class="field__label">{{ tt('createEvalTask.artifact', '模型制品') }} *</span>
              <select v-model="artifactId" class="field__control" :disabled="lockArtifact">
                <option value="" disabled>{{ loadingOptions ? '…' : tt('createEvalTask.selectArtifact', '请选择制品') }}</option>
                <option v-for="a in artifacts" :key="a.id" :value="a.id">{{ a.name }}</option>
              </select>
              <span v-if="!loadingOptions && artifacts.length === 0" class="field__hint">{{ tt('eval.noArtifacts', '暂无制品') }}</span>
            </label>

            <label class="field">
              <span class="field__label">{{ tt('createEvalTask.inference', '推理实例') }} *</span>
              <select v-model="inferenceInstanceId" class="field__control">
                <option value="" disabled>{{ loadingOptions ? '…' : tt('createEvalTask.selectInference', '请选择在线推理实例') }}</option>
                <option v-for="i in runningInferences" :key="i.id" :value="i.id">
                  {{ i.name }} · worker {{ i.nodeName || tt('createEvalTask.unassignedWorker', '未分配') }}
                </option>
              </select>
              <span v-if="!loadingOptions && runningInferences.length === 0" class="field__hint">{{ tt('eval.noInferences', '暂无运行中的推理实例') }}</span>
              <span class="field__hint field__hint--warning">
                <PhWarning :size="12" />{{ tt('createEvalTask.workerHint', '评测会占用所选 worker，期间可能影响该 worker 上的推理任务。') }}
              </span>
              <span v-if="stoppedForArtifact.length" class="field__hint">
                {{ tt('createEvalTask.stoppedInference', '该制品存在已停止的推理实例：') }}
                <RouterLink v-for="i in stoppedForArtifact" :key="i.id" :to="`/inference/${i.id}`" class="hint-link">
                  {{ i.name }} · worker {{ i.nodeName || tt('createEvalTask.unassignedWorker', '未分配') }}
                </RouterLink>
              </span>
            </label>

            <label class="field">
              <span class="field__label">{{ tt('createEvalTask.evalSet', '金标集') }} *</span>
              <select v-model="evalSetId" class="field__control">
                <option value="" disabled>{{ loadingOptions ? '…' : tt('createEvalTask.selectSet', '请选择金标集') }}</option>
                <option v-for="s in activeEvalSets" :key="s.id" :value="s.id">
                  {{ s.name }} · {{ s.rowCount ?? '—' }} {{ tt('createEvalTask.samples', '条') }} · {{ s.taskType || 'qa' }}
                </option>
              </select>
              <span v-if="!loadingOptions && activeEvalSets.length === 0" class="field__hint">
                {{ tt('eval.noSets', '暂无金标集，请先在「金标集」页注册') }}
                <RouterLink to="/eval?tab=sets" class="hint-link">{{ tt('createEvalTask.goSets', '前往金标集') }}</RouterLink>
              </span>
              <span v-else-if="!loadingOptions" class="field__hint">
                {{ tt('createEvalTask.setCount', '共 {count} 个可用金标集', { count: activeEvalSets.length }) }}
                <RouterLink to="/eval?tab=sets" class="hint-link">{{ tt('createEvalTask.manageSets', '管理金标集') }}</RouterLink>
              </span>
            </label>
            </section>

            <details class="advanced">
              <summary><PhInfo :size="14" />{{ tt('createEvalTask.advanced', '高级参数（可选）') }}</summary>
              <div class="advanced__body">
                <div class="advanced__row">
                  <span class="field__label">{{ tt('createEvalTask.evalType', '评测类型') }}</span>
                  <span class="field__static">{{ tt('evalType.auto', '自动评测') }}</span>
                  <span class="field__hint">{{ tt('createEvalTask.evalTypeHint', '当前固定自动调用推理 endpoint 生成并打分；人工/A-B 为后续能力。') }}</span>
                </div>
                <label class="field">
                  <span class="field__label">{{ tt('createEvalTask.method', '打分方法') }}</span>
                  <select v-model="method" class="field__control">
                    <option v-for="m in methods" :key="m" :value="m">{{ tt(`evalMethod.${m}`, m) }}</option>
                  </select>
                  <span class="field__hint">{{ tt('createEvalTask.methodHint', 'exact：完全一致；contains：输出包含答案；choice：取首个 A/B/C/D。') }}</span>
                </label>
                <label class="field">
                  <span class="field__label">{{ tt('createEvalTask.threshold', '门禁阈值') }}</span>
                  <input v-model.number="threshold" class="field__control" type="number" min="0" max="1" step="0.05" />
                  <span class="field__hint">{{ tt('createEvalTask.thresholdHint', '得分 ≥ 阈值时 gatePassed=true，建议先用 0.8。') }}</span>
                </label>
              </div>
            </details>
          </div>
          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button type="button" class="btn btn--primary" :disabled="submitting || !valid" @click="submit">
              {{ submitting ? tt('common.loading', '加载中...') : tt('createEvalTask.submit', '创建') }}
            </button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>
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
  width: 720px;
  max-width: calc(100vw - var(--space-8));
  max-height: calc(100vh - var(--space-8));
  display: flex;
  flex-direction: column;
  overflow: hidden;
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
.dialog__subtitle { color: var(--text-tertiary); font-size: var(--fs-small); }
.dialog__close {
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
}
.dialog__body {
  padding: var(--space-5);
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  overflow: auto;
  flex: 1;
}
.form-section { display: flex; flex-direction: column; gap: var(--space-3); padding: var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); }
.form-section__title { margin: 0 0 var(--space-1); font-size: var(--fs-body); }
.advanced { border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-3) var(--space-4); }
.advanced summary { display: flex; align-items: center; gap: 6px; cursor: pointer; color: var(--text-secondary); font-size: var(--fs-small); }
.advanced__body { display: flex; flex-direction: column; gap: var(--space-3); margin-top: var(--space-3); }
.advanced__row { display: flex; flex-direction: column; gap: 4px; }
.field__static { height: var(--control-height); display: flex; align-items: center; padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-hover); color: var(--text-primary); }
.field__hint--warning { display: flex; align-items: flex-start; gap: 4px; color: var(--color-warning); }
.grid3 {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr;
  gap: var(--space-3);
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
.field__hint {
  font-size: var(--fs-small);
  color: var(--text-tertiary);
}
.dialog__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border);
  background: var(--bg-elevated);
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
</style>
