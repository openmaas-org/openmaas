<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * Canary 路由详情：权重调整、stable/canary endpoint、自动回滚事件与 judge 质量。
 */
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhArrowUUpLeft, PhArrowsClockwise, PhCheck, PhPencil, PhWarningCircle } from '@phosphor-icons/vue'
import { ConfirmDialog, Modal, StatCard, StatusTag } from '@/components/common'
import { useAutoRefresh } from '@/composables/useAutoRefresh'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { listInferences } from '@/api/inference'
import {
  getInferenceRoute,
  getInferenceRouteQuality,
  listInferenceRouteEvents,
  rollbackInferenceRoute,
  updateInferenceRoutePolicy,
  updateInferenceRouteWeight
} from '@/api/inferenceRoutes'
import type { InferenceRoute, InferenceRouteEvent, InferenceRouteQuality } from '@/api/inferenceRoutes'
import type { InferenceInstance } from '@/api/types'
import { cachedLookup } from '@/utils/lookupCache'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatDate } = useLocale()

const id = computed(() => String(route.params.id))
const detail = ref<InferenceRoute | null>(null)
const events = ref<InferenceRouteEvent[]>([])
const quality = ref<InferenceRouteQuality | null>(null)
const endpoints = ref<InferenceInstance[]>([])
const loading = ref(false)
const failed = ref(false)
const savingWeight = ref(false)
const weight = ref(0)
const qualityWindow = ref('15m')
const policyVisible = ref(false)
const policyDraft = ref('')
const policySaving = ref(false)
const rollbackVisible = ref(false)
const rollingBack = ref(false)
let lastSilent = false

const weightOptions = [0, 1, 5, 20, 50, 100]

const stableEndpoint = computed(() => endpoints.value.find(
  (e) => String(e.id) === detail.value?.stableEndpointId
))
const canaryEndpoint = computed(() => endpoints.value.find(
  (e) => String(e.id) === detail.value?.canaryEndpointId
))

/** 解析门禁策略。 */
const policy = computed<Record<string, unknown> | null>(() => {
  if (!detail.value?.gatePolicyJson) return null
  try {
    return JSON.parse(detail.value.gatePolicyJson) as Record<string, unknown>
  } catch {
    return null
  }
})

/** 策略值格式化。 */
function policyValue(key: string, fallback = '—'): string {
  const value = policy.value?.[key]
  return value == null ? fallback : String(value)
}

/** 事件类型文案。 */
function eventLabel(type: string): string {
  const labels: Record<string, string> = {
    created: tt('inferenceRoute.event.created', '创建路由'),
    weight_changed: tt('inferenceRoute.event.weightChanged', '手动调整权重'),
    auto_rollback: tt('inferenceRoute.event.autoRollback', '自动回滚'),
    manual_rollback: tt('inferenceRoute.event.manualRollback', '手动回滚'),
    policy_changed: tt('inferenceRoute.event.policyChanged', '更新策略')
  }
  return labels[type] || type
}

/** 事件样式。 */
function eventTone(type: string): string {
  if (type === 'auto_rollback') return 'is-danger'
  if (type === 'weight_changed' || type === 'policy_changed') return 'is-active'
  if (type === 'created') return 'is-done'
  return ''
}

/** 加载详情、事件、质量与 endpoint。 */
async function load(silent = false): Promise<void> {
  lastSilent = silent
  if (!silent) loading.value = true
  try {
    failed.value = false
    const [routeData, eventRows, qualityData, endpointRows] = await Promise.all([
      getInferenceRoute(id.value),
      listInferenceRouteEvents(id.value),
      getInferenceRouteQuality(id.value, qualityWindow.value),
      cachedLookup('options:inferences', 60_000, async () => {
        const page = await listInferences({ page: 1, size: 200 })
        return page.items
      })
    ])
    detail.value = routeData
    events.value = eventRows
    quality.value = qualityData
    endpoints.value = endpointRows
    if (!savingWeight.value) weight.value = routeData.canaryWeight
  } catch (e) {
    if (!lastSilent) {
      failed.value = true
      toast.error((e as Error).message)
    }
  } finally {
    if (!silent) loading.value = false
  }
}

