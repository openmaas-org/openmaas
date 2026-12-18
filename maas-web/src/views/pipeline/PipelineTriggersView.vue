<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 流水线触发器：Cron 定时与 Webhook。 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowLeft, PhPlus, PhTrash } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import {
  createPipelineTrigger,
  deletePipelineTrigger,
  listPipelineTemplates,
  listPipelineTriggers,
  type PipelineTemplate,
  type PipelineTrigger
} from '@/api/pipeline'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import { getRuntimeConfig } from '@/config/runtimeConfig'

const router = useRouter()
const toast = useToast()
const triggers = ref<PipelineTrigger[]>([])
const pipelines = ref<PipelineTemplate[]>([])
const loading = ref(false)
const form = ref({
  name: '',
  type: 'WEBHOOK' as 'CRON' | 'WEBHOOK',
  cronExpr: '0 0 2 * * *',
  pipelineId: ''
})

/** 流水线定义缺失的资源字段。 */
function pipelineMissing(p: PipelineTemplate): string[] {
  let cfg: Record<string, unknown> = {}
  try {
    cfg = JSON.parse(p.configJson || '{}') as Record<string, unknown>
  } catch {
    return [tt('pipelineTrigger.invalidConfig', '配置无法解析')]
  }
  const missing: string[] = []
  if (p.pathType === 'TRAIN_DEPLOY' || p.pathType === 'TRAIN_ONLY') {
    if (!cfg.baseModelId) missing.push(tt('pipelineTrigger.baseModel', '基座模型'))
    if (!cfg.datasetId) missing.push(tt('pipelineTrigger.dataset', '数据集'))
  } else if (p.pathType === 'DEPLOY_ARTIFACT') {
    if (!cfg.artifactId) missing.push(tt('pipelineTrigger.artifact', '模型制品'))
  } else if (p.pathType === 'EVAL_ARTIFACT') {
    if (!cfg.artifactId) missing.push(tt('pipelineTrigger.artifact', '模型制品'))
    if (!cfg.evalSetId) missing.push(tt('pipelineTrigger.evalSet', '评测金标集'))
  } else if (p.pathType === 'DEPLOY_BASE' && !cfg.baseModelId) {
    missing.push(tt('pipelineTrigger.baseModel', '基座模型'))
  }
  return missing
}

/** 只有完整定义（含所需资源）的流水线才能被触发器引用。 */
function pipelineReady(p: PipelineTemplate): boolean {
  return pipelineMissing(p).length === 0
}

const usablePipelines = computed(() => pipelines.value.filter(pipelineReady))
const incompletePipelines = computed(() => pipelines.value.filter((p) => !pipelineReady(p)))

/** 加载触发器与可引用的流水线定义。 */
async function load(): Promise<void> {
  loading.value = true
  try {
    const [triggerRows, pipelineRows] = await Promise.all([
      listPipelineTriggers(),
      listPipelineTemplates().catch(() => [])
    ])
    triggers.value = triggerRows
    pipelines.value = pipelineRows
  } finally {
    loading.value = false
  }
}

