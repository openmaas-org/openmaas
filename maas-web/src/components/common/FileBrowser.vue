<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * FileBrowser 通用文件层级浏览器
 *
 * - 服务端懒加载目录（prefix），支持多级目录逐层浏览与面包屑；
 * - 点击文件复用通用 FilePreviewDialog 分片预览；
 * - 支持进行中自动刷新（如数据集导入 / 模型拉取）。
 *
 * 用法：传入 ``fetchTree``（按前缀取子目录/文件）与 ``loader``（分片加载器）。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { PhFolder, PhFile, PhCaretRight, PhArrowClockwise } from '@phosphor-icons/vue'
import FilePreviewDialog from '@/components/common/FilePreviewDialog.vue'
import CopyButton from '@/components/common/CopyButton.vue'
import type { FileChunkLoader, FileUrlLoader, ArchiveLoader, ParquetLoader } from '@/api/filePreview'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'

/** 目录层级响应（与各域接口同构）。 */
export interface TreeDir {
  name: string
  path: string
}

/** 文件项。 */
export interface TreeFile {
  name?: string
  path: string
  size: number
  /** 最后修改时间（ISO-8601；旧接口可能为空） */
  modifiedAt?: string | null
}

/** 层级响应。 */
export interface TreeResponse {
  prefix: string
  dirs: TreeDir[]
  files: TreeFile[]
}

const props = withDefaults(
  defineProps<{
    fetchTree: (prefix: string, includeSystem?: boolean) => Promise<TreeResponse>
    loader: FileChunkLoader
    urlLoader?: FileUrlLoader
    archiveLoader?: ArchiveLoader
    parquetLoader?: ParquetLoader
    /** 进行中自动刷新（间隔秒） */
    autoRefresh?: boolean
    refreshMs?: number
    /** 是否允许切换系统文件（_scan/_derivation 等） */
    allowSystem?: boolean
  }>(),
  { autoRefresh: false, refreshMs: 5000, allowSystem: false }
)

const { formatBytes, formatDate } = useLocale()

const prefix = ref('')
const dirs = ref<TreeDir[]>([])
const files = ref<TreeFile[]>([])
const loading = ref(false)
const failed = ref(false)
const showSystem = ref(false)

const previewVisible = ref(false)
const previewIndex = ref(0)
const previewFiles = computed(() => files.value.map((f) => ({ name: f.path, size: f.size })))

/** 面包屑：根 + 逐级目录。 */
const crumbs = computed(() => {
  const segs = prefix.value.split('/').filter(Boolean)
  const items: Array<{ label: string; prefix: string }> = [
    { label: tt('preview.rootDir', '根目录'), prefix: '' }
  ]
  let acc = ''
  for (const seg of segs) {
    acc += `${seg}/`
    items.push({ label: seg, prefix: acc })
  }
  return items
})

async function load(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const res = await props.fetchTree(prefix.value, showSystem.value)
    dirs.value = res.dirs
    files.value = res.files
  } catch {
    failed.value = true
    dirs.value = []
    files.value = []
  } finally {
    loading.value = false
  }
}

function openDir(path: string): void {
  prefix.value = path
  void load()
}

function toggleSystem(): void {
  showSystem.value = !showSystem.value
  prefix.value = ''
  void load()
}

function goPrefix(path: string): void {
  if (prefix.value === path) return
  prefix.value = path
  void load()
}

function openFile(row: TreeFile): void {
  const i = files.value.findIndex((f) => f.path === row.path)
  previewIndex.value = i >= 0 ? i : 0
  previewVisible.value = true
}

let timer: ReturnType<typeof setInterval> | null = null
function syncTimer(): void {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
  if (props.autoRefresh) {
    timer = setInterval(() => {
      // 跳过：预览打开/页面隐藏/上一轮仍在途（避免请求叠加）
      if (!previewVisible.value && !document.hidden && !loading.value) void load()
    }, props.refreshMs)
  }
}

watch(() => props.autoRefresh, syncTimer)
watch(() => props.refreshMs, syncTimer)

load()
syncTimer()
onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})

defineExpose({ reload: load })
</script>