useAutoRefresh({
  key: `inferenceRouteDetail:${id.value}`,
  fetch: (silent) => load(silent),
  defaultInterval: 15
})

watch(qualityWindow, () => { void load(true) })
watch(id, () => { void load(false) })

/** 保存权重。 */
async function saveWeight(): Promise<void> {
  savingWeight.value = true
  try {
    await updateInferenceRouteWeight(id.value, weight.value)
    toast.success(tt('inferenceRoute.weightSaved', '灰度权重已更新'))
    await load(true)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    savingWeight.value = false
  }
}

/** 切换权重并立即保存。 */
async function setWeight(value: number): Promise<void> {
  weight.value = value
  await saveWeight()
}

/** 事件权重变化文案。 */
function eventWeight(event: InferenceRouteEvent): string {
  if (event.fromWeight == null && event.toWeight == null) return ''
  if (event.fromWeight === event.toWeight) return ''
  return `${event.fromWeight ?? '—'}% → ${event.toWeight ?? '—'}%`
}

/** 打开策略编辑。 */
function openPolicyEdit(): void {
  policyDraft.value = detail.value?.gatePolicyJson || JSON.stringify({
    autoRollback: true,
    errorRate: 5,
    p95Ratio: 1.5,
    minSamples: 20,
    cooldownSeconds: 300,
    qualitySampleRate: 0.01,
    qualityMinSamples: 5,
    qualityFailRate: 20,
    ruleMinSamples: 5,
    ruleFailRate: 20,
    rules: {
      nonEmpty: true,
      maxChars: 20000,
      forbidRefusal: false
    }
  }, null, 2)
  policyVisible.value = true
}

/** 保存策略。 */
async function savePolicy(): Promise<void> {
  try {
    JSON.parse(policyDraft.value)
  } catch {
    toast.error(tt('inferenceRoute.invalidPolicy', '门禁策略必须是合法 JSON'))
    return
  }
  policySaving.value = true
  try {
    await updateInferenceRoutePolicy(id.value, policyDraft.value)
    toast.success(tt('inferenceRoute.policySaved', '门禁策略已更新'))
    policyVisible.value = false
    await load(true)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    policySaving.value = false
  }
}

/** 手动回滚。 */
async function doRollback(): Promise<void> {
  rollingBack.value = true
  try {
    await rollbackInferenceRoute(id.value)
    toast.success(tt('inferenceRoute.rollbackDone', '已回滚到 stable'))
    rollbackVisible.value = false
    await load(true)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    rollingBack.value = false
  }
}
</script>