/** 创建触发器：只引用已定义流水线，不在这里拼运行 JSON。 */
async function create(): Promise<void> {
  if (!form.value.name.trim()) {
    toast.error(tt('pipelineTrigger.nameRequired', '名称不能为空'))
    return
  }
  if (!form.value.pipelineId) {
    toast.error(tt('pipelineTrigger.pipelineRequired', '请先选择一条流水线'))
    return
  }
  try {
    await createPipelineTrigger({
      name: form.value.name.trim(),
      type: form.value.type,
      cronExpr: form.value.type === 'CRON' ? form.value.cronExpr : undefined,
      pipelineId: form.value.pipelineId
    })
    form.value.name = ''
    await load()
    toast.success(tt('pipelineTrigger.created', '触发器已创建'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 触发器引用的流水线名称。 */
function pipelineName(id?: string | number | null): string {
  if (!id) return tt('pipelineTrigger.legacyConfig', '自定义配置（旧版）')
  return pipelines.value.find((p) => String(p.id) === String(id))?.name || String(id)
}

/** 删除。 */
async function remove(item: PipelineTrigger): Promise<void> {
  if (!window.confirm(tt('pipelineTrigger.deleteConfirm', '确认删除该触发器？'))) return
  try {
    await deletePipelineTrigger(item.id)
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** Webhook 地址：优先使用后端按当前实例返回的地址。 */
function webhookUrl(item: PipelineTrigger): string {
  if (item.webhookUrl) return item.webhookUrl
  const base = getRuntimeConfig().webhookBaseUrl
  return `${base.replace(/\/$/, '')}/${item.webhookToken}`
}

onMounted(() => { void load() })
</script>

<template>
  <div>
    <PageHeader :title="tt('pipelineTrigger.title', '自动触发')" :subtitle="tt('pipelineTrigger.subtitle', '按 Cron 时间或 Webhook 自动创建流水线运行')">
      <template #actions><button class="btn" type="button" @click="router.push('/pipeline')"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button></template>
    </PageHeader>

    <section class="panel form">
      <div class="form__row">
        <select v-model="form.pipelineId" class="field__control pipeline-select" :disabled="!usablePipelines.length">
          <option value="">{{ tt('pipelineTrigger.choosePipeline', '选择完整流水线定义') }}</option>
          <option v-for="p in usablePipelines" :key="p.id" :value="String(p.id)">{{ p.name }} · {{ p.pathType }}</option>
        </select>
        <input v-model="form.name" class="field__control" :placeholder="tt('pipelineTrigger.name', '触发器名称')" />
        <select v-model="form.type" class="field__control"><option value="WEBHOOK">Webhook</option><option value="CRON">Cron</option></select>
        <input v-if="form.type === 'CRON'" v-model="form.cronExpr" class="field__control" placeholder="0 0 2 * * *" />
        <button class="btn btn--primary" type="button" :disabled="!usablePipelines.length" @click="create"><PhPlus :size="15" />{{ tt('common.create', '创建') }}</button>
      </div>
      <p v-if="!pipelines.length" class="muted pipeline-empty">
        {{ tt('pipelineTrigger.noPipeline', '还没有保存过流水线定义。') }}
        <router-link to="/pipeline/new">{{ tt('pipelineTrigger.definePipeline', '先定义一条流水线') }}</router-link>
      </p>
      <p v-else-if="!usablePipelines.length" class="muted pipeline-empty">
        {{ tt('pipelineTrigger.noReadyPipeline', '已有流水线定义，但还没有可自动触发的完整配置。') }}
      </p>
      <p v-else class="muted">{{ tt('pipelineTrigger.refHint', '触发器只保存流水线引用；运行使用创建时的配置快照。') }}</p>
      <div v-if="incompletePipelines.length" class="incomplete-list">
        <b>{{ tt('pipelineTrigger.incomplete', '未就绪流水线') }}</b>
        <div v-for="p in incompletePipelines" :key="p.id" class="incomplete-row">
          <span>{{ p.name }} · {{ p.pathType }}</span>
          <span class="muted">{{ tt('pipelineTrigger.missing', '缺少：{fields}', { fields: pipelineMissing(p).join('、') }) }}</span>
          <router-link :to="`/pipeline/new?templateId=${p.id}`">{{ tt('pipelineTrigger.complete', '去补全') }}</router-link>
        </div>
      </div>
      <p class="muted">{{ tt('pipelineTrigger.cronHint', 'Cron 使用 Spring 6 段格式：秒 分 时 日 月 周。') }}</p>
    </section>

    <section class="panel">
      <table class="triggers">
        <thead><tr><th>{{ tt('pipelineTrigger.name', '名称') }}</th><th>{{ tt('pipelineTrigger.pipeline', '流水线') }}</th><th>{{ tt('pipelineTrigger.type', '类型') }}</th><th>{{ tt('pipelineTrigger.next', '下次/最近') }}</th><th>{{ tt('pipelineTrigger.endpoint', 'Webhook') }}</th><th /></tr></thead>
        <tbody>
          <tr v-for="t in triggers" :key="t.id">
            <td>{{ t.name }}</td>
            <td>{{ pipelineName(t.pipelineId) }}</td>
            <td>{{ t.triggerType }}{{ t.cronExpr ? ` · ${t.cronExpr}` : '' }}</td>
            <td class="muted">{{ t.nextRunAt ? new Date(t.nextRunAt).toLocaleString() : '—' }} / {{ t.lastRunAt ? new Date(t.lastRunAt).toLocaleString() : '—' }}</td>
            <td class="webhook">{{ t.triggerType === 'WEBHOOK' ? webhookUrl(t) : '—' }}</td>
            <td><button class="icon-btn" type="button" @click="remove(t)"><PhTrash :size="15" /></button></td>
          </tr>
          <tr v-if="!triggers.length"><td colspan="6" class="muted">{{ loading ? tt('common.loading', '加载中…') : tt('pipelineTrigger.empty', '暂无触发器') }}</td></tr>
        </tbody>
      </table>
    </section>
  </div>
</template>

<style scoped>
.form__row { display: flex; gap: var(--space-2); flex-wrap: wrap; margin-bottom: var(--space-2); }
.field__control { min-height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.pipeline-select { min-width: 280px; }
.pipeline-empty { color: var(--color-warning); }
.incomplete-list { display: flex; flex-direction: column; gap: var(--space-2); margin-top: var(--space-3); padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); }
.incomplete-row { display: flex; flex-wrap: wrap; gap: var(--space-2) var(--space-3); align-items: center; }
.incomplete-row > span:first-child { font-weight: 600; }
.incomplete-row a { color: var(--color-primary); }
.triggers { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.triggers th, .triggers td { padding: var(--space-2); border-bottom: 1px solid var(--border); text-align: left; }
.webhook { max-width: 360px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-family: var(--font-mono); font-size: var(--fs-caption); }
.icon-btn { border: 0; background: transparent; color: var(--text-secondary); cursor: pointer; }
</style>
