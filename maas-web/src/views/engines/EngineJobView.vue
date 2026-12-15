<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 引擎作业详情（只读）：节点上报的作业容器信息。 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft } from '@phosphor-icons/vue'
import { EmptyState, ErrorState, PageHeader } from '@/components/common'
import { getEngineJob, type EngineJobDetail } from '@/api/engineJobs'
import { getNode } from '@/api/nodes'
import { resolveImageArtifact } from '@/api/images'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const id = computed(() => String(route.params.id))
const detail = ref<EngineJobDetail | null>(null)
const loading = ref(true)
const failed = ref(false)
const notFound = ref(false)
const nodeLabel = ref<string | null>(null)
const imageArtifactId = ref<string | null>(null)

function fmtTime(v?: string | null): string {
  return v ? new Date(v).toLocaleString() : '—'
}

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  notFound.value = false
  try {
    detail.value = await getEngineJob(id.value)
    void resolveNode()
    void resolveImage()
  } catch (e) {
    const code = (e as { code?: number })?.code
    if (code === 40400) notFound.value = true
    else failed.value = true
  } finally {
    loading.value = false
  }
}

async function resolveNode(): Promise<void> {
  const nid = detail.value?.nodeId
  nodeLabel.value = null
  if (!nid) return
  try {
    const n = await getNode(nid)
    nodeLabel.value = n.hostname || n.ipAddress || nid
  } catch {
    nodeLabel.value = nid
  }
}

async function resolveImage(): Promise<void> {
  const ref = detail.value?.image || ''
  imageArtifactId.value = null
  if (!ref) return
  try {
    const hit = await resolveImageArtifact(ref)
    imageArtifactId.value = hit?.id != null ? String(hit.id) : null
  } catch {
    imageArtifactId.value = null
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <PageHeader :title="tt('page.engineJob', '引擎作业')" :subtitle="id">
      <template #actions>
        <button class="btn btn--ghost" type="button" @click="router.back()">
          <PhArrowLeft :size="15" /> {{ tt('common.back', '返回') }}
        </button>
      </template>
    </PageHeader>

    <ErrorState v-if="failed" :message="tt('common.loadFailed', '数据加载失败')" @retry="load" />
    <EmptyState v-else-if="loading" :title="tt('common.loading', '加载中...')" />
    <EmptyState v-else-if="notFound || !detail" :title="tt('engineJob.notFound', '引擎作业不存在')" :description="id" />

    <div v-else class="panel-grid">
      <section class="panel panel--full">
        <h3 class="panel__title">{{ tt('engineJob.basic', '基本信息') }}</h3>
        <dl class="kv kv--4">
          <div><dt>{{ tt('engineJob.id', '引擎作业 ID') }}</dt><dd class="wrap">{{ detail.engineJobId }}</dd></div>
          <div><dt>{{ tt('engineJob.trainingJob', '训练任务') }}</dt>
            <dd><router-link v-if="detail.trainingJobId" class="link" :to="`/training/${detail.trainingJobId}`">{{ detail.trainingJobId }}</router-link><span v-else>—</span></dd>
          </div>
          <div><dt>{{ tt('trainingDetail.metaNodes', '节点') }}</dt>
            <dd><router-link v-if="detail.nodeId" class="link" :to="`/nodes/${detail.nodeId}`">{{ nodeLabel || detail.nodeId }}</router-link><span v-else>—</span></dd>
          </div>
          <div><dt>{{ tt('trainingDetail.metaImage', '运行时镜像') }}</dt>
            <dd class="wrap">
              <router-link v-if="imageArtifactId" class="link" :to="`/images/artifacts/${imageArtifactId}`">{{ detail.image }}</router-link>
              <router-link v-else-if="detail.image" class="link" :to="{ path: '/images', query: { tab: 'artifacts', lk: detail.image } }">{{ detail.image }}</router-link>
              <span v-else>—</span>
            </dd>
          </div>
        </dl>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('engineJob.container', '容器') }}</h3>
        <dl class="kv kv--2">
          <div><dt>{{ tt('engineJob.status', '状态') }}</dt><dd>{{ detail.status || '—' }}</dd></div>
          <div><dt>{{ tt('engineJob.exitCode', '退出码') }}</dt><dd>{{ detail.exitCode ?? '—' }}</dd></div>
          <div><dt>{{ tt('engineJob.containerId', '容器 ID') }}</dt><dd class="wrap">{{ detail.containerId || '—' }}</dd></div>
        </dl>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('engineJob.times', '时间') }}</h3>
        <dl class="kv kv--2">
          <div><dt>{{ tt('training.createdAt', '创建时间') }}</dt><dd>{{ fmtTime(detail.createdAt) }}</dd></div>
          <div><dt>{{ tt('engineJob.startedAt', '开始时间') }}</dt><dd>{{ fmtTime(detail.startedAt) }}</dd></div>
          <div><dt>{{ tt('trainingDetail.finishedAt', '完成时间') }}</dt><dd>{{ fmtTime(detail.finishedAt) }}</dd></div>
        </dl>
      </section>
    </div>
  </div>
</template>

<style scoped>
.panel-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-4); align-items: start; }
@media (max-width: 992px) { .panel-grid { grid-template-columns: 1fr; } }
.panel--full { grid-column: 1 / -1; }
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); }
.panel__title { display: flex; align-items: center; gap: 8px; margin: 0 0 var(--space-3); font-size: var(--fs-h3); }
.panel__title::before { content: ''; width: 4px; height: 1.05em; border-radius: 2px; background: var(--color-primary); }
.kv { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--space-3) var(--space-5); margin: 0; }
.kv--2 { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.kv > div { display: flex; flex-direction: column; gap: 2px; min-width: 0; padding: var(--space-2) 0; border-bottom: 1px dashed var(--border); }
.kv dt { color: var(--text-secondary); font-size: var(--fs-small); }
.kv dd { margin: 0; color: var(--text-primary); font-weight: var(--fw-medium); word-break: break-all; }
@media (max-width: 992px) { .kv { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
