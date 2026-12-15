<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * EvalDetailView 评测任务详情 —— 对照评测模块 第 3 步
 *
 * 任务信息卡 + 评测结果卡（总分/命中/方法/门禁）+ 失败错误信息；无独立 results/logs 接口，
 * 指标取自任务详情内嵌 `metricsResultJson`。
 */
import { computed, onMounted, ref } from 'vue'
import { useBackToList } from '@/composables/useBackToList'
import { useRoute } from 'vue-router'
import { PhArrowLeft, PhWarningCircle } from '@phosphor-icons/vue'
import { ErrorState, PageHeader, StatCard, StatusTag } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { usePolling } from '@/composables/usePolling'
import { getEvalTask } from '@/api/eval'
import { getEvalSet } from '@/api/eval'
import { getArtifact } from '@/api/artifacts'
import { getInference } from '@/api/inference'
import { parseEvalMetrics, type EvalTask } from '@/api/types'
import { ApiError } from '@/api/client'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const goBack = useBackToList('/eval')
const toast = useToast()
const { formatDate } = useLocale()

const id = computed(() => String(route.params.id))
const task = ref<EvalTask | null>(null)
const artifactName = ref('')
const inferenceName = ref('')
const evalSetName = ref('')
const loading = ref(true)
const failed = ref(false)
const notFound = ref(false)

const metrics = computed(() => parseEvalMetrics(task.value?.metricsResultJson))

const scorePct = computed(() =>
  task.value?.score == null ? '—' : `${(task.value.score * 100).toFixed(2)}%`
)
const thresholdPct = computed(() =>
  metrics.value.threshold == null ? '—' : `${(metrics.value.threshold * 100).toFixed(2)}%`
)
const hitText = computed(() => {
  const m = metrics.value
  if (m.hits == null && m.total == null) return '—'
  return `${m.hits ?? 0}/${m.total ?? 0}`
})
const methodText = computed(() =>
  metrics.value.method ? tt(`evalMethod.${metrics.value.method}`, metrics.value.method) : '—'
)
const gateState = computed<'pass' | 'fail' | 'none'>(() => {
  if (task.value?.gatePassed == null) return 'none'
  return task.value.gatePassed ? 'pass' : 'fail'
})

async function load(silent = false): Promise<void> {
  if (!silent) {
    loading.value = true
    failed.value = false
    notFound.value = false
  }
  try {
    const t = await getEvalTask(id.value)
    task.value = t
    const [a, i, s] = await Promise.all([
      getArtifact(t.artifactId).then((x) => x.name).catch(() => ''),
      getInference(t.inferenceInstanceId || '').then((x) => x.name).catch(() => ''),
      getEvalSet(t.evalSetId).then((x) => x.name).catch(() => '')
    ])
    artifactName.value = a
    inferenceName.value = i
    evalSetName.value = s
  } catch (e) {
    if (silent) {
      if (import.meta.env.DEV) console.warn('[Polling] fetch failed:', e)
    } else if (e instanceof ApiError && e.code === 404) {
      notFound.value = true
    } else {
      failed.value = true
      toast.error((e as Error).message)
    }
  } finally {
    if (!silent) loading.value = false
    polling.sync()
  }
}

/** 任务处于过渡态（需轮询）。 */
const isTransitioning = computed(() => {
  const s = task.value?.status
  return s === 'pending' || s === 'running'
})

/** 3s 轮询：过渡态启动，终态停止，离开页面清理。 */
const polling = usePolling(
  () => load(true),
  () => isTransitioning.value,
  3000
)

/** 耗时（finishedAt - createdAt）。 */
const duration = computed(() => {
  const t = task.value
  if (!t?.finishedAt || !t.createdAt) return ''
  const ms = new Date(t.finishedAt).getTime() - new Date(t.createdAt).getTime()
  if (ms < 0) return ''
  const totalSec = ms / 1000
  if (totalSec < 60) return `${totalSec.toFixed(2)}s`
  const m = Math.floor(totalSec / 60)
  const sec = Math.round(totalSec % 60)
  return `${m}m ${sec}s`
})

onMounted(load)
</script>

