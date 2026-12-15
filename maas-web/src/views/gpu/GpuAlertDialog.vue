<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** GPU 告警：规则管理 + 事件列表。 */
import { ref, watch } from 'vue'
import { FloatingPanel } from '@/components/common'
import {
  deleteGpuAlertRule, listGpuAlertEvents, listGpuAlertRules, saveGpuAlertRule,
  type GpuAlertEvent, type GpuAlertRule
} from '@/api/gpu'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; minimized?: boolean }>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'update:minimized', value: boolean): void
  (e: 'restore'): void
}>()
const toast = useToast()
const { formatDate } = useLocale()

const tab = ref<'rules' | 'events'>('rules')
const rules = ref<GpuAlertRule[]>([])
const events = ref<GpuAlertEvent[]>([])
const statusFilter = ref('')
const loading = ref(false)

/** 规则表单（编辑时带 id）。 */
const editing = ref<Partial<GpuAlertRule> | null>(null)
const METRICS = ['temp_c', 'util_percent', 'memory_utilization', 'power_w', 'vram_used_bytes',
  'idle_unload_count', 'cache_eviction_count', 'guard_unload_count', 'observed_mismatch_count', 'known_resident_count']
/** 正常运维指标：保留可选，但默认不建议用于告警。 */
const NORMAL_OPERATION_METRICS = new Set(['idle_unload_count', 'cache_eviction_count'])
const METRIC_LABELS: Record<string, string> = {
  temp_c: '温度', util_percent: 'GPU 利用率', memory_utilization: '显存利用率',
  power_w: '功率', vram_used_bytes: '显存占用',
  idle_unload_count: '空闲卸载事件', cache_eviction_count: '缓存淘汰事件',
  guard_unload_count: 'Guard 卸载事件', observed_mismatch_count: '释放偏差事件',
  known_resident_count: '已知驻留事件'
}
function metricLabel(metric?: string): string {
  return metric ? tt(`gpu.metric.${metric}`, METRIC_LABELS[metric] || metric) : '—'
}
function normalOperationMetric(metric?: string): boolean {
  return !!metric && NORMAL_OPERATION_METRICS.has(metric)
}
const OPERATORS = ['>', '>=', '<', '<=']
const SEVERITIES = ['info', 'warning', 'critical']

async function loadRules(): Promise<void> {
  loading.value = true
  try { rules.value = await listGpuAlertRules() } catch (e) { toast.error((e as Error).message) } finally { loading.value = false }
}
async function loadEvents(): Promise<void> {
  loading.value = true
  try {
    const res = await listGpuAlertEvents({ page: 1, size: 100, status: statusFilter.value || undefined })
    events.value = res.items
  } catch (e) { toast.error((e as Error).message) } finally { loading.value = false }
}
function openCreate(): void {
  editing.value = { name: '', metric: 'temp_c', operator: '>', threshold: 80, durationSeconds: 60,
    severity: 'warning', channel: 'webhook', target: '', scope: 'all', scopeNodeId: '', enabled: true }
}
function openEdit(r: GpuAlertRule): void {
  editing.value = { ...r }
}
async function onSave(): Promise<void> {
  const f = editing.value
  if (!f) return
  if (!f.name || !f.metric || !f.operator) { toast.error(tt('gpu.alert.required', '请填写必填项')); return }
  try {
    await saveGpuAlertRule({
      name: f.name, metric: f.metric, operator: f.operator, threshold: Number(f.threshold ?? 0),
      durationSeconds: Number(f.durationSeconds ?? 60), severity: f.severity || 'warning',
      channel: f.channel || 'webhook', target: f.target || undefined,
      scope: f.scope || 'all', scopeNodeId: f.scopeNodeId || undefined,
      scopeDeviceIndex: f.scopeDeviceIndex == null || f.scopeDeviceIndex === undefined ? undefined : Number(f.scopeDeviceIndex),
      enabled: f.enabled !== false
    }, f.id)
    toast.success(tt('gpu.alert.saved', '已保存'))
    editing.value = null
    await loadRules()
  } catch (e) { toast.error((e as Error).message) }
}
async function onDelete(r: GpuAlertRule): Promise<void> {
  if (!window.confirm(tt('gpu.alert.confirmDelete', '删除规则「{name}」？', { name: r.name }))) return
  try { await deleteGpuAlertRule(r.id); await loadRules() } catch (e) { toast.error((e as Error).message) }
}
function switchTab(t: 'rules' | 'events'): void {
  tab.value = t
  if (t === 'rules') void loadRules()
  else void loadEvents()
}

watch(() => props.visible, (open) => {
  if (open) { tab.value = 'rules'; editing.value = null; void loadRules() }
})
</script>