<template>
  <div>
    <header class="detail-head">
      <div class="detail-head__main">
        <button class="back" type="button" @click="router.push('/inference/canary')">
          <PhArrowLeft :size="16" /> {{ tt('inferenceRoute.back', '返回灰度发布') }}
        </button>
        <h1>{{ detail?.name || tt('inferenceRoute.detailTitle', '灰度路由详情') }}</h1>
        <p class="subtitle">{{ id }}</p>
      </div>
      <div class="detail-head__actions">
        <StatusTag v-if="detail" :status="detail.status" type="route" />
        <button class="btn" type="button" @click="load(false)">
          <PhArrowsClockwise :size="15" /> {{ tt('common.refresh', '刷新') }}
        </button>
      </div>
    </header>

    <div v-if="failed && !loading" class="panel error-panel">
      <PhWarningCircle :size="18" />
      <span>{{ tt('common.loadFailed', '数据加载失败') }}</span>
      <button class="btn" type="button" @click="load(false)">{{ tt('common.retry', '重试') }}</button>
    </div>

    <template v-else>
      <section class="stats">
        <StatCard :label="tt('inferenceRoute.weight', '灰度权重')" :value="`${detail?.canaryWeight ?? 0}%`"
          :progress="detail?.canaryWeight ?? 0" />
        <StatCard :label="tt('inferenceRoute.ruleFailRate', '业务规则失败率')"
          :value="`${(quality?.ruleFailRate ?? 0).toFixed(1)}%`"
          :sub="`${tt('inferenceRoute.samples', '样本')} ${quality?.ruleSamples ?? 0}`"
          :over="(quality?.ruleFailRate ?? 0) > 20" />
        <StatCard :label="tt('inferenceRoute.failRate', 'judge 失败率')"
          :value="`${(quality?.failRate ?? 0).toFixed(1)}%`"
          :sub="`${tt('inferenceRoute.samples', '样本')} ${quality?.samples ?? 0}`"
          :over="(quality?.failRate ?? 0) > 20" />
        <StatCard :label="tt('inferenceRoute.events', '事件数')" :value="events.length" />
      </section>

      <div class="layout">
        <section class="panel weight-panel">
          <header class="panel__head">
            <h2>{{ tt('inferenceRoute.weightControl', '权重控制') }}</h2>
            <span class="hint">{{ tt('inferenceRoute.weightHint', '会话级 sticky；同一 session 不跨版本') }}</span>
          </header>

          <div class="weight-display">
            <span class="weight-number">{{ weight }}%</span>
            <span class="weight-caption">canary</span>
          </div>
          <input v-model.number="weight" class="weight-range" type="range" min="0" max="100" step="1">
          <div class="weight-presets">
            <button v-for="w in weightOptions" :key="w" class="preset" :class="{ 'is-active': weight === w }"
              type="button" @click="setWeight(w)">{{ w }}%</button>
          </div>

          <div v-if="canaryEndpoint && canaryEndpoint.status !== 'running' && weight > 0" class="warning">
            <PhWarningCircle :size="16" />
            <span>{{ tt('inferenceRoute.canaryNotRunning', 'canary 端点未运行；权重 >0 时会自动回退 stable。') }}</span>
          </div>

          <div class="weight-actions">
            <button class="btn btn--primary" type="button" :disabled="savingWeight || weight === detail?.canaryWeight"
              @click="saveWeight">
              <PhCheck :size="15" />
              {{ savingWeight ? tt('common.loading', '加载中...') : tt('inferenceRoute.saveWeight', '保存权重') }}
            </button>
            <button class="btn btn--danger" type="button" :disabled="!detail || detail.canaryWeight === 0"
              @click="rollbackVisible = true">
              <PhArrowUUpLeft :size="15" /> {{ tt('inferenceRoute.manualRollback', '手动回滚') }}
            </button>
            <span class="hint">{{ tt('inferenceRoute.manualPromote', '手动晋级；自动回滚作为安全兜底') }}</span>
          </div>
        </section>

        <section class="panel">
          <header class="panel__head">
            <h2>{{ tt('inferenceRoute.branches', '分支端点') }}</h2>
          </header>
          <div class="branch">
            <div class="branch__label">stable</div>
            <div class="branch__body">
              <button class="branch__name" type="button" @click="router.push(`/inference/${detail?.stableEndpointId}`)">
                {{ stableEndpoint?.name || detail?.stableEndpointId || '—' }}
              </button>
              <StatusTag v-if="stableEndpoint" :status="stableEndpoint.status" type="inference" />
            </div>
          </div>
          <div class="branch">
            <div class="branch__label">canary</div>
            <div class="branch__body">
              <button class="branch__name" type="button" @click="router.push(`/inference/${detail?.canaryEndpointId}`)">
                {{ canaryEndpoint?.name || detail?.canaryEndpointId || '—' }}
              </button>
              <StatusTag v-if="canaryEndpoint" :status="canaryEndpoint.status" type="inference" />
            </div>
          </div>
          <div class="meta-row">
            <span>{{ tt('inferenceRoute.stickyKey', '粘性键') }}</span>
            <strong>{{ detail?.stickyKey || 'session' }}</strong>
          </div>
          <div class="meta-row">
            <span>{{ tt('inferenceRoute.updatedAt', '更新时间') }}</span>
            <strong>{{ formatDate(detail?.updatedAt || '') }}</strong>
          </div>
        </section>
      </div>

      <div class="layout">
        <section class="panel">
          <header class="panel__head">
            <h2>{{ tt('inferenceRoute.autoRollback', '自动回滚策略') }}</h2>
            <div class="panel__head-actions">
              <span class="hint">{{ tt('inferenceRoute.policyHint', '支持错误率/P95/judge 失败率联合判定') }}</span>
              <button class="btn btn--sm" type="button" @click="openPolicyEdit">
                <PhPencil :size="14" /> {{ tt('inferenceRoute.editPolicy', '编辑策略') }}
              </button>
            </div>
          </header>
          <dl class="policy-grid">
            <div><dt>{{ tt('inferenceRoute.policy.autoRollback', '启用') }}</dt><dd>{{ policyValue('autoRollback', 'true') }}</dd></div>
            <div><dt>{{ tt('inferenceRoute.policy.errorRate', '错误率阈值') }}</dt><dd>{{ policyValue('errorRate') }}%</dd></div>
            <div><dt>{{ tt('inferenceRoute.policy.p95Ratio', 'P95 倍数') }}</dt><dd>{{ policyValue('p95Ratio') }}x</dd></div>
            <div><dt>{{ tt('inferenceRoute.policy.minSamples', '最小请求样本') }}</dt><dd>{{ policyValue('minSamples') }}</dd></div>
            <div><dt>{{ tt('inferenceRoute.policy.cooldown', '冷却期') }}</dt><dd>{{ policyValue('cooldownSeconds') }}s</dd></div>
            <div><dt>{{ tt('inferenceRoute.policy.qualitySampleRate', 'judge 抽样率') }}</dt><dd>{{ policyValue('qualitySampleRate') }}</dd></div>
            <div><dt>{{ tt('inferenceRoute.policy.qualityMinSamples', 'judge 最小样本') }}</dt><dd>{{ policyValue('qualityMinSamples') }}</dd></div>
            <div><dt>{{ tt('inferenceRoute.policy.qualityFailRate', 'judge 失败率阈值') }}</dt><dd>{{ policyValue('qualityFailRate') }}%</dd></div>
          </dl>
          <div v-if="policy?.rules" class="rules-preview">
            <span class="hint">{{ tt('inferenceRoute.ruleConfig', '业务规则') }}</span>
            <pre>{{ JSON.stringify(policy.rules, null, 2) }}</pre>
          </div>
        </section>

        <section class="panel">
          <header class="panel__head">
            <h2>{{ tt('inferenceRoute.quality', 'Judge 质量') }}</h2>
            <select v-model="qualityWindow" class="select">
              <option value="5m">5m</option>
              <option value="15m">15m</option>
              <option value="1h">1h</option>
            </select>
          </header>
          <h3 class="quality-title">{{ tt('inferenceRoute.ruleQuality', '业务规则') }}</h3>
          <div class="quality-grid">
            <div><span>{{ tt('inferenceRoute.samples', '样本') }}</span><strong>{{ quality?.ruleSamples ?? 0 }}</strong></div>
            <div><span>{{ tt('inferenceRoute.failures', '失败') }}</span><strong>{{ quality?.ruleFailures ?? 0 }}</strong></div>
            <div><span>{{ tt('inferenceRoute.failRate', '失败率') }}</span><strong>{{ (quality?.ruleFailRate ?? 0).toFixed(1) }}%</strong></div>
          </div>
          <h3 class="quality-title">{{ tt('inferenceRoute.llmJudge', 'LLM Judge') }}</h3>
          <div class="quality-grid">
            <div><span>{{ tt('inferenceRoute.samples', '样本') }}</span><strong>{{ quality?.samples ?? 0 }}</strong></div>
            <div><span>{{ tt('inferenceRoute.failures', '失败') }}</span><strong>{{ quality?.failures ?? 0 }}</strong></div>
            <div><span>{{ tt('inferenceRoute.failRate', '失败率') }}</span><strong>{{ (quality?.failRate ?? 0).toFixed(1) }}%</strong></div>
          </div>
          <p class="hint">{{ tt('inferenceRoute.qualityHint', '业务规则逐条评估 canary 响应；judge 按比例抽样，未配置时保持 0。') }}</p>
        </section>
      </div>

      <section class="panel">
        <header class="panel__head">
          <h2>{{ tt('inferenceRoute.timeline', '事件时间线') }}</h2>
        </header>
        <ol v-if="events.length" class="events">
          <li v-for="event in events" :key="event.id" class="event" :class="eventTone(event.eventType)">
            <span class="event__dot" />
            <div class="event__body">
              <div class="event__line">
                <strong>{{ eventLabel(event.eventType) }}</strong>
                <span v-if="eventWeight(event)" class="event__weight">{{ eventWeight(event) }}</span>
                <span class="event__time">{{ formatDate(event.createdAt || '') }}</span>
              </div>
              <div class="event__meta">
                <span v-if="event.operator">{{ event.operator }}</span>
                <span v-if="event.reason">{{ event.reason }}</span>
              </div>
              <details v-if="event.metricsJson" class="event__metrics">
                <summary>{{ tt('inferenceRoute.metrics', '指标快照') }}</summary>
                <pre>{{ event.metricsJson }}</pre>
              </details>
            </div>
          </li>
        </ol>
        <p v-else class="hint">{{ tt('inferenceRoute.noEvents', '暂无事件') }}</p>
      </section>
    </template>

    <Modal :visible="policyVisible" :title="tt('inferenceRoute.editPolicy', '编辑门禁策略')" size="lg"
      @close="policyVisible = false">
      <label class="field">
        <span class="field__label">{{ tt('inferenceRoute.gatePolicy', '门禁/回滚策略（JSON）') }}</span>
        <textarea v-model="policyDraft" class="field__control field__textarea" rows="14" spellcheck="false" />
      </label>
      <template #footer>
        <button class="btn" type="button" @click="policyVisible = false">{{ tt('common.cancel', '取消') }}</button>
        <button class="btn btn--primary" type="button" :disabled="policySaving" @click="savePolicy">
          {{ policySaving ? tt('common.loading', '加载中...') : tt('common.save', '保存') }}
        </button>
      </template>
    </Modal>

    <ConfirmDialog v-model:visible="rollbackVisible"
      :title="tt('inferenceRoute.manualRollback', '手动回滚')"
      :message="tt('inferenceRoute.rollbackConfirm', '确定将 canary 权重置 0 并回滚到 stable？该操作会写入审计事件。')"
      danger
      :confirm-text="rollingBack ? tt('common.loading', '加载中...') : tt('inferenceRoute.manualRollback', '手动回滚')"
      @confirm="doRollback" />

    <button class="floating-back" type="button" @click="router.push('/inference/canary')">
      <PhArrowLeft :size="15" /> {{ tt('inferenceRoute.back', '返回灰度发布') }}
    </button>
  </div>
