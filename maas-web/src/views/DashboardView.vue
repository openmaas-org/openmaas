<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * DashboardView 仪表盘 —— 对照规划文档 §2.1
 *
 * 4 张概览卡片 + 近期拉取任务 + 节点在线状态；数据前端聚合，逐项容错。
 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  PhArrowClockwise,
  PhBarbell,
  PhCloudArrowDown,
  PhCube,
  PhDatabase,
  PhDesktop,
  PhHardDrive,
  PhWarningCircle
} from '@phosphor-icons/vue'
import { ProgressBar, StatCard, StatusTag, EmptyState, PageHeader } from '@/components/common'
import { useLocale } from '@/composables/useLocale'
import { getDashboardStats, getStorageStats, type DashboardStats, type StorageStats } from '@/api/dashboard'
import { listNodes, type Node } from '@/api/nodes'
import { listComponents } from '@/api/components'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const { formatBytes } = useLocale()

const stats = ref<DashboardStats | null>(null)

/** 存储用量（独立加载，勿阻塞主数据）。 */
const storage = ref<StorageStats | null>(null)
const storageLoading = ref(true)

/** 存储卡副文案：优先显示「空闲 / 共」，无容量信息时回退。 */
const storageSub = computed(() => {
  if (storageLoading.value) return tt('dashboard.storageComputing', '计算中…')
  if (storage.value?.usedBytes == null) return tt('dashboard.storageHint', '此功能正在建设中')
  const free = storage.value.freeBytes
  const total = storage.value.totalBytes
  if (free != null && total != null) {
    return tt('dashboard.storageFreeTotal', '空闲 {free} / 共 {total}', {
      free: formatBytes(free),
      total: formatBytes(total)
    })
  }
  return tt('dashboard.storageBasis', '对象存储合计')
})
const components = ref<Array<{ componentId?: string; status?: string; role?: string; name?: string; nodeId?: string; tag?: string; image?: string }>>([])
const nodeList = ref<Node[]>([])
const loading = ref(true)

/** 组件异常（failed/restarting），用于暴露「容器在跑但未连 hub / 崩溃」问题。 */
const componentIssues = computed(() => components.value.filter((c) => c.status === 'failed' || c.status === 'restarting'))

/** 预置运行时组件：仅 compose 预置（componentId=platform:<role>），名称用 role，不显示占位/按需组件。 */
const presetRows = computed(() => components.value
  .filter((c) => String(c.componentId || '').startsWith('platform:'))
  .map((c) => {
    const node = nodeList.value.find((n) => n.nodeId === c.nodeId)
    return {
      componentId: c.componentId,
      role: c.role || String(c.componentId).replace('platform:', ''),
      name: c.role || c.name || '',
      status: c.status || 'unknown',
      tag: c.tag || '',
      hostname: node?.hostname || c.nodeId || ''
    }
  }))

function compStatusText(s: string): string {
  if (s === 'running') return tt('dashboard.compRunning', '运行中')
  if (s === 'missing') return tt('dashboard.compMissing', '未部署')
  if (s === 'stopped') return tt('dashboard.compStopped', '已停止')
  if (s === 'failed') return tt('dashboard.compFailed', '失败')
  if (s === 'restarting') return tt('dashboard.compRestarting', '重启中')
  return s
}

async function load(): Promise<void> {
  loading.value = true
  try {
    const [s, comps, nl] = await Promise.all([
      getDashboardStats(),
      listComponents().catch(() => []),
      listNodes().catch(() => [])
    ])
    stats.value = s
    components.value = comps
    nodeList.value = nl
  } finally {
    loading.value = false
  }
  // 存储用量独立加载：后端聚合可能较慢，不阻塞主数据渲染
  void loadStorage()
}

