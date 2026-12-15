<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 训练配方详情（只读）：展示 trainers.yaml 中某配方的能力、超参、运行与镜像。 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft } from '@phosphor-icons/vue'
import { EmptyState, ErrorState, PageHeader } from '@/components/common'
import { getTrainerRecipes, type HyperparamSpec, type TrainerRecipe } from '@/api/training'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const id = computed(() => String(route.params.id))
const recipes = ref<TrainerRecipe[]>([])
const loading = ref(true)
const failed = ref(false)

const recipe = computed(() => recipes.value.find((r) => r.id === id.value) || null)
const control = computed(() => recipe.value?.capabilities?.control ?? null)
const controlBadges = computed(() => {
  const c = control.value
  if (!c) return []
  const out: string[] = []
  if (c.pause) out.push(tt('trainingDetail.controlPause', '暂停/恢复'))
  if (c.saveCheckpoint) out.push(tt('trainingDetail.controlSave', '手动保存'))
  if (c.periodicCheckpoint) out.push(tt('trainingDetail.controlPeriodic', '周期检查点'))
  if (c.resume) out.push(tt('trainingDetail.controlResume', '断点续训'))
  if (c.dynamicLr) out.push(tt('trainingDetail.controlDynamicLr', '动态学习率'))
  return out
})
const hyperRows = computed(() => {
  const hp = recipe.value?.hyperparams || {}
  return Object.entries(hp).map(([key, spec]) => ({ key, spec: spec as HyperparamSpec }))
})

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    recipes.value = await getTrainerRecipes()
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function fmt(v: unknown): string {
  if (v == null || v === '') return '—'
  return Array.isArray(v) ? v.join(', ') : String(v)
}

function hyperRange(s: HyperparamSpec): string {
  const parts: string[] = []
  if (s.minimum != null) parts.push(`≥${s.minimum}`)
  if (s.maximum != null) parts.push(`≤${s.maximum}`)
  if (s.enum) parts.push(`[${s.enum.map((x) => String(x)).join('|')}]`)
  if (s.items) parts.push(`${s.items}[]`)
  return parts.join(' ') || '—'
}

onMounted(load)
</script>

