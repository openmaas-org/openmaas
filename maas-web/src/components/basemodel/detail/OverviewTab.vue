<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 概览 Tab：基本信息 / 最近一次拉取 / 存储与校验 / 文件预览 / 全部拉取记录。 */
import { useRouter } from 'vue-router'
import { PhArrowsClockwise, PhCaretDown, PhEye, PhFolderOpen, PhPause, PhPlay, PhX } from '@phosphor-icons/vue'
import { CopyButton, DataTable, EmptyState, FileBrowser, ProgressBar, PullProgress, StatusChip, StatusHint, StatusTag } from '@/components/common'
import { pullTaskTone } from '@/utils/assetStatus'
import { useLocale } from '@/composables/useLocale'
import { baseModelFileLoader, baseModelFileUrlLoader, baseModelArchiveLoader, baseModelParquetLoader } from '@/api/filePreview'
import { listBaseModelTree } from '@/api/baseModels'
import { canCancelPull, canPausePull, canRepoPull, canResumePull, canRetryPull, isPullFailed } from '@/utils/pullLifecycle'
import { readableError } from '@/utils/pullText'
import { tt } from '@/utils/i18nText'
import { useBaseModelDetailContext } from './useBaseModelDetail'

const d = useBaseModelDetailContext()
const router = useRouter()
const { formatBytes, formatDate, formatRate, formatDuration } = useLocale()
</script>

