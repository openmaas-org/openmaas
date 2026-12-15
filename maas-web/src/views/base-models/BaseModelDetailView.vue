<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * BaseModelDetailView 基座模型详情（Shell）。
 *
 * 页头 + 状态卡常驻；内容拆为 Tabs（概览 / 扫描分析 / 模型变体），
 * 由 `detail/` 子组件渲染，共享 `useBaseModelDetail`（provide/inject）。
 */
import { computed, provide, ref } from 'vue'
import { PhArrowLeft, PhCloudArrowDown, PhMagnifyingGlass, PhPencil, PhStack, PhSquaresFour, PhTrash } from '@phosphor-icons/vue'
import { ConfirmDialog, DetailTabs, ErrorState, PageHeader, RecordNav, SkeletonBlock, StatusTag } from '@/components/common'
import { useLocale } from '@/composables/useLocale'
import { useRecordNav } from '@/composables/useRecordNav'
import { useBackToList } from '@/composables/useBackToList'
import { listBaseModels } from '@/api/baseModels'
import type { BaseModel } from '@/api/types'
import { tt } from '@/utils/i18nText'
import PullDialog from './PullDialog.vue'
import EditBaseModelDialog from './EditBaseModelDialog.vue'
import VariantScanDialog from '@/components/basemodel/VariantScanDialog.vue'
import OverviewTab from '@/components/basemodel/detail/OverviewTab.vue'
import ScanTab from '@/components/basemodel/detail/ScanTab.vue'
import VariantsTab from '@/components/basemodel/detail/VariantsTab.vue'
import { BASE_MODEL_DETAIL_KEY, useBaseModelDetail, type DetailTab } from '@/components/basemodel/detail/useBaseModelDetail'

const d = useBaseModelDetail()
provide(BASE_MODEL_DETAIL_KEY, d)
const { formatBytes, formatDate } = useLocale()
const editVisible = ref(false)

/** 基座页面的低频/维护动作。 */
/** 上下翻页：沿用列表过滤/分页上下文（query: lp/ls/lk）。 */
const goBack = useBackToList('/base-models')
const nav = useRecordNav<BaseModel>({
  id: () => d.id,
  basePath: '/base-models',
  getId: (it) => String(it.id),
  fetchPage: (ctx) => listBaseModels({ page: ctx.page, size: ctx.size, keyword: ctx.keyword })
})

const tabs = computed(() => [
  { key: 'overview' as DetailTab, label: tt('baseModel.tab.overview', '概览'), icon: PhSquaresFour, badge: 0 },
  { key: 'scan' as DetailTab, label: tt('baseModel.tab.scan', '扫描分析'), icon: PhMagnifyingGlass, badge: d.scanBadgeCount },
  { key: 'variants' as DetailTab, label: tt('baseModel.tab.variants', '模型变体'), icon: PhStack, badge: d.variantsBadgeCount }
])
const tabModel = computed<string>({
  get: () => d.tab,
  set: (v) => d.setTab(v as DetailTab)
})
</script>

