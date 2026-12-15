<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * PullerDetailDialog 拉取器详情弹窗：硬件 / GPU / 运行时 / 容器。
 */
import { computed } from 'vue'
import { Modal, EmptyState } from '@/components/common'
import { useLocale } from '@/composables/useLocale'
import type { ResolvedPuller } from '@/composables/usePullerInfo'
import type { ComponentMetrics } from '@/api/components'
import { tt } from '@/utils/i18nText'

const props = defineProps<{
  resolved: ResolvedPuller
  metrics?: ComponentMetrics | null
}>()
const visible = defineModel<boolean>('visible', { default: false })

const { formatBytes, formatDate } = useLocale()

const env = computed(() => props.resolved.node?.env)
const gpus = computed(() => env.value?.gpus ?? [])
const component = computed(() => props.resolved.component)
const puller = computed(() => props.resolved.puller)

function gpuMem(g: { memoryUsedBytes?: number; memoryTotalBytes?: number }): string {
  if (!g.memoryTotalBytes) return '-'
  return `${formatBytes(g.memoryUsedBytes || 0)} / ${formatBytes(g.memoryTotalBytes)}`
}
function toolList(): Array<{ k: string; v: string }> {
  const tools = puller.value?.toolVersions || {}
  return Object.entries(tools).map(([k, v]) => ({ k, v }))
}
</script>

<template>
  <Modal v-model:visible="visible" :title="tt('baseModel.pullerDetail.title', '拉取器详情')" size="lg">
    <div class="sections">
      <!-- 运行时 -->
      <section class="sec">
        <h4 class="sec__title">{{ tt('baseModel.pullerDetail.runtime', '运行时') }}</h4>
        <div v-if="puller" class="kvs">
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.nodeId', '节点') }}</span><b class="mono">{{ puller.nodeId }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.online', '在线') }}</span>
            <b><span class="dot" :class="puller.online ? 'dot--on' : 'dot--off'"></span>{{ puller.online ? tt('baseModel.pullerDetail.online', '在线') : tt('baseModel.pullerOffline', '离线') }}</b>
          </div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.heartbeat', '最近心跳') }}</span><b>{{ formatDate(puller.lastHeartbeatAt) }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.tasks', '在途任务') }}</span><b>{{ puller.activeTaskCount ?? 0 }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.sandbox', '沙箱') }}</span><b>{{ puller.sandboxCapable ? tt('common.yes', '是') : tt('common.no', '否') }}</b></div>
        </div>
        <EmptyState v-else :title="tt('common.noData', '暂无数据')" />
        <div v-if="toolList().length" class="chips">
          <span v-for="t in toolList()" :key="t.k" class="chip">{{ t.k }} {{ t.v }}</span>
        </div>
      </section>

      <!-- 硬件 -->
      <section class="sec">
        <h4 class="sec__title">{{ tt('baseModel.pullerDetail.hardware', '硬件配置') }}</h4>
        <div v-if="env" class="kvs">
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.host', '主机名') }}</span><b>{{ resolved.node?.hostname || '-' }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.arch', '架构') }}</span><b>{{ env.arch || resolved.node?.architecture || '-' }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.cpu', 'CPU') }}</span><b>{{ env.cpuCores ?? '-' }} · {{ env.cpuModel || '-' }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.mem', '内存') }}</span><b>{{ formatBytes((env.memTotalBytes || 0) - (env.memFreeBytes || 0)) }} / {{ formatBytes(env.memTotalBytes || 0) }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.disk', '磁盘') }}</span><b>{{ formatBytes((env.diskTotalBytes || 0) - (env.diskFreeBytes || 0)) }} / {{ formatBytes(env.diskTotalBytes || 0) }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.os', '系统/内核') }}</span><b>{{ env.os || '-' }} · {{ env.kernel || '-' }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.docker', 'Docker') }}</span><b>{{ env.dockerVersion || '-' }}</b></div>
          <div class="kv"><span>Python</span><b>{{ env.pythonVersion || '-' }}</b></div>
        </div>
        <EmptyState v-else :title="tt('baseModel.pullerDetail.noNode', '未关联宿主机节点')" />
      </section>

      <!-- GPU -->
      <section class="sec">
        <h4 class="sec__title">GPU（{{ gpus.length }}）</h4>
        <div v-if="gpus.length" class="gpu-list">
          <div v-for="g in gpus" :key="g.index" class="gpu">
            <div class="gpu__head">
              <b>#{{ g.index }} {{ g.name }}</b>
              <span class="muted">{{ g.vendor }}{{ g.vendor && (g.cudaVersion || g.rocmVersion) ? ' · ' : '' }}{{ g.cudaVersion || g.rocmVersion || '' }}</span>
            </div>
            <div class="kvs">
              <div class="kv"><span>{{ tt('baseModel.pullerDetail.vram', '显存') }}</span><b>{{ gpuMem(g) }}</b></div>
              <div class="kv"><span>{{ tt('baseModel.pullerDetail.util', '利用率') }}</span><b>{{ g.utilPercent != null ? g.utilPercent + '%' : '-' }}</b></div>
              <div class="kv"><span>{{ tt('baseModel.pullerDetail.temp', '温度') }}</span><b>{{ g.tempC != null ? g.tempC + '°C' : '-' }}</b></div>
              <div class="kv"><span>{{ tt('baseModel.pullerDetail.driver', '驱动') }}</span><b>{{ g.driverVersion || env?.driverVersion || '-' }}</b></div>
            </div>
          </div>
        </div>
        <EmptyState v-else :title="tt('baseModel.pullerDetail.noGpu', '无 GPU（CPU 节点）')" />
      </section>

      <!-- 容器 -->
      <section class="sec">
        <h4 class="sec__title">{{ tt('baseModel.pullerDetail.container', '拉取器容器') }}</h4>
        <div v-if="component" class="kvs">
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.name', '名称') }}</span><b class="mono">{{ component.name }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.status', '状态') }}</span><b>{{ component.status }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.image', '镜像') }}</span><b class="mono break">{{ component.image }}{{ component.tag ? ':' + component.tag : '' }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.cpuUsage', 'CPU') }}</span><b>{{ metrics ? metrics.cpuPercent.toFixed(1) + '%' : '-' }}</b></div>
          <div class="kv"><span>{{ tt('baseModel.pullerDetail.memUsage', '内存') }}</span><b>{{ metrics ? formatBytes(metrics.memUsedBytes) + ' / ' + formatBytes(metrics.memLimitBytes) : '-' }}</b></div>
        </div>
        <EmptyState v-else :title="tt('common.noData', '暂无数据')" />
      </section>
    </div>
  </Modal>