<template>
  <div>
    <div class="grid">
      <section class="panel">
        <h3 class="panel__title">{{ tt('baseModel.basicInfo', '基本信息') }}</h3>
        <dl class="kv">
          <div><dt>{{ tt('baseModel.family', '系列') }}</dt><dd>{{ d.model?.family || '-' }}</dd></div>
          <div><dt>{{ tt('baseModel.parameterScale', '参数档位') }}</dt><dd>{{ d.model?.parameterScale || '-' }}</dd></div>
          <div><dt>{{ tt('baseModel.source', '来源') }}</dt><dd class="mono">{{ d.model?.sourceRepoId || '-' }}</dd></div>
          <div><dt>{{ tt('baseModel.version', '版本') }}</dt><dd>{{ d.model?.version || '-' }}</dd></div>
          <div><dt>{{ tt('baseModel.quantization', '量化') }}</dt><dd><StatusChip :label="d.model?.quantization || 'none'" :tone="d.model?.quantization && d.model.quantization !== 'none' ? 'info' : 'neutral'" /></dd></div>
          <div><dt>{{ tt('baseModel.license', '许可证') }}</dt><dd>{{ d.model?.license || '-' }}</dd></div>
          <div><dt>{{ tt('baseModel.commercialOk', '可商用') }}</dt><dd><StatusChip :label="d.model?.commercialOk ? tt('common.yes', '是') : tt('common.no', '否')" :tone="d.model?.commercialOk ? 'success' : 'neutral'" /></dd></div>
        </dl>
      </section>

      <section class="panel" :class="d.model?.latestPullTask ? ['panel--accent', `tone-${pullTaskTone(d.model.latestPullTask.status)}`] : []">
        <h3 class="panel__title">{{ tt('baseModel.recentPull', '最近一次拉取') }}</h3>
        <template v-if="d.model?.latestPullTask">
          <div class="recent">
            <span class="mono">{{ d.model.latestPullTask.id }}</span>
            <StatusTag :status="d.model.latestPullTask.status" type="pull-task" />
          </div>
          <PullProgress
            :progress="d.model.latestPullTask.progress"
            :status="d.model.latestPullTask.status"
            :downloaded-bytes="d.model.latestPullTask.downloadedBytes"
            :total-bytes="d.model.latestPullTask.totalBytes"
            :reused-bytes="d.model.latestPullTask.reusedBytes"
            :completed-files="d.model.latestPullTask.completedFiles"
            :total-files="d.model.latestPullTask.totalFiles"
            :retry-count="d.model.latestPullTask.retryCount"
            :rate="d.rate.rateOf(d.model.latestPullTask.id) ?? d.latestAvgRate"
            :eta="d.rate.etaOf(d.model.latestPullTask.id, d.model.latestPullTask.totalBytes || 0) ?? d.latestAvgEta"
          />
          <StatusHint
            v-if="d.model.latestPullTask.status === 'failed' && d.model.latestPullTask.errorMessage"
            class="recent__hint"
            plain
            tone="danger"
            :message="readableError(d.model.latestPullTask.errorMessage)"
          >
            <template #action>
              <router-link class="link" :to="`/pull-tasks/${d.model.latestPullTask.id}`">{{ tt('pullTask.viewLog', '查看日志') }}</router-link>
            </template>
          </StatusHint>
          <div class="recent__actions">
            <button class="link link--muted" type="button" @click="router.push(`/pull-tasks/${d.model.latestPullTask.id}`)">
              <PhEye :size="14" /> {{ tt('common.detail', '详情') }}
            </button>
            <span class="actions-sep" aria-hidden="true"></span>
            <button v-if="canRepoPull(d.latestStatus)" class="link link--primary" type="button" @click="d.pullVisible = true">
              <PhArrowsClockwise :size="14" /> {{ tt('baseModel.rerun', '重新运行') }}
            </button>
            <button v-if="canRetryPull(d.latestStatus)" class="link link--primary" type="button" @click="d.pullVisible = true">
              <PhArrowsClockwise :size="14" /> {{ tt('baseModel.retry', '重试') }}
            </button>
            <button v-if="canPausePull(d.latestStatus)" class="link link--muted" type="button" @click="d.onPauseLatest">
              <PhPause :size="14" /> {{ tt('baseModel.pause', '暂停') }}
            </button>
            <button v-if="canResumePull(d.latestStatus)" class="link link--muted" type="button" @click="d.onResumeLatest">
              <PhPlay :size="14" /> {{ tt('baseModel.resume', '恢复') }}
            </button>
            <button v-if="canCancelPull(d.latestStatus)" class="link link--danger" type="button" @click="d.onCancelLatest">
              <PhX :size="14" /> {{ tt('baseModel.cancel', '取消') }}
            </button>
            <span v-if="isPullFailed(d.latestStatus)" class="muted auto-retry">{{ tt('pullTask.autoRetrying', '自动重试中') }}</span>
          </div>
        </template>
        <EmptyState
          v-else
          :title="tt('baseModel.noPull', '尚未发起拉取')"
          :description="tt('baseModel.noPullDesc', '点击拉取将权重下载到对象存储')"
          :action-text="tt('baseModel.pull', '拉取')"
          @action="d.pullVisible = true"
        />
      </section>

      <section class="panel">
        <h3 class="panel__title">{{ tt('baseModel.storage', '存储与校验') }}</h3>
        <dl class="kv kv--rows">
          <div><dt>{{ tt('baseModel.modelUri', '存储地址') }}</dt><dd>
            <span class="mono break">{{ d.model?.modelUri || '-' }}</span>
            <CopyButton :text="d.model?.modelUri || ''" />
          </dd></div>
          <div><dt>{{ tt('baseModel.checksum', '校验和') }}</dt><dd>
            <span class="mono break">{{ d.model?.checksum || '-' }}</span>
            <CopyButton :text="d.model?.checksum || ''" />
          </dd></div>
          <div><dt>{{ tt('baseModel.size', '大小') }}</dt><dd>{{ formatBytes(d.model?.sizeBytes) }}</dd></div>
          <div><dt>{{ tt('common.createdAt', '创建时间') }}</dt><dd>{{ formatDate(d.model?.createdAt) }}</dd></div>
          <div><dt>{{ tt('baseModel.updatedAt', '更新时间') }}</dt><dd>{{ formatDate(d.model?.updatedAt) }}</dd></div>
        </dl>
      </section>

      <section class="panel preview-cta">
        <button class="preview-cta__head" type="button" :aria-expanded="d.previewExpanded" @click="d.togglePreview">
          <span class="preview-cta__icon"><PhFolderOpen :size="22" weight="fill" /></span>
          <div class="preview-cta__text">
            <h3 class="panel__title">{{ tt('preview.browseTitle', '文件预览') }}</h3>
            <p class="preview-cta__hint muted">{{ tt('preview.browseHint', '按目录浏览并预览文件内容，无需下载') }}</p>
          </div>
          <PhCaretDown class="preview-cta__caret" :class="{ 'is-open': d.previewExpanded }" :size="16" />
        </button>
        <div v-show="d.previewExpanded" class="preview-cta__body">
          <FileBrowser
            :fetch-tree="(p: string, sys?: boolean) => listBaseModelTree(d.id, p, sys)"
            allow-system
            :loader="baseModelFileLoader(d.id)"
            :url-loader="baseModelFileUrlLoader(d.id)"
            :archive-loader="baseModelArchiveLoader(d.id)"
            :parquet-loader="baseModelParquetLoader(d.id)"
            :auto-refresh="d.model?.latestPullTask?.status === 'running' || d.model?.latestPullTask?.status === 'pending'"
          />
        </div>
      </section>
    </div>

    <section class="panel">
      <button class="panel__toggle" type="button" @click="d.pullsExpanded = !d.pullsExpanded">
        <PhCaretDown :size="14" :class="{ 'is-open': d.pullsExpanded }" />
        {{ tt('baseModel.allPulls', '全部拉取记录') }}（{{ d.pulls.length }}）
      </button>
      <div v-if="d.pullsExpanded" class="panel__body">
        <DataTable
          :columns="d.columns"
          :rows="d.pulls"
          :loading="d.pullsLoading"
          :empty-title="tt('baseModel.noPull', '尚未发起拉取')"
        >
          <template #cell-status="{ value }">
            <StatusTag :status="String(value)" type="pull-task" />
          </template>
          <template #cell-progress="{ value, row }">
            <div class="progress-cell">
              <ProgressBar :value="Number(value)" :show-label="true" />
              <span v-if="row.totalBytes" class="progress-cell__meta muted">{{ formatBytes(row.downloadedBytes) }} / {{ formatBytes(row.totalBytes) }}
                <template v-if="row.status === 'running' || row.status === 'paused'">
                  <template v-if="d.rate.rateOf(row.id)"> · {{ formatRate(d.rate.rateOf(row.id)) }}</template>
                  <template v-if="d.rate.etaOf(row.id, row.totalBytes) != null"> · {{ tt('pullTask.eta', '剩余') }} {{ formatDuration(d.rate.etaOf(row.id, row.totalBytes)) }}</template>
                </template>
              </span>
            </div>
          </template>
        </DataTable>
      </div>
    </section>
  </div>