<template>
  <FloatingPanel :visible="visible" :minimized="minimized" storage-key="gpu-alert"
    :title="tt('gpu.alert.title', 'GPU 告警')" :width="820" :height="560"
    @close="emit('close')" @update:minimized="emit('update:minimized', $event)" @restore="emit('restore')">
    <div class="ga">
      <div class="ga__tabs">
        <button class="tabs__item" :class="{ 'is-active': tab === 'rules' }" @click="switchTab('rules')">{{ tt('gpu.alert.rules', '规则') }}</button>
        <button class="tabs__item" :class="{ 'is-active': tab === 'events' }" @click="switchTab('events')">{{ tt('gpu.alert.events', '事件') }}</button>
      </div>

      <div v-if="tab === 'rules'" class="ga__body">
        <div class="ga__bar">
          <button class="btn btn--primary" type="button" @click="openCreate">{{ tt('gpu.alert.new', '新增规则') }}</button>
        </div>

        <div v-if="editing" class="ga__form">
          <label>{{ tt('gpu.alert.name', '名称') }}<input v-model="editing.name" type="text"></label>
          <label>{{ tt('gpu.alert.metric', '指标') }}
            <select v-model="editing.metric"><option v-for="m in METRICS" :key="m" :value="m">{{ metricLabel(m) }}<template v-if="normalOperationMetric(m)"> {{ tt('gpu.alert.notRecommended', ' · 不建议告警') }}</template></option></select>
          </label>
          <p v-if="normalOperationMetric(editing.metric)" class="ga__hint">
            {{ tt('gpu.alert.normalOperationHint', '正常后台运维事件，默认不建议用于告警；如确需告警，请使用失败结果或高频阈值') }}
          </p>
          <label>{{ tt('gpu.alert.operator', '比较') }}
            <select v-model="editing.operator"><option v-for="o in OPERATORS" :key="o" :value="o">{{ o }}</option></select>
          </label>
          <label>{{ tt('gpu.alert.threshold', '阈值') }}<input v-model.number="editing.threshold" type="number"></label>
          <label>{{ tt('gpu.alert.duration', '持续(秒)') }}<input v-model.number="editing.durationSeconds" type="number"></label>
          <label>{{ tt('gpu.alert.severity', '级别') }}
            <select v-model="editing.severity"><option v-for="s in SEVERITIES" :key="s" :value="s">{{ s }}</option></select>
          </label>
          <label>{{ tt('gpu.alert.channel', '渠道') }}
            <select v-model="editing.channel">
              <option value="webhook">webhook</option>
              <option value="wecom">wecom</option>
              <option value="email">email</option>
            </select>
          </label>
          <label>{{ tt('gpu.alert.scope', '范围') }}
            <select v-model="editing.scope">
              <option value="all">{{ tt('gpu.alert.scopeAll', '全部') }}</option>
              <option value="node">{{ tt('gpu.node', '节点') }}</option>
              <option value="device">{{ tt('gpu.device', '卡') }}</option>
            </select>
          </label>
          <label class="wide">{{ editing.channel === 'email' ? tt('gpu.alert.emails', '邮箱(逗号分隔)') : tt('gpu.alert.target', '目标 URL') }}
            <input v-model="editing.target" type="text" :placeholder="editing.channel === 'email' ? 'ops@example.com' : 'https://...'">
          </label>
          <label v-if="editing.scope !== 'all'">{{ tt('gpu.node', '节点') }}<input v-model="editing.scopeNodeId" type="text"></label>
          <label v-if="editing.scope === 'device'">{{ tt('gpu.device', '卡序号') }}<input v-model.number="editing.scopeDeviceIndex" type="number"></label>
          <label class="inline"><input v-model="editing.enabled" type="checkbox">{{ tt('gpu.alert.enabled', '启用') }}</label>
          <div class="ga__form-actions">
            <button class="btn btn--primary" type="button" @click="onSave">{{ tt('common.save', '保存') }}</button>
            <button class="btn" type="button" @click="editing = null">{{ tt('common.cancel', '取消') }}</button>
          </div>
        </div>

        <table class="tbl">
          <thead><tr>
            <th>{{ tt('gpu.alert.name', '名称') }}</th><th>{{ tt('gpu.alert.metric', '指标') }}</th>
            <th>{{ tt('gpu.alert.condition', '条件') }}</th><th>{{ tt('gpu.alert.duration', '持续(秒)') }}</th>
            <th>{{ tt('gpu.alert.severity', '级别') }}</th><th>{{ tt('gpu.alert.enabled', '启用') }}</th><th />
          </tr></thead>
          <tbody>
            <tr v-for="r in rules" :key="r.id">
              <td>{{ r.name }}</td>
              <td class="mono">
                {{ metricLabel(r.metric) }}
                <span v-if="normalOperationMetric(r.metric)" class="ga__metric-warning">{{ tt('gpu.alert.runtimeMetric', '运行指标') }}</span>
              </td>
              <td class="mono">{{ r.operator }} {{ r.threshold }}</td><td>{{ r.durationSeconds }}</td>
              <td>{{ r.severity }}</td><td>{{ r.enabled ? '✓' : '—' }}</td>
              <td class="right">
                <button class="link" type="button" @click="openEdit(r)">{{ tt('common.edit', '编辑') }}</button>
                <button class="link link--danger" type="button" @click="onDelete(r)">{{ tt('common.delete', '删除') }}</button>
              </td>
            </tr>
            <tr v-if="!rules.length"><td colspan="7" class="muted">{{ tt('gpu.alert.noRules', '暂无规则') }}</td></tr>
          </tbody>
        </table>
      </div>

      <div v-else class="ga__body">
        <div class="ga__bar">
          <select v-model="statusFilter" class="select" @change="loadEvents">
            <option value="">{{ tt('common.all', '全部') }}</option>
            <option value="firing">firing</option>
            <option value="resolved">resolved</option>
          </select>
          <button class="btn" type="button" @click="loadEvents">{{ tt('common.refresh', '刷新') }}</button>
        </div>
        <table class="tbl">
          <thead><tr>
            <th>{{ tt('gpu.alert.status', '状态') }}</th><th>{{ tt('gpu.alert.severity', '级别') }}</th>
            <th>{{ tt('gpu.node', '节点') }}</th><th>{{ tt('gpu.alert.metric', '指标') }}</th>
            <th>{{ tt('gpu.alert.value', '值') }}</th><th>{{ tt('gpu.alert.message', '信息') }}</th><th>{{ tt('gpu.alert.time', '时间') }}</th>
          </tr></thead>
          <tbody>
            <tr v-for="e in events" :key="e.id">
              <td><span class="pill" :class="'pill--' + e.status">{{ e.status }}</span></td>
              <td>{{ e.severity || '—' }}</td>
              <td class="mono">{{ e.nodeId || '—' }}<template v-if="e.deviceIndex != null"> / GPU{{ e.deviceIndex }}</template></td>
              <td class="mono">{{ e.metric || '—' }}</td>
              <td>{{ e.value ?? '—' }}</td>
              <td class="msg" :title="e.message">{{ e.message }}</td>
              <td class="muted">{{ e.resolvedAt ? formatDate(e.resolvedAt) : (e.firedAt ? formatDate(e.firedAt) : '') }}</td>
            </tr>
            <tr v-if="!events.length"><td colspan="7" class="muted">{{ tt('gpu.alert.noEvents', '暂无事件') }}</td></tr>
          </tbody>
        </table>
      </div>
    </div>
  </FloatingPanel>