<template>
  <div>
    <ErrorState v-if="d.failed && !d.loading" @retry="d.load" />

    <template v-else>
      <PageHeader
        two-row
        :title="d.model?.name || '...'"
        :subtitle="d.model?.description || ''"
        :breadcrumb="[
          { label: tt('baseModel.title', '基座模型'), to: '/base-models' },
          { label: d.model?.name || '' }
        ]"
      >
        <template #nav>
          <RecordNav icon-only direction="horizontal"
            :has-prev="!!nav.prev.value"
            :has-next="!!nav.next.value"
            @prev="nav.goPrev"
            @next="nav.goNext"
          />
          <button class="btn" type="button" @click="goBack()"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button>
        </template>
        <template #actions>
          <button v-if="d.model?.status === 'available'" class="btn btn--primary" type="button"
            @click="$router.push({ path: '/pipeline/new', query: { path: 'TRAIN_DEPLOY', baseModelId: d.model?.id } })">
            {{ tt('baseModel.trainPipeline', '用此基座训练') }}
          </button>
          <button v-else class="btn btn--primary" type="button" @click="d.pullVisible = true">
            <PhCloudArrowDown :size="16" />
            {{ tt('baseModel.pull', '拉取') }}
          </button>
          <button v-if="d.model?.status === 'available'" class="btn" type="button"
            @click="$router.push({ path: '/pipeline/new', query: { path: 'DEPLOY_BASE', baseModelId: d.model?.id } })">
            {{ tt('baseModel.deployNow', '直接部署') }}
          </button>
          <span class="action-sep" aria-hidden="true"></span>
          <button v-if="d.model?.status === 'available'" class="btn" type="button" @click="d.pullVisible = true"><PhCloudArrowDown :size="16" />{{ tt('baseModel.pull', '拉取') }}</button>
          <button class="btn" type="button" @click="editVisible = true"><PhPencil :size="16" />{{ tt('baseModel.editMetadata', '编辑信息') }}</button>
          <span class="action-sep" aria-hidden="true"></span>
          <button class="btn btn--danger" type="button" @click="d.confirmVisible = true"><PhTrash :size="16" />{{ tt('common.delete', '删除') }}</button>
        </template>
      </PageHeader>

      <!-- 概览条（状态并入页头区域，常驻） -->
      <section class="overview-bar" :class="`tone-${d.statusConclusion.tone}`">
        <StatusTag v-if="d.model" :status="d.model.status" type="base-model" />
        <span class="overview-bar__sep" aria-hidden="true"></span>
        <span class="overview-bar__meta"><b>{{ tt('baseModel.size', '大小') }}</b> {{ formatBytes(d.model?.sizeBytes) }}</span>
        <span class="overview-bar__meta"><b>{{ tt('baseModel.weightFormat', '权重格式') }}</b> {{ d.model?.weightFormat || '-' }}</span>
        <span class="overview-bar__meta"><b>{{ tt('baseModel.updatedAt', '更新时间') }}</b> {{ formatDate(d.model?.updatedAt) }}</span>
        <span class="overview-bar__conclusion">{{ d.statusConclusion.text }}</span>
      </section>

      <!-- Tabs -->
      <DetailTabs v-model="tabModel" :tabs="tabs" sticky />

      <SkeletonBlock v-if="d.loading" class="panel" :lines="6" />
      <div v-else :id="`tabpanel-${d.tab}`" role="tabpanel" :aria-labelledby="`tab-${d.tab}`">
        <OverviewTab v-if="d.tab === 'overview'" />
        <ScanTab v-else-if="d.tab === 'scan'" />
        <VariantsTab v-else />
      </div>
    </template>

    <EditBaseModelDialog
      :visible="editVisible"
      :model="d.model"
      @close="editVisible = false"
      @success="editVisible = false; d.load()"
    />

    <PullDialog
      :visible="d.pullVisible"
      :model="d.model"
      @close="d.pullVisible = false"
      @success="d.onPullSuccess"
    />

    <ConfirmDialog
      v-model:visible="d.confirmVisible"
      :title="tt('baseModel.deleteTitle', '删除基座模型')"
      :message="tt('baseModel.deleteConfirm', '仅删除注册记录，已下载文件不受影响。')"
      danger
      @confirm="d.onDelete"
    />

    <ConfirmDialog
      v-model:visible="d.rejectVisible"
      :title="tt('baseModel.asset.rejectTitle', '拒绝该变体')"
      :message="tt('baseModel.asset.rejectConfirm', '拒绝后该变体为 blocked，不进入调度。是否继续？')"
      danger
      @confirm="d.onReject"
    />

    <ConfirmDialog
      v-model:visible="d.abandonVisible"
      :title="tt('baseModel.asset.abandonTitle', '永久禁用变体')"
      :message="tt('baseModel.asset.abandonConfirm', '禁用后该变体为终态，不再参与调度且不可恢复。')"
      danger
      @confirm="d.onAbandon"
    />

    <ConfirmDialog
      v-model:visible="d.scanConfirmVisible"
      :title="tt('scan.reanalyzeTitle', '重新分析')"
      :message="tt('scan.reanalyzeConfirm', '将重新分析与扫描，报告与变体数据会覆盖更新（历史事件保留）。是否继续？')"
      @confirm="d.doReanalyze"
    />

    <VariantScanDialog
      v-model:visible="d.scanVisible"
      :base-model-id="d.id"
      :variant="d.scanTarget"
      @changed="d.onScanChanged"
    />
  </div>
</template>

<style scoped>
.overview-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  margin-bottom: var(--space-4);
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-inline-start: 3px solid var(--color-neutral);
  border-radius: var(--radius-lg);
  font-size: var(--fs-small);
}
.overview-bar.tone-success { border-inline-start-color: var(--color-success); }
.overview-bar.tone-warning { border-inline-start-color: var(--color-warning); }
.overview-bar.tone-danger { border-inline-start-color: var(--color-danger); }
.overview-bar.tone-primary { border-inline-start-color: var(--color-primary); }
.overview-bar__sep { width: 1px; height: 16px; background: var(--border); }
.overview-bar__meta { color: var(--text-secondary); }
.overview-bar__meta b { color: var(--text-tertiary); font-weight: var(--fw-normal); margin-inline-end: var(--space-1); }
.overview-bar__conclusion { margin-inline-start: auto; font-weight: var(--fw-medium); color: var(--text-primary); }
.overview-bar.tone-success .overview-bar__conclusion { color: var(--color-success); }
.overview-bar.tone-warning .overview-bar__conclusion { color: var(--color-warning); }
.overview-bar.tone-danger .overview-bar__conclusion { color: var(--color-danger); }
.overview-bar.tone-primary .overview-bar__conclusion { color: var(--color-primary); }
.overview-bar.tone-neutral .overview-bar__conclusion { color: var(--text-secondary); }
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); margin-bottom: var(--space-4); }
.btn { display: inline-flex; align-items: center; gap: var(--space-1); height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.action-sep { width: 1px; height: 22px; flex: none; background: var(--border); }
</style>