/** 独立加载存储用量（非阻塞）。 */
async function loadStorage(): Promise<void> {
  storageLoading.value = true
  try {
    storage.value = await getStorageStats()
  } finally {
    storageLoading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div>
    <PageHeader :title="tt('dashboard.title', '仪表盘')" :subtitle="tt('dashboard.subtitle', '平台总览')">
      <template #actions>
        <button class="btn" type="button" @click="load">
          <PhArrowClockwise :size="15" />
          {{ tt('common.refresh', '刷新') }}
        </button>
      </template>
    </PageHeader>

    <div class="cards">
      <StatCard
        :label="tt('dashboard.baseModelTotal', '基座模型总数')"
        :value="loading ? '…' : stats?.baseModelTotal ?? 0"
        :sub="`${tt('baseModel.status.available', '已就绪')} ${stats?.baseModelAvailable ?? 0} / ${tt('baseModel.status.registered', '已注册')} ${(stats?.baseModelTotal ?? 0) - (stats?.baseModelAvailable ?? 0)}`"
        :icon="PhCube"
      />
      <StatCard
        :label="tt('dashboard.pullTaskRunning', '拉取任务（进行中）')"
        :value="loading ? '…' : stats?.pullTaskRunning ?? 0"
        :sub="`${tt('dashboard.last24h', '近24h')} ${tt('pullTask.status.succeeded', '成功')} ${stats?.pullTaskSuccess24h ?? 0} / ${tt('pullTask.status.failed', '失败')} ${stats?.pullTaskFail24h ?? 0}`"
        :icon="PhCloudArrowDown"
      />
      <StatCard
        :label="tt('dashboard.onlineNodes', '在线节点')"
        :value="loading ? '…' : stats?.onlineNodes ?? 0"
        :sub="Object.keys(stats?.nodeDistribution ?? {}).join(' / ') || '-'"
        :icon="PhDesktop"
      />
      <StatCard
        :label="tt('dashboard.datasets', '数据集总数')"
        :value="loading ? '…' : stats?.datasetTotal ?? 0"
        :sub="`${tt('datasetStatus.ready', '可用')} ${stats?.datasetReady ?? 0} / ${tt('datasetStatus.syncing', '导入中')} ${stats?.datasetSyncing ?? 0}`"
        :icon="PhDatabase"
      />
      <StatCard
        :label="tt('dashboard.trainingJobs', '训练任务')"
        :value="loading ? '…' : stats?.trainingTotal ?? 0"
        :sub="`${tt('dashboard.running', '运行中')} ${stats?.trainingRunning ?? 0} / ${tt('dashboard.queued', '排队中')} ${stats?.trainingQueued ?? 0} / ${tt('dashboard.completed', '已完成')} ${stats?.trainingSucceeded ?? 0}`"
        :icon="PhBarbell"
      />
      <StatCard
        :label="tt('dashboard.storageUsed', '存储用量')"
        :value="storageLoading ? '…' : (storage?.usedBytes != null ? formatBytes(storage.usedBytes) : tt('dashboard.comingSoon', '待接入'))"
        :sub="storageSub"
        :icon="PhHardDrive"
      />
      <StatCard
        :label="tt('dashboard.componentIssues', '组件异常')"
        :value="loading ? '…' : componentIssues.length"
        :sub="componentIssues.length ? componentIssues.map((c) => c.name || c.role).join(', ') : tt('dashboard.componentIssuesNone', '全部正常')"
        :icon="PhWarningCircle"
      />
    </div>

    <div class="panels">
      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('dashboard.recentPulls', '近期拉取任务') }}</h3>
          <button class="link" type="button" @click="router.push('/pull-tasks')">
            {{ tt('dashboard.viewAll', '全部') }}
          </button>
        </div>
        <ul v-if="stats?.recentPulls?.length" class="list">
          <li v-for="t in stats.recentPulls" :key="t.id" class="list__item">
            <span class="list__name">{{ t.repoId || t.baseModelId }}</span>
            <div class="pull-progress">
              <ProgressBar :value="t.progress" :status="t.status" />
              <span v-if="t.totalBytes" class="pull-progress__meta muted">{{ formatBytes(t.downloadedBytes) }} / {{ formatBytes(t.totalBytes) }}</span>
            </div>
            <StatusTag :status="t.status" type="pull-task" />
          </li>
        </ul>
        <EmptyState
          v-else
          :title="tt('dashboard.noRecentPulls', '暂无近期拉取')"
          :description="tt('pullTask.emptyDesc', '去基座模型发起第一次拉取')"
        />
      </section>

      <section class="panel">
        <div class="panel__head">
          <h3 class="panel__title">{{ tt('dashboard.requiredComponents', '预置运行时组件') }}</h3>
          <button class="link" type="button" @click="load">
            {{ tt('common.refresh', '刷新') }}
          </button>
        </div>
        <ul v-if="presetRows.length" class="list">
          <li v-for="row in presetRows" :key="row.componentId" class="list__item">
            <span class="list__name mono">{{ row.role }}</span>
            <span class="muted">{{ row.hostname }}</span>
            <span class="node-online" :class="{ 'is-off': row.status !== 'running' }">{{ compStatusText(row.status) }}<template v-if="row.tag"> {{ row.tag }}</template></span>
          </li>
        </ul>
        <EmptyState
          v-else
          :title="tt('dashboard.noPreset', '暂无预置运行时组件')"
          :description="tt('dashboard.noPresetDesc', '预置组件随管理面 compose 启动')"
        />
      </section>
    </div>
  </div>
</template>

<style scoped>
.cards {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: var(--space-4);
  margin-bottom: var(--space-4);
}
.panels {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-4);
}
.panel {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
}
.pull-progress { display: flex; flex-direction: column; gap: 2px; flex: 1; min-width: 0; }
.pull-progress__meta { font-size: 11px; white-space: nowrap; }
.runtime-row { display: flex; flex-direction: column; gap: var(--space-2); padding: var(--space-2) 0; border-bottom: 1px solid var(--border); }
.runtime-row__head { display: flex; align-items: center; gap: var(--space-2); }
.runtime-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: var(--space-2); }
.runtime-chip { display: flex; flex-direction: column; gap: 1px; padding: 4px 8px; border: 1px solid var(--border); border-radius: var(--radius-md); font-size: var(--fs-small); }
.runtime-chip__name { font-weight: 600; }
.runtime-chip__label { color: var(--text-secondary); }
.runtime-chip__status { font-size: var(--fs-small); }
.runtime-chip.is-ok { border-color: var(--success, #22c55e); }
.runtime-chip.is-bad { border-color: var(--danger, #ef4444); }
.runtime-chip.is-missing { border-style: dashed; opacity: 0.75; }
.panel__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--space-3);
}
.panel__title {
  margin: 0;
  font-size: var(--fs-h3);
}
.link {
  border: none;
  background: none;
  color: var(--color-primary);
  cursor: pointer;
}
.list {
  list-style: none;
  margin: 0;
  padding: 0;
}
.list__item {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) 0;
  border-bottom: 1px solid var(--border);
}
.list__name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-primary);
}
.node-type {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.node-online {
  color: var(--color-success);
  font-size: var(--fs-small);
}
.node-online.is-off {
  color: var(--text-tertiary);
}
.node-hb {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  cursor: pointer;
}
@media (max-width: 1280px) {
  .cards {
    grid-template-columns: repeat(2, 1fr);
  }
  .panels {
    grid-template-columns: 1fr;
  }
}
</style>
