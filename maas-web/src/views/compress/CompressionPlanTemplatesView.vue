<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 压缩方案模板管理：列表、发布/归档、从模板实例化。 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowLeft, PhPlus } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { listArtifacts, type Artifact } from '@/api/artifacts'
import { listBaseModels } from '@/api/baseModels'
import { listDatasets } from '@/api/datasets'
import {
  archiveCompressionPlanTemplate,
  instantiateCompressionPlanTemplate,
  listCompressionPlanTemplateVersions,
  listCompressionPlanTemplates,
  approveCompressionPlanTemplate,
  rejectCompressionPlanTemplate,
  rollbackCompressionPlanTemplate,
  submitReviewCompressionPlanTemplate,
  type CompressionPlanTemplate,
  type CompressionPlanTemplateVersion
} from '@/api/compressionPlanTemplates'
import type { BaseModel, Dataset } from '@/api/types'
import { tt } from '@/utils/i18nText'
import { canManage, isPlatformAdmin } from '@/utils/authRole'

const router = useRouter()
const toast = useToast()
const templates = ref<CompressionPlanTemplate[]>([])
const artifacts = ref<Artifact[]>([])
const baseModels = ref<BaseModel[]>([])
const datasets = ref<Dataset[]>([])
const loading = ref(true)
const submitting = ref(false)
const dialogVisible = ref(false)
const selected = ref<CompressionPlanTemplate | null>(null)
const name = ref('')
const sourceType = ref<'artifact' | 'model'>('artifact')
const sourceId = ref('')
const calibrationDatasetId = ref('')
const historyVisible = ref(false)
const historyTemplate = ref<CompressionPlanTemplate | null>(null)
const versions = ref<CompressionPlanTemplateVersion[]>([])
const historyLoading = ref(false)
const canManageTemplates = computed(() => canManage())
const canApproveTemplates = computed(() => isPlatformAdmin())
const leftVersion = ref<number | undefined>()
const rightVersion = ref<number | undefined>()

/** 版本定义格式化。 */
function pretty(value: unknown): string {
  return JSON.stringify(value ?? {}, null, 2)
}

/** 简单行级 diff：same/add/del。 */
function lineDiff(left: string, right: string): Array<{ type: string; text: string }> {
  const a = left.split('\n')
  const b = right.split('\n')
  const dp = Array.from({ length: a.length + 1 }, () => new Array<number>(b.length + 1).fill(0))
  for (let i = a.length - 1; i >= 0; i--) {
    for (let j = b.length - 1; j >= 0; j--) {
      dp[i][j] = a[i] === b[j] ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1])
    }
  }
  const out: Array<{ type: string; text: string }> = []
  let i = 0
  let j = 0
  while (i < a.length && j < b.length) {
    if (a[i] === b[j]) {
      out.push({ type: 'same', text: a[i++] }); j++
    } else if (dp[i + 1][j] >= dp[i][j + 1]) {
      out.push({ type: 'del', text: a[i++] })
    } else {
      out.push({ type: 'add', text: b[j++] })
    }
  }
  while (i < a.length) out.push({ type: 'del', text: a[i++] })
  while (j < b.length) out.push({ type: 'add', text: b[j++] })
  return out
}

const leftVersionData = computed(() => versions.value.find((v) => v.version === leftVersion.value))
const rightVersionData = computed(() => versions.value.find((v) => v.version === rightVersion.value))
const diffLines = computed(() => lineDiff(pretty(leftVersionData.value?.definition),
  pretty(rightVersionData.value?.definition)))

async function openHistory(t: CompressionPlanTemplate): Promise<void> {
  historyTemplate.value = t
  historyVisible.value = true
  historyLoading.value = true
  try {
    versions.value = await listCompressionPlanTemplateVersions(t.id)
    const sorted = [...versions.value].sort((a, b) => b.version - a.version)
    rightVersion.value = sorted[0]?.version
    leftVersion.value = sorted[1]?.version ?? sorted[0]?.version
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    historyLoading.value = false
  }
}