</template>

<style scoped>
.detail-head { display: flex; justify-content: space-between; gap: var(--space-4); margin-bottom: var(--space-4); }
.detail-head__main h1 { margin: var(--space-1) 0 0; font-size: var(--fs-h1); line-height: var(--lh-h1); }
.detail-head__actions { display: flex; align-items: flex-start; gap: var(--space-2); }
.subtitle { margin: 2px 0 0; color: var(--text-tertiary); font-size: var(--fs-small); font-family: ui-monospace, monospace; }
.back { display: inline-flex; align-items: center; gap: 4px; border: none; background: none; padding: 0; color: var(--text-secondary); cursor: pointer; }
.stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--space-3); margin-bottom: var(--space-4); }
.layout { display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(0, 1fr); gap: var(--space-4); margin-bottom: var(--space-4); }
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); box-shadow: var(--shadow-sm); }
.panel__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-4); }
.panel__head h2 { margin: 0; font-size: var(--fs-h3); }
.hint { color: var(--text-tertiary); font-size: var(--fs-small); }
.weight-display { display: flex; align-items: baseline; gap: var(--space-2); margin-bottom: var(--space-2); }
.weight-number { font-size: 42px; line-height: 1; font-weight: var(--fw-semibold); color: var(--color-primary); }
.weight-caption { color: var(--text-tertiary); text-transform: uppercase; letter-spacing: 0.08em; font-size: var(--fs-caption); }
.weight-range { width: 100%; accent-color: var(--color-primary); }
.weight-presets { display: flex; flex-wrap: wrap; gap: var(--space-2); margin: var(--space-3) 0; }
.preset { height: 30px; padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-full); background: var(--bg-surface); color: var(--text-secondary); cursor: pointer; }
.preset.is-active { border-color: var(--color-primary); color: var(--color-primary); background: var(--color-primary-soft); }
.warning { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); background: var(--color-warning-soft); color: var(--color-warning); font-size: var(--fs-small); }
.weight-actions { display: flex; align-items: center; gap: var(--space-3); margin-top: var(--space-4); }
.branch { display: flex; gap: var(--space-3); padding: var(--space-3) 0; border-bottom: 1px solid var(--border); }
.branch__label { width: 60px; color: var(--text-tertiary); font-size: var(--fs-small); text-transform: uppercase; }
.branch__body { display: flex; flex-direction: column; align-items: flex-start; gap: 4px; }
.branch__name { border: none; background: none; padding: 0; color: var(--color-primary); cursor: pointer; text-align: left; }
.meta-row { display: flex; justify-content: space-between; gap: var(--space-3); padding-top: var(--space-3); font-size: var(--fs-small); color: var(--text-secondary); }
.policy-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-3) var(--space-5); margin: 0; }
.policy-grid div { display: flex; justify-content: space-between; gap: var(--space-3); border-bottom: 1px dashed var(--border); padding-bottom: var(--space-2); }
.policy-grid dt { color: var(--text-tertiary); font-size: var(--fs-small); }
.policy-grid dd { margin: 0; font-weight: var(--fw-medium); }
.quality-title { margin: var(--space-3) 0 var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.quality-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--space-3); }
.quality-grid div { padding: var(--space-3); border-radius: var(--radius-md); background: var(--bg-hover); display: flex; flex-direction: column; gap: 4px; }
.quality-grid span { color: var(--text-tertiary); font-size: var(--fs-small); }
.quality-grid strong { font-size: var(--fs-h2); }
.rules-preview { margin-top: var(--space-3); }
.rules-preview pre { margin: var(--space-2) 0 0; padding: var(--space-3); border-radius: var(--radius-md); background: var(--bg-hover); overflow: auto; max-height: 180px; font-size: var(--fs-mono); }
.events { list-style: none; padding: 0; margin: 0; }
.event { position: relative; display: flex; gap: var(--space-3); padding-bottom: var(--space-4); }
.event:not(:last-child)::before { content: ''; position: absolute; left: 5px; top: 14px; bottom: 0; width: 2px; background: var(--border); }
.event__dot { flex: none; width: 12px; height: 12px; margin-top: 4px; border-radius: 50%; background: var(--color-neutral); }
.event.is-done .event__dot { background: var(--color-success); }
.event.is-active .event__dot { background: var(--color-primary); }
.event.is-danger .event__dot { background: var(--color-danger); }
.event__body { flex: 1; min-width: 0; }
.event__line { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); }
.event__weight { padding: 1px 6px; border-radius: var(--radius-sm); background: var(--bg-hover); color: var(--text-secondary); font-size: var(--fs-caption); }
.event__time { margin-left: auto; color: var(--text-tertiary); font-size: var(--fs-small); }
.event__meta { display: flex; flex-wrap: wrap; gap: var(--space-3); margin-top: 2px; color: var(--text-secondary); font-size: var(--fs-small); }
.event__metrics { margin-top: var(--space-2); font-size: var(--fs-small); }
.event__metrics pre { margin: var(--space-2) 0 0; padding: var(--space-3); border-radius: var(--radius-md); background: var(--bg-hover); overflow: auto; max-height: 220px; }
.error-panel { display: flex; align-items: center; gap: var(--space-3); color: var(--color-danger); }
.floating-back { position: fixed; right: var(--space-5); bottom: var(--space-5); display: none; }
.btn { display: inline-flex; align-items: center; gap: var(--space-1); height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.btn--danger { color: var(--color-danger); border-color: var(--color-danger); background: transparent; }
.btn--sm { height: 30px; padding: 0 var(--space-3); font-size: var(--fs-small); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.panel__head-actions { display: flex; align-items: center; gap: var(--space-2); }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { font-size: var(--fs-small); color: var(--text-secondary); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.field__textarea { height: auto; padding: var(--space-3); font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); resize: vertical; }
@media (max-width: 1000px) { .stats { grid-template-columns: repeat(2, minmax(0, 1fr)); } .layout { grid-template-columns: 1fr; } }
@media (max-width: 560px) { .stats { grid-template-columns: 1fr; } .detail-head { flex-direction: column; } .policy-grid { grid-template-columns: 1fr; } .floating-back { display: inline-flex; } }
</style>