</template>

<style scoped>
.sections { display: flex; flex-direction: column; gap: var(--space-4); }
.sec {
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  padding: var(--space-3) var(--space-4);
}
.sec__title { margin: 0 0 var(--space-2); font-size: var(--fs-body); color: var(--text-primary); }
.kvs { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-1) var(--space-4); }
.kv { display: flex; justify-content: space-between; gap: var(--space-2); border-bottom: 1px dashed var(--border); padding-bottom: 2px; font-size: var(--fs-small); }
.kv span { color: var(--text-tertiary); }
.kv b { color: var(--text-primary); font-weight: var(--fw-medium); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.break { word-break: break-all; }
.chips { display: flex; flex-wrap: wrap; gap: var(--space-1); margin-top: var(--space-2); }
.chip { font-size: 11px; padding: 1px var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-sm); color: var(--text-secondary); }
.gpu-list { display: flex; flex-direction: column; gap: var(--space-2); }
.gpu { border: 1px solid var(--border); border-radius: var(--radius-sm); padding: var(--space-2) var(--space-3); }
.gpu__head { display: flex; justify-content: space-between; gap: var(--space-2); margin-bottom: var(--space-1); font-size: var(--fs-small); }
.muted { color: var(--text-tertiary); }
.dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-inline-end: 4px; }
.dot--on { background: var(--color-success); }
.dot--off { background: var(--color-danger); }
</style>