</template>

<style scoped>
.ga { display: flex; flex-direction: column; height: 100%; min-height: 0; }
.ga__tabs { display: flex; gap: var(--space-1); border-bottom: 1px solid var(--border); padding: 0 var(--space-3); }
.tabs__item { padding: var(--space-2) var(--space-3); background: none; border: none; border-bottom: 2px solid transparent; color: var(--text-secondary); cursor: pointer; }
.tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: var(--fw-medium); }
.ga__body { flex: 1; min-height: 0; overflow: auto; padding: var(--space-3); }
.ga__bar { display: flex; gap: var(--space-2); margin-bottom: var(--space-2); }
.ga__form { display: grid; grid-template-columns: repeat(2, 1fr); gap: var(--space-2); margin-bottom: var(--space-3); padding: var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); }
.ga__form label { display: flex; flex-direction: column; gap: 2px; font-size: var(--fs-small); color: var(--text-secondary); }
.ga__form input, .ga__form select { height: 28px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); }
.ga__form .wide { grid-column: span 2; }
.ga__form .inline { flex-direction: row; align-items: center; gap: 6px; }
.ga__form-actions { grid-column: span 2; display: flex; gap: var(--space-2); }
.ga__hint { grid-column: span 2; margin: 0; color: var(--color-warning); font-size: var(--fs-caption); line-height: 1.5; }
.ga__metric-warning { margin-left: 4px; color: var(--color-warning); font-size: var(--fs-caption); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl th, .tbl td { text-align: start; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); }
.tbl th { color: var(--text-secondary); font-weight: var(--fw-medium); }
.right { text-align: end; white-space: nowrap; }
.mono { font-family: var(--font-mono, monospace); }
.muted { color: var(--text-secondary); }
.msg { max-width: 260px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.pill { padding: 0 6px; border-radius: 999px; border: 1px solid var(--border); }
.pill--firing { color: var(--color-danger); border-color: var(--color-danger); }
.pill--resolved { color: var(--color-success); border-color: var(--color-success); }
</style>