<template>
  <div class="page">
    <PageHeader :title="tt('page.trainerRecipe', '训练配方')" :subtitle="id">
      <template #actions>
        <button class="btn btn--ghost" type="button" @click="router.back()">
          <PhArrowLeft :size="15" /> {{ tt('common.back', '返回') }}
        </button>
      </template>
    </PageHeader>

    <ErrorState v-if="failed" :message="tt('common.loadFailed', '加载失败')" @retry="load" />
    <EmptyState v-else-if="loading" :title="tt('common.loading', '加载中…')" />
    <EmptyState v-else-if="!recipe" :title="tt('trainingDetail.recipeNotFound', '未找到该训练配方')" :description="id" />

    <div v-else class="panel-grid">
      <section class="panel panel--full">
        <h3 class="panel__title">{{ tt('trainingDetail.taskInfo', '任务信息') }}</h3>
        <dl class="kv kv--4">
          <div><dt>{{ tt('trainingDetail.metaTrainer', '配方') }}</dt><dd>{{ recipe.id }}</dd></div>
          <div><dt>{{ tt('trainingRecipe.displayName', '显示名') }}</dt><dd>{{ recipe.displayName || '—' }}</dd></div>
          <div><dt>{{ tt('trainingRecipe.framework', '框架') }}</dt><dd>{{ recipe.framework || '—' }}</dd></div>
          <div><dt>{{ tt('training.method', '训练方法') }}</dt><dd>{{ fmt(recipe.methods) }}</dd></div>
          <div><dt>{{ tt('trainingRecipe.parallelism', '并行') }}</dt><dd>{{ fmt(recipe.parallelism) }}</dd></div>
          <div><dt>{{ tt('training.precision', '精度') }}</dt><dd>{{ fmt(recipe.precision) }}</dd></div>
        </dl>
        <div v-if="control" class="control-row">
          <span class="muted">{{ tt('trainingDetail.controlCapability', '控制能力') }}</span>
          <span v-for="b in controlBadges" :key="b" class="control-chip">{{ b }}</span>
          <span v-if="!controlBadges.length" class="muted">{{ tt('trainingDetail.controlNone', '未接入训练控制') }}</span>
        </div>
        <p v-if="control?.notes" class="muted">{{ control.notes }}</p>
        <p v-if="recipe.notes" class="muted">{{ recipe.notes }}</p>
      </section>

      <section class="panel panel--full">
        <h3 class="panel__title">{{ tt('trainingDetail.hyperparams', '超参数') }}</h3>
        <table class="hp-table">
          <thead>
            <tr>
              <th>{{ tt('trainingRecipe.key', '键') }}</th>
              <th>{{ tt('trainingRecipe.type', '类型') }}</th>
              <th>{{ tt('trainingRecipe.default', '默认') }}</th>
              <th>{{ tt('trainingRecipe.range', '范围/取值') }}</th>
              <th>{{ tt('trainingRecipe.group', '分组') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in hyperRows" :key="row.key">
              <td><code>{{ row.key }}</code></td>
              <td>{{ row.spec.type || '—' }}</td>
              <td>{{ fmt(row.spec.default) }}</td>
              <td>{{ hyperRange(row.spec) }}</td>
              <td>{{ row.spec.group || '—' }}</td>
            </tr>
          </tbody>
        </table>
        <EmptyState v-if="!hyperRows.length" :title="tt('trainingDetail.noHyperparams', '该配方未声明超参数')" />
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('trainingRecipe.images', '运行时镜像') }}</h3>
        <dl class="kv kv--2">
          <div v-for="(img, vendor) in recipe.images" :key="vendor"><dt>{{ vendor }}</dt><dd class="wrap">{{ img }}</dd></div>
        </dl>
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('trainingRecipe.support', '支持级别') }}</h3>
        <dl class="kv kv--2">
          <div v-for="(lvl, vendor) in recipe.supportLevel" :key="vendor"><dt>{{ vendor }}</dt><dd>{{ lvl }}</dd></div>
        </dl>
        <ul v-if="recipe.knownLimits?.length" class="limits">
          <li v-for="(k, i) in recipe.knownLimits" :key="i">{{ k }}</li>
        </ul>
      </section>
    </div>
  </div>
</template>

<style scoped>
.panel-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-4); }
@media (max-width: 992px) { .panel-grid { grid-template-columns: 1fr; } }
.panel--full { grid-column: 1 / -1; }
.control-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: var(--space-3);
  font-size: var(--fs-small);
}
.control-chip {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: 999px;
  background: var(--color-primary-weak, rgba(64, 128, 255, 0.12));
  color: var(--color-primary);
  font-size: var(--fs-caption);
  white-space: nowrap;
}
.panel {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-5);
}
.panel__title { display: flex; align-items: center; gap: 8px; margin: 0 0 var(--space-3); font-size: var(--fs-h3); }
.panel__title::before { content: ''; width: 4px; height: 1.05em; border-radius: 2px; background: var(--color-primary); }
.kv { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--space-3) var(--space-5); margin: 0; }
.kv--2 { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.kv > div { display: flex; flex-direction: column; gap: 2px; min-width: 0; padding: var(--space-2) 0; border-bottom: 1px dashed var(--border); }
.kv dt { color: var(--text-secondary); font-size: var(--fs-small); }
.kv dd { margin: 0; color: var(--text-primary); font-weight: var(--fw-medium); word-break: break-all; }
@media (max-width: 992px) { .kv { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
.hp-table { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.hp-table th, .hp-table td { text-align: left; padding: 6px 8px; border-bottom: 1px dashed var(--border); }
.limits { margin: var(--space-2) 0 0; padding-left: var(--space-4); color: var(--text-secondary); font-size: var(--fs-small); }
</style>