<template>
  <div>
    <PageHeader :title="task?.name || tt('evalDetail.title', '评测详情')" :subtitle="tt('eval.subtitle', '用金标集评测制品质量并做门禁判断')">
      <template #actions>
        <StatusTag v-if="task" :status="task.status" type="eval" />
        <button class="btn" type="button" @click="goBack()">
          <PhArrowLeft :size="15" /> {{ tt('evalDetail.backToList', '返回列表') }}
        </button>
      </template>
    </PageHeader>

    <ErrorState v-if="notFound" :message="tt('evalDetail.notFound', '评测任务不存在')" @retry="() => goBack()" />
    <ErrorState v-else-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="() => load()" />

    <template v-else-if="loading">
      <div class="panel skeleton" />
      <div class="panel skeleton" />
    </template>

    <template v-else-if="task">
      <!-- 任务信息 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('evalDetail.taskInfo', '任务信息') }}</h3>
        <dl class="kv">
          <div><dt>{{ tt('evalDetail.evalType', '评测类型') }}</dt><dd>{{ tt(`evalType.${task.evalType}`, task.evalType) }}</dd></div>
          <div><dt>{{ tt('evalDetail.artifact', '制品') }}</dt><dd>{{ artifactName || task.artifactId }}</dd></div>
          <div><dt>{{ tt('evalDetail.inference', '推理实例') }}</dt><dd>{{ inferenceName || task.inferenceInstanceId }}</dd></div>
          <div><dt>{{ tt('evalDetail.evalSet', '金标集') }}</dt><dd>{{ evalSetName || task.evalSetId }}</dd></div>
          <div><dt>{{ tt('evalDetail.scoringMethod', '打分方法') }}</dt><dd>{{ methodText }}</dd></div>
          <div><dt>{{ tt('evalDetail.createdAt', '创建时间') }}</dt><dd>{{ formatDate(task.createdAt) }}</dd></div>
          <div><dt>{{ tt('evalDetail.completedAt', '完成时间') }}</dt><dd>{{ task.finishedAt ? formatDate(task.finishedAt) : tt('evalDetail.notCompleted', '未完成') }}</dd></div>
          <div v-if="duration"><dt>{{ tt('evalDetail.duration', '耗时') }}</dt><dd>{{ duration }}</dd></div>
        </dl>
      </section>

      <!-- 评测结果 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('evalDetail.evalResults', '评测结果') }}</h3>

        <p v-if="isTransitioning && !metrics.total" class="muted">
          {{ tt('evalDetail.noResults', '评测进行中，完成后将显示结果') }}
        </p>

        <template v-else>
          <p v-if="isTransitioning" class="muted partial">
            {{ tt('evalDetail.partial', '部分结果：已评测 {hits}/{total}', {
              hits: metrics.hits ?? 0, total: metrics.total ?? 0
            }) }}
          </p>
          <div class="stats">
            <StatCard :label="tt('evalDetail.totalScore', '总分')" :value="scorePct" />
            <StatCard :label="tt('evalDetail.hitCount', '命中数')" :value="hitText" />
            <StatCard :label="tt('evalDetail.scoringMethod', '打分方法')" :value="methodText" />
            <StatCard :label="tt('evalDetail.gateThreshold', '门禁阈值')" :value="thresholdPct" />
          </div>

          <div class="gate" :class="`gate--${gateState}`">
            <span class="gate__label">{{ tt('evalDetail.gateResult', '门禁结果') }}：</span>
            <span v-if="gateState === 'pass'" class="gate__value">{{ tt('evalDetail.passed', '通过') }}</span>
            <span v-else-if="gateState === 'fail'" class="gate__value">{{ tt('evalDetail.failed', '未通过') }}</span>
            <span v-else class="gate__value">{{ tt('evalDetail.noGate', '未设置门禁') }}</span>
          </div>

          <p class="muted small">{{ tt('evalDetail.noSampleDetail', '后端未提供样本级评分明细') }}</p>
        </template>
      </section>

      <!-- 错误信息 -->
      <section v-if="task.status === 'failed'" class="panel panel--danger">
        <h3 class="panel__title panel__title--danger">
          <PhWarningCircle :size="18" /> {{ tt('evalDetail.errorInfo', '错误信息') }}
        </h3>
        <dl class="kv">
          <div class="kv--full"><dt>{{ tt('evalDetail.errorSummary', '错误摘要') }}</dt><dd>{{ task.errorMessage || tt('evalDetail.unknownError', '未知错误') }}</dd></div>
        </dl>
      </section>
    </template>
  </div>
</template>

<style scoped>
.panel {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
  margin-bottom: var(--space-4);
}
.panel--danger {
  border-color: var(--color-danger);
}
.panel__title {
  margin: 0 0 var(--space-3);
  font-size: var(--fs-h3);
}
.panel__title--danger {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-danger);
}
.skeleton {
  height: 140px;
  background: var(--bg-hover);
}
.kv {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-2) var(--space-5);
  margin: 0;
}
.kv div {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  border-bottom: 1px dashed var(--border);
  padding-bottom: var(--space-1);
}
.kv--full {
  grid-column: 1 / -1;
}
.kv dt {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.kv dd {
  margin: 0;
  color: var(--text-primary);
}
.stats {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: var(--space-4);
  margin-bottom: var(--space-4);
}
.gate {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-md);
  background: var(--bg-hover);
}
.gate--pass .gate__value {
  color: var(--color-success);
  font-weight: var(--fw-semibold);
}
.gate--fail .gate__value {
  color: var(--color-danger);
  font-weight: var(--fw-semibold);
}
.gate--none .gate__value {
  color: var(--text-tertiary);
}
.gate__label {
  color: var(--text-secondary);
}
.muted {
  color: var(--text-tertiary);
}
.small {
  font-size: var(--fs-small);
  margin-top: var(--space-3);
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
</style>