<template>
  <div class="file-browser">
    <div class="file-browser__bar">
      <nav class="crumbs">
        <template v-for="(c, i) in crumbs" :key="c.prefix">
          <PhCaretRight v-if="i > 0" :size="12" class="crumbs__sep" />
          <button class="crumbs__item" type="button" :disabled="c.prefix === prefix" @click="goPrefix(c.prefix)">
            {{ c.label }}
          </button>
        </template>
      </nav>
      <div class="file-browser__actions">
        <label v-if="allowSystem" class="file-browser__system">
          <input :checked="showSystem" type="checkbox" @change="toggleSystem" />
          {{ tt('preview.showSystem', '系统文件') }}
        </label>
        <button class="btn btn--ghost btn--sm" type="button" :disabled="loading" @click="load">
          <PhArrowClockwise :size="14" />
          {{ tt('common.refresh', '刷新') }}
        </button>
      </div>
    </div>

    <div v-if="loading && !dirs.length && !files.length" class="file-browser__hint muted">
      {{ tt('common.loading', '加载中...') }}
    </div>
    <div v-else-if="failed" class="file-browser__hint">
      <span class="warn">{{ tt('preview.loadFailed', '目录加载失败') }}</span>
      <button class="link" type="button" @click="load">{{ tt('common.retry', '重试') }}</button>
    </div>
    <ul v-else-if="dirs.length || files.length" class="file-browser__list">
      <li v-for="d in dirs" :key="d.path" class="file-row">
        <button class="entry entry--dir" type="button" :title="d.path" @click="openDir(d.path)">
          <PhFolder :size="16" weight="fill" />
          <span class="entry__name">{{ d.name }}</span>
        </button>
        <CopyButton :text="d.path" :title="tt('common.copy', '复制')" />
      </li>
      <li v-for="f in files" :key="f.path" class="file-row">
        <button class="entry" type="button" :title="f.path" @click="openFile(f)">
          <PhFile :size="15" />
          <span class="entry__name">{{ f.path }}</span>
          <span class="entry__time muted">{{ formatDate(f.modifiedAt) }}</span>
          <span class="entry__size muted">{{ formatBytes(f.size) }}</span>
        </button>
        <CopyButton :text="f.path" :title="tt('common.copy', '复制')" />
      </li>
    </ul>
    <div v-else class="file-browser__hint muted">
      {{ tt('preview.emptyDir', '该目录暂无文件') }}
    </div>

    <FilePreviewDialog
      v-model:visible="previewVisible"
      :files="previewFiles"
      :loader="loader"
      :url-loader="urlLoader"
      :archive-loader="archiveLoader"
      :parquet-loader="parquetLoader"
      :start-index="previewIndex"
    />
  </div>
</template>

<style scoped>
.file-browser {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}
.file-browser__actions { display: inline-flex; align-items: center; gap: var(--space-3); }
.file-browser__system { display: inline-flex; align-items: center; gap: 4px; font-size: var(--fs-small); color: var(--text-secondary); }
.file-browser__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  flex-wrap: wrap;
}
.crumbs {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px;
  font-size: var(--fs-small);
}
.crumbs__sep {
  color: var(--text-tertiary);
}
.crumbs__item {
  border: none;
  background: transparent;
  color: var(--color-primary);
  cursor: pointer;
  padding: 2px 4px;
  border-radius: var(--radius-sm);
  font-size: var(--fs-small);
}
.crumbs__item:hover:not(:disabled) {
  background: var(--bg-muted);
}
.crumbs__item:disabled {
  color: var(--text-primary);
  cursor: default;
  font-weight: var(--fw-medium);
}
.file-browser__list {
  list-style: none;
  margin: 0;
  padding: 0;
  min-height: 180px;
  max-height: 420px;
  overflow: auto;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
}
.file-row {
  display: flex;
  align-items: center;
  border-bottom: 1px solid var(--border);
}
.file-row:last-child { border-bottom: none; }
.file-row .entry { flex: 1; width: auto; min-width: 0; border-bottom: none; }
.file-row > .copy-btn { margin-inline-end: var(--space-2); flex: none; }
.entry__time { flex: none; min-width: 128px; font-size: var(--fs-caption); text-align: end; white-space: nowrap; }
.entry {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  width: 100%;
  min-height: 40px;
  padding: var(--space-2) var(--space-4);
  border: none;
  background: transparent;
  color: var(--text-primary);
  text-align: left;
  cursor: pointer;
  font-size: var(--fs-body);
}
.entry:last-child {
  border-bottom: none;
}
.entry:hover {
  background: var(--bg-muted);
}
.entry:focus-visible {
  outline: 2px solid var(--color-primary);
  outline-offset: -2px;
}
.entry--dir {
  font-weight: var(--fw-medium);
}
.entry--dir svg {
  color: var(--color-primary);
}
.entry__name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.entry__size {
  font-size: var(--fs-small);
  flex: none;
}
.file-browser__hint {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  justify-content: center;
  min-height: 120px;
  border: 1px dashed var(--border);
  border-radius: var(--radius-md);
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.btn--sm {
  height: 30px;
  padding: 0 var(--space-3);
  font-size: var(--fs-small);
}
.warn {
  color: var(--color-warning);
}
.muted {
  color: var(--text-tertiary);
}
</style>