async function rollbackVersion(version: number): Promise<void> {
  if (!historyTemplate.value) return
  if (!window.confirm(tt('compressTemplate.rollbackConfirm', '回滚 v{version} 为新的草稿？', { version }))) return
  try {
    await rollbackCompressionPlanTemplate(historyTemplate.value.id, version)
    toast.success(tt('compressTemplate.rolledBack', '已回滚为新的草稿版本'))
    historyVisible.value = false
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function load(): Promise<void> {
  loading.value = true
  try {
    const [t, a, m, d] = await Promise.all([
      listCompressionPlanTemplates(),
      listArtifacts({ page: 1, size: 200, status: 'available' }).catch(() => ({ items: [] as Artifact[] })),
      listBaseModels({ page: 1, size: 200, status: 'available' }).catch(() => ({ items: [] as BaseModel[] })),
      listDatasets({ page: 1, size: 200, status: 'ready' }).catch(() => ({ items: [] as Dataset[] }))
    ])
    templates.value = t
    artifacts.value = a.items.filter((item) => (item.format || '').toLowerCase() !== 'gguf'
      && item.artifactType !== 'adapter')
    baseModels.value = m.items
    datasets.value = d.items
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 提交审核。 */
async function submitReview(t: CompressionPlanTemplate): Promise<void> {
  try {
    await submitReviewCompressionPlanTemplate(t.id)
    toast.success(tt('compressTemplate.submitted', '已提交审核'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 审核通过。 */
async function approve(t: CompressionPlanTemplate): Promise<void> {
  try {
    await approveCompressionPlanTemplate(t.id)
    toast.success(tt('compressTemplate.approved', '模板已通过'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 审核驳回。 */
async function reject(t: CompressionPlanTemplate): Promise<void> {
  const note = window.prompt(tt('compressTemplate.rejectNote', '驳回原因（可选）'), '')
  try {
    await rejectCompressionPlanTemplate(t.id, note || undefined)
    toast.success(tt('compressTemplate.rejected', '模板已驳回'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function archive(t: CompressionPlanTemplate): Promise<void> {
  if (!window.confirm(tt('compressTemplate.archiveConfirm', '确定归档该模板？'))) return
  try {
    await archiveCompressionPlanTemplate(t.id)
    toast.success(tt('compressTemplate.archived', '模板已归档'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function openInstantiate(t: CompressionPlanTemplate): void {
  selected.value = t
  name.value = `${t.name}-instance`
  sourceType.value = 'artifact'
  sourceId.value = ''
  calibrationDatasetId.value = ''
  dialogVisible.value = true
}

async function instantiate(): Promise<void> {
  if (!selected.value || !name.value.trim() || !sourceId.value) {
    toast.error(tt('compressTemplate.required', '请填写方案名并选择源'))
    return
  }
  submitting.value = true
  try {
    const plan = await instantiateCompressionPlanTemplate(selected.value.id, {
      name: name.value.trim(),
      sourceArtifactId: sourceType.value === 'artifact' ? sourceId.value : undefined,
      sourceModelId: sourceType.value === 'model' ? sourceId.value : undefined,
      calibrationDatasetId: calibrationDatasetId.value || undefined
    })
    toast.success(tt('compressTemplate.instantiated', '方案已创建'))
    void router.push(`/compress/plans/${plan.plan.id}/edit`)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    submitting.value = false
  }
}

const sourceOptions = (): Array<{ id: string; name: string }> =>
  sourceType.value === 'artifact' ? artifacts.value : baseModels.value

onMounted(load)
</script>

<template>
  <div>
    <PageHeader :title="tt('compressTemplate.title', '方案模板')"
      :subtitle="tt('compressTemplate.subtitle', '内置/自定义 DAG 模板，绑定源后实例化')">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/compress')"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
      </template>
    </PageHeader>

    <section class="panel">
      <div v-if="loading" class="hint">{{ tt('common.loading', '加载中...') }}</div>
      <table v-else class="q-table">
        <thead><tr>
          <th>{{ tt('compressTemplate.name', '名称') }}</th>
          <th>{{ tt('compressTemplate.scope', '范围') }}</th>
          <th>{{ tt('common.status', '状态') }}</th>
          <th>v</th>
          <th>{{ tt('compressTemplate.usage', '使用') }}</th>
          <th>{{ tt('common.actions', '操作') }}</th>
        </tr></thead>
        <tbody>
          <tr v-for="t in templates" :key="t.id">
            <td><strong>{{ t.name }}</strong><div class="hint mono">{{ t.code }}</div></td>
            <td>{{ t.scope }}</td>
            <td><span class="chip">{{ t.status }}</span></td>
            <td>{{ t.version }}</td>
            <td>{{ t.usageCount ?? 0 }}</td>
            <td class="actions">
              <button v-if="t.status === 'published'" class="link" type="button" @click="openInstantiate(t)">{{ tt('compressTemplate.instantiate', '实例化') }}</button>
              <button class="link" type="button" @click="openHistory(t)">{{ tt('compressTemplate.history', '历史') }}</button>
              <button v-if="canManageTemplates && t.scope === 'TENANT' && t.status === 'draft'" class="link" type="button" @click="submitReview(t)">{{ tt('compressTemplate.submitReview', '提交审核') }}</button>
              <button v-if="canApproveTemplates && t.scope === 'TENANT' && t.status === 'reviewing'" class="link" type="button" @click="approve(t)">{{ tt('compressTemplate.approve', '通过') }}</button>
              <button v-if="canApproveTemplates && t.scope === 'TENANT' && t.status === 'reviewing'" class="link link--danger" type="button" @click="reject(t)">{{ tt('compressTemplate.reject', '驳回') }}</button>
              <button v-if="canManageTemplates && t.scope === 'TENANT' && t.status !== 'archived'" class="link link--danger" type="button" @click="archive(t)">{{ tt('compressTemplate.archive', '归档') }}</button>
            </td>
          </tr>
          <tr v-if="!templates.length"><td colspan="6" class="hint">{{ tt('compressTemplate.empty', '暂无模板') }}</td></tr>
        </tbody>
      </table>
    </section>

    <div v-if="dialogVisible" class="overlay" @mousedown.self="dialogVisible = false">
      <section class="dialog panel">
        <h3>{{ tt('compressTemplate.instantiateTitle', '从模板实例化') }}</h3>
        <label class="field"><span>{{ tt('compressTemplate.planName', '方案名称') }}</span><input v-model="name" class="field__control"></label>
        <label class="field"><span>{{ tt('compressTemplate.sourceType', '源类型') }}</span>
          <select v-model="sourceType" class="field__control"><option value="artifact">artifact</option><option value="model">model</option></select>
        </label>
        <label class="field"><span>{{ tt('compressTemplate.source', '源') }}</span>
          <select v-model="sourceId" class="field__control">
            <option value="">{{ tt('compressTemplate.select', '请选择') }}</option>
            <option v-for="item in sourceOptions()" :key="item.id" :value="String(item.id)">{{ item.name }}</option>
          </select>
        </label>
        <label class="field"><span>{{ tt('compressTemplate.calibration', '校准集') }}</span>
          <select v-model="calibrationDatasetId" class="field__control">
            <option value="">{{ tt('compressTemplate.notNeeded', '不需要/稍后编辑') }}</option>
            <option v-for="d in datasets" :key="d.id" :value="String(d.id)">{{ d.name }}</option>
          </select>
        </label>
        <div class="dialog__actions">
          <button class="btn" type="button" @click="dialogVisible = false">{{ tt('common.cancel', '取消') }}</button>
          <button class="btn btn--primary" type="button" :disabled="submitting" @click="instantiate"><PhPlus :size="15" />{{ tt('compressTemplate.create', '创建方案') }}</button>
        </div>
      </section>
    </div>

    <div v-if="historyVisible" class="overlay" @mousedown.self="historyVisible = false">
      <section class="dialog panel history-dialog">
        <div class="history-head">
          <h3>{{ tt('compressTemplate.historyTitle', '版本历史') }} · {{ historyTemplate?.name }}</h3>
          <button class="btn" type="button" @click="historyVisible = false">{{ tt('common.close', '关闭') }}</button>
        </div>
        <div v-if="historyLoading" class="hint">{{ tt('common.loading', '加载中...') }}</div>
        <template v-else>
          <div class="version-list">
            <div v-for="v in versions" :key="v.id" class="version-row">
              <strong>v{{ v.version }}</strong>
              <span class="hint">{{ v.createdAt || '—' }}</span>
              <span v-if="v.publishedAt" class="chip">{{ tt('compressTemplate.published', '已发布') }}</span>
              <span class="version-actions">
                <button class="link" type="button" @click="leftVersion = v.version">{{ tt('compressTemplate.compareLeft', '左侧') }}</button>
                <button class="link" type="button" @click="rightVersion = v.version">{{ tt('compressTemplate.compareRight', '右侧') }}</button>
                <button v-if="canManageTemplates && historyTemplate?.scope === 'TENANT' && historyTemplate?.status !== 'archived'"
                  class="link link--danger" type="button" @click="rollbackVersion(v.version)">{{ tt('compressTemplate.rollback', '回滚') }}</button>
              </span>
            </div>
          </div>
          <div class="compare-head">
            <label class="field"><span>{{ tt('compressTemplate.left', '对比左侧') }}</span>
              <select v-model.number="leftVersion" class="field__control">
                <option v-for="v in versions" :key="v.id" :value="v.version">v{{ v.version }}</option>
              </select>
            </label>
            <label class="field"><span>{{ tt('compressTemplate.right', '对比右侧') }}</span>
              <select v-model.number="rightVersion" class="field__control">
                <option v-for="v in versions" :key="v.id" :value="v.version">v{{ v.version }}</option>
              </select>
            </label>
          </div>
          <pre class="diff"><code><span v-for="(line, index) in diffLines" :key="index"
            :class="`diff__line is-${line.type}`">{{ line.type === 'add' ? '+ ' : line.type === 'del' ? '- ' : '  ' }}{{ line.text }}</span></code></pre>
        </template>
      </section>
    </div>
  </div>
</template>

<style scoped>
.table-wrap { overflow-x: auto; }
.q-table { width: 100%; border-collapse: collapse; min-width: 620px; }
.q-table th, .q-table td { padding: 8px; border-bottom: 1px solid var(--border); text-align: left; }
.chip { padding: 1px 6px; border: 1px solid var(--border); border-radius: var(--radius-sm); font-size: var(--fs-small); }
.actions { display: flex; gap: 8px; flex-wrap: wrap; }
.field { display: flex; flex-direction: column; gap: 4px; margin-bottom: 10px; font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { padding: 6px 8px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.overlay { position: fixed; inset: 0; z-index: 80; display: grid; place-items: center; background: rgb(0 0 0 / 35%); }
.dialog { width: min(460px, 92vw); }
.dialog__actions { display: flex; justify-content: flex-end; gap: 8px; margin-top: 12px; }
.history-dialog { width: min(900px, 94vw); max-height: 90vh; overflow: auto; }
.history-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.version-list { border: 1px solid var(--border); border-radius: var(--radius-md); margin: 8px 0; }
.version-row { display: flex; align-items: center; gap: 8px; padding: 7px 8px; border-bottom: 1px solid var(--border); }
.version-row:last-child { border-bottom: 0; }
.version-actions { margin-left: auto; display: flex; gap: 8px; }
.compare-head { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin: 8px 0; }
.diff { max-height: 360px; overflow: auto; margin: 0; padding: 8px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); font-size: var(--fs-mono); line-height: 1.45; }
.diff__line { display: block; white-space: pre; }
.diff__line.is-add { color: var(--color-success); background: var(--color-success-soft); }
.diff__line.is-del { color: var(--color-danger); background: var(--color-danger-soft); }
@media (max-width: 700px) { .compare-head { grid-template-columns: 1fr; } .version-row { flex-wrap: wrap; } .version-actions { margin-left: 0; width: 100%; } }
</style>