</template>

<style scoped>
.grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--space-4); margin-bottom: var(--space-4); align-items: stretch; }
@media (max-width: 900px) { .grid { grid-template-columns: 1fr; } }
.panel { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); margin-bottom: var(--space-4); }
.panel--accent { border-inline-start: 3px solid var(--color-neutral); }
.panel--accent.tone-primary { border-inline-start-color: var(--color-primary); }
.panel--accent.tone-success { border-inline-start-color: var(--color-success); }
.panel--accent.tone-warning { border-inline-start-color: var(--color-warning); }
.panel--accent.tone-danger { border-inline-start-color: var(--color-danger); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h3); color: var(--text-primary); }
.kv { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-2) var(--space-5); margin: 0; }
.kv div { display: flex; justify-content: space-between; gap: var(--space-3); border-bottom: 1px dashed var(--border); padding-bottom: var(--space-1); }
.kv dt { color: var(--text-tertiary); font-size: var(--fs-small); }
.kv dd { margin: 0; color: var(--text-primary); }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
.recent { display: flex; align-items: center; gap: var(--space-3); margin-bottom: var(--space-3); }
.progress-cell { display: flex; flex-direction: column; gap: 2px; }
.progress-cell__meta { font-size: 11px; white-space: nowrap; }
.recent__actions { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-3); margin-top: var(--space-3); }
.recent__actions .link { display: inline-flex; align-items: center; gap: 4px; }
.actions-sep { width: 1px; height: 14px; background: var(--border); }
.panel__toggle { display: inline-flex; align-items: center; gap: var(--space-2); border: none; background: transparent; color: var(--text-primary); font-size: var(--fs-h3); cursor: pointer; }
.panel__toggle svg { transition: transform var(--transition-fast); }
.panel__toggle svg.is-open { transform: rotate(180deg); }
.panel__body { margin-top: var(--space-3); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; }
.link--danger { color: var(--color-danger); }
.muted { color: var(--text-tertiary); }
.preview-cta { border-color: color-mix(in srgb, var(--color-primary) 45%, var(--border)); background: color-mix(in srgb, var(--color-primary) 4%, var(--bg-surface)); }
.preview-cta__head { display: flex; align-items: center; gap: var(--space-3); width: 100%; margin-bottom: 0; padding: 0; border: none; background: transparent; color: inherit; text-align: left; cursor: pointer; }
.preview-cta__head[aria-expanded='true'] { margin-bottom: var(--space-4); }
.preview-cta__icon { display: inline-flex; align-items: center; justify-content: center; width: 40px; height: 40px; border-radius: var(--radius-md); background: color-mix(in srgb, var(--color-primary) 14%, transparent); color: var(--color-primary); flex: none; }
.preview-cta__text { flex: 1; }
.preview-cta__text .panel__title { margin: 0; }
.preview-cta__hint { margin: 4px 0 0; font-size: var(--fs-small); line-height: 1.5; }
.preview-cta__caret { color: var(--text-tertiary); flex: none; transition: transform var(--transition-fast); }
.preview-cta__caret.is-open { transform: rotate(180deg); }
.kv--rows { grid-template-columns: 1fr; }
.kv--rows dd { display: flex; align-items: center; gap: var(--space-2); min-width: 0; }
.kv--rows dd .break { word-break: break-all; min-width: 0; }
.auto-retry { font-size: var(--fs-small); }
</style>
