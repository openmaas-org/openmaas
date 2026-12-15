<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 训推流水线首页：目标入口 + 活跃运行。 */
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowRight, PhPlay, PhPlus, PhRocket, PhStack, PhPackage, PhDatabase, PhClipboardText } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import { listPipelineRunsPage, type PipelineRunRecord } from '@/api/pipeline'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const runs = ref<PipelineRunRecord[]>([])

const paths = [
  { key: 'TRAIN_DEPLOY', title: '训练并部署', desc: '基座 + 数据集，训练后自动上线', icon: PhStack, tone: 'primary' },
  { key: 'TRAIN_ONLY', title: '只训练，产出制品', desc: '完成训练并注册模型制品', icon: PhDatabase, tone: 'info' },
  { key: 'DEPLOY_ARTIFACT', title: '部署已有制品', desc: '跳过训练，直接创建推理服务', icon: PhPackage, tone: 'warning' },
  { key: 'DEPLOY_BASE', title: '直接部署基座', desc: '无需制品，快速上线通用模型', icon: PhRocket, tone: 'success' },
  { key: 'EVAL_ARTIFACT', title: '评测制品', desc: '部署已有制品并创建评测任务', icon: PhClipboardText, tone: 'info' }
]

/** 加载最近运行。 */
async function load(): Promise<void> {
  runs.value = (await listPipelineRunsPage({ page: 1, size: 6 }).catch(() => ({ records: [] }))).records
}

/** 使用路径新建。 */
function create(path: string): void {
  void router.push({ path: '/pipeline/new', query: { path } })
}

onMounted(() => { void load() })
</script>

<template>
  <div>
    <PageHeader :title="tt('pipelineHome.title', '训推流水线')" :subtitle="tt('pipelineHome.subtitle', '从资源到推理，一次完成')">
      <template #actions>
        <button class="btn" type="button" @click="router.push('/pipeline/triggers')">{{ tt('pipelineHome.triggers', '自动触发') }}</button>
        <button class="btn btn--primary" type="button" @click="router.push('/pipeline/new')"><PhPlus :size="15" />{{ tt('pipelineHome.new', '新建流水线') }}</button>
      </template>
    </PageHeader>

    <section class="hero">
      <div>
        <h2>{{ tt('pipelineHome.heroTitle', '把模型训推变成一条清晰的路径') }}</h2>
        <p>{{ tt('pipelineHome.heroDesc', '不用记 ID，不用拼命令。选择目标、选择资源，预检通过后即可运行。') }}</p>
        <button class="btn btn--primary" type="button" @click="router.push('/pipeline/new')"><PhPlay :size="15" />{{ tt('pipelineHome.start', '开始一条流水线') }}</button>
      </div>
      <div class="hero__mark"><PhStack :size="72" weight="duotone" /></div>
    </section>

    <section class="path-grid">
      <button v-for="item in paths" :key="item.key" type="button" class="path-card" :class="'path-card--' + item.tone" @click="create(item.key)">
        <component :is="item.icon" :size="24" weight="duotone" />
        <b>{{ tt(`pipelineNew.path.${item.key}.title`, item.title) }}</b>
        <span>{{ tt(`pipelineHome.path.${item.key}.desc`, item.desc) }}</span>
        <em>{{ tt('pipelineHome.choose', '选择此路径') }} <PhArrowRight :size="13" /></em>
      </button>
    </section>

    <section class="panel recent">
      <div class="recent__head"><b>{{ tt('pipelineHome.recent', '最近运行') }}</b><button class="link" type="button" @click="router.push('/pipeline/runs')">{{ tt('pipelineHome.allRuns', '查看全部') }}</button></div>
      <div v-if="!runs.length" class="empty">
        <p>{{ tt('pipelineHome.empty', '还没有运行记录。') }}</p>
        <button class="btn btn--primary" type="button" @click="router.push('/pipeline/new')">{{ tt('pipelineHome.createFirst', '创建第一条流水线') }}</button>
      </div>
      <button v-for="r in runs" v-else :key="r.runId" type="button" class="run-row" @click="router.push(`/pipeline/runs/${r.runId}`)">
        <span class="run-row__name">{{ r.name || r.runId }}</span>
        <span class="run-row__path">{{ tt(`pipelineNew.path.${r.pathType}.title`, r.pathType) }}</span>
        <span class="run-row__stage">{{ r.currentStage ? tt(`pipelineDetail.stageName.${r.currentStage}`, r.currentStage) : '—' }}</span>
        <span class="badge" :class="'badge--' + String(r.status).toLowerCase()">{{ tt(`pipelineRuns.statusValue.${r.status}`, r.status) }}</span>
        <span class="muted">{{ r.createdAt ? new Date(r.createdAt).toLocaleString() : '' }}</span>
      </button>
    </section>
  </div>
</template>

<style scoped>
.hero { display: flex; justify-content: space-between; gap: var(--space-6); padding: var(--space-6); margin-bottom: var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-lg); background: linear-gradient(135deg, var(--bg-surface), var(--bg-muted)); }
.hero h2 { margin: 0 0 var(--space-2); font-size: var(--fs-heading-2); }
.hero p { margin: 0 0 var(--space-4); color: var(--text-secondary); }
.hero__mark { display: flex; align-items: center; justify-content: center; width: 150px; color: var(--color-primary); opacity: .7; }
.path-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: var(--space-3); margin-bottom: var(--space-4); }
.path-card { position: relative; display: flex; flex-direction: column; align-items: flex-start; gap: var(--space-1); padding: var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-lg); background: var(--bg-surface); color: var(--text-primary); text-align: left; cursor: pointer; }
.path-card b { font-size: var(--fs-title-3); }
.path-card span { min-height: 2.8em; color: var(--text-secondary); font-size: var(--fs-small); }
.path-card em { display: inline-flex; align-items: center; gap: 4px; margin-top: var(--space-2); color: var(--color-primary); font-size: var(--fs-small); font-style: normal; }
.path-card--primary { border-color: color-mix(in srgb, var(--color-primary) 50%, var(--border)); }
.recent { margin-top: var(--space-4); }
.recent__head { display: flex; justify-content: space-between; align-items: center; margin-bottom: var(--space-3); }
.run-row { display: grid; grid-template-columns: 2fr 1fr 1fr auto 1.4fr; gap: var(--space-3); align-items: center; width: 100%; padding: var(--space-2) 0; border: 0; border-bottom: 1px solid var(--border); background: transparent; color: var(--text-primary); text-align: left; cursor: pointer; }
.run-row__name { font-weight: 600; }
.run-row__path, .run-row__stage { color: var(--text-secondary); font-size: var(--fs-small); }
.empty { padding: var(--space-6); text-align: center; color: var(--text-secondary); }
@media (max-width: 800px) { .hero { flex-direction: column; } .hero__mark { display: none; } .run-row { grid-template-columns: 1fr auto; } .run-row__path, .run-row__stage, .run-row .muted { display: none; } }
@media (max-width: 640px) { .path-grid { grid-template-columns: 1fr; } .hero { padding: var(--space-4); } .hero h2 { font-size: var(--fs-title-3); } }
</style>
