<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * DatasetVersionDetailView 数据集版本详情 —— 对照数据集规划 第 5 步
 *
 * 版本元信息 + 文件预览（层级浏览器，可预览已上传文件）。
 * 后端每“版本”为一行记录，versionId 即该行 ID，可直接 GET /datasets/{versionId}。
 */
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhArrowLeft, PhFolderOpen, PhCaretDown } from '@phosphor-icons/vue'
import { ErrorState, FileBrowser, PageHeader, StatusTag } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { usePolling } from '@/composables/usePolling'
import { getDataset, listDatasetTree } from '@/api/datasets'
import { datasetFileLoader, datasetFileUrlLoader, datasetArchiveLoader, datasetParquetLoader } from '@/api/filePreview'
import type { Dataset } from '@/api/types'
import { tt } from '@/utils/i18nText'

const route = useRoute()
const router = useRouter()
const toast = useToast()
const { formatBytes, formatNumber, formatDate } = useLocale()

const datasetId = computed(() => String(route.params.id))
const versionId = computed(() => String(route.params.versionId))

const dataset = ref<Dataset | null>(null)
const version = ref<Dataset | null>(null)
const loading = ref(true)
const failed = ref(false)

/** 文件预览区折叠（记忆偏好，默认展开）。 */
const previewExpanded = ref(readPreviewExpanded())
function readPreviewExpanded(): boolean {
  try {
    return localStorage.getItem('maas.dataset.previewExpanded') !== '0'
  } catch {
    return true
  }
}
function togglePreview(): void {
  previewExpanded.value = !previewExpanded.value
  try {
    localStorage.setItem('maas.dataset.previewExpanded', previewExpanded.value ? '1' : '0')
  } catch { /* ignore */ }
}

async function load(silent = false): Promise<void> {
  if (!silent) {
    loading.value = true
    failed.value = false
  }
  try {
    const [d, v] = await Promise.all([getDataset(datasetId.value), getDataset(versionId.value)])
    dataset.value = d
    version.value = v
  } catch (e) {
    if (!silent) {
      failed.value = true
      toast.error((e as Error).message)
    }
  } finally {
    if (!silent) loading.value = false
    polling.sync()
  }
}

/** 版本导入中（syncing）时 3s 轮询。 */
const polling = usePolling(
  () => load(true),
  () => version.value?.status === 'syncing',
  3000
)

function back(): void {
  void router.push(`/datasets/${datasetId.value}`)
}

onMounted(load)
</script>

<template>
  <div>
    <ErrorState v-if="failed && !loading" @retry="load" />

    <template v-else>
      <PageHeader
        :title="`${dataset?.name || '...'} / v${version?.version ?? ''}`"
        :breadcrumb="[
          { label: tt('dataset.title', '数据集管理'), to: '/datasets' },
          { label: dataset?.name || '', to: `/datasets/${datasetId}` },
          { label: `v${version?.version ?? ''}` }
        ]"
      >
        <template #actions>
          <StatusTag v-if="version" :status="version.status" type="dataset" />
          <button class="btn" type="button" @click="back">
            <PhArrowLeft :size="15" />
            {{ tt('datasetVersion.backToDataset', '返回数据集') }}
          </button>
        </template>
      </PageHeader>

      <!-- 版本元信息卡 -->
      <section class="panel">
        <h3 class="panel__title">{{ tt('datasetVersion.metaInfo', '版本元信息') }}</h3>
        <div v-if="loading" class="skeleton" />
        <dl v-else class="kv">
          <div><dt>{{ tt('datasetDetail.version', '版本') }}</dt><dd class="mono">v{{ version?.version ?? '-' }}</dd></div>
          <div><dt>{{ tt('common.status', '状态') }}</dt><dd><StatusTag v-if="version" :status="version.status" type="dataset" /></dd></div>
          <div><dt>{{ tt('dataset.sampleCount', '样本数') }}</dt><dd>{{ formatNumber(version?.sampleCount) }}</dd></div>
          <div><dt>{{ tt('baseModel.size', '大小') }}</dt><dd>{{ formatBytes(version?.sizeBytes) }}</dd></div>
          <div><dt>{{ tt('datasetDetail.importedAt', '导入时间') }}</dt><dd>{{ formatDate(version?.updatedAt, { withSeconds: true, withTimeZone: true }) }}</dd></div>
          <div class="kv--full"><dt>{{ tt('datasetVersion.note', '备注') }}</dt><dd>{{ version?.description || tt('datasetVersion.noNote', '无备注') }}</dd></div>
        </dl>
      </section>

      <!-- 文件预览（层级浏览器；导入中可预览已上传文件并自动刷新） -->
      <section v-if="!loading" class="panel preview-cta">
        <button
          class="preview-cta__head"
          type="button"
          :aria-expanded="previewExpanded"
          @click="togglePreview"
        >
          <span class="preview-cta__icon"><PhFolderOpen :size="22" weight="fill" /></span>
          <div class="preview-cta__text">
            <h3 class="panel__title">{{ tt('preview.browseTitle', '文件预览') }}</h3>
            <p class="preview-cta__hint muted">
              {{ version?.status === 'syncing'
                ? tt('preview.partialHint', '导入进行中，可预览已上传文件（自动刷新）')
                : tt('preview.browseHint', '按目录浏览并预览文件内容，无需下载') }}
            </p>
          </div>
          <PhCaretDown class="preview-cta__caret" :class="{ 'is-open': previewExpanded }" :size="16" />
        </button>
        <div v-show="previewExpanded" class="preview-cta__body">
          <FileBrowser
            :fetch-tree="(p: string, sys?: boolean) => listDatasetTree(versionId, p, sys)"
            allow-system
            :loader="datasetFileLoader(versionId)"
            :url-loader="datasetFileUrlLoader(versionId)"
            :archive-loader="datasetArchiveLoader(versionId)"
            :parquet-loader="datasetParquetLoader(versionId)"
            :auto-refresh="version?.status === 'syncing'"
          />
        </div>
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
.panel__title {
  margin: 0 0 var(--space-3);
  font-size: var(--fs-h3);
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
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-mono);
}
.skeleton {
  height: 120px;
  border-radius: var(--radius-md);
  background: var(--bg-skeleton);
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
.preview-cta {
  border-color: color-mix(in srgb, var(--color-primary) 45%, var(--border));
  background: color-mix(in srgb, var(--color-primary) 4%, var(--bg-surface));
}
.preview-cta__head {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  width: 100%;
  margin-bottom: 0;
  padding: 0;
  border: none;
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
}
.preview-cta__head[aria-expanded='true'] {
  margin-bottom: var(--space-4);
}
.preview-cta__text {
  flex: 1;
}
.preview-cta__caret {
  color: var(--text-tertiary);
  flex: none;
  transition: transform var(--transition-fast);
}
.preview-cta__caret.is-open {
  transform: rotate(180deg);
}
.preview-cta__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--color-primary) 14%, transparent);
  color: var(--color-primary);
  flex: none;
}
.preview-cta__text .panel__title {
  margin: 0;
}
.preview-cta__hint {
  margin: 4px 0 0;
  font-size: var(--fs-small);
  line-height: 1.5;
}
.muted {
  color: var(--text-tertiary);
}
</style>
