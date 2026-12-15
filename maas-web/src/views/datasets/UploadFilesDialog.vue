<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * UploadFilesDialog 追加文件/文件夹 —— 本地（上传）来源数据集
 *
 * - 目标前缀为当前版本根 v1/；默认剥离所选顶层文件夹名（保留内部子目录）；
 * - 同名文件覆盖（上传前提示）；可选“新建版本后上传”；
 * - 分片 + 断点续传（复用 useDatasetUpload）。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { PhUploadSimple, PhFolder } from '@phosphor-icons/vue'
import { FormDialog } from '@/components/common'
import { createNextDatasetVersion, listDatasetFiles } from '@/api/datasets'
import { useDatasetUpload } from '@/composables/useDatasetUpload'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import type { Dataset } from '@/api/types'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; dataset?: Dataset | null }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'success', datasetId: string): void }>()

const toast = useToast()
const { formatBytes } = useLocale()

const files = ref<File[]>([])
const stripRoot = ref(true)
const newVersion = ref(false)
const existing = ref<Set<string>>(new Set())
const uploading = ref(false)
const uploader = ref<ReturnType<typeof useDatasetUpload> | null>(null)

/** 目标相对路径（与上传器一致：剥离顶层文件夹）。 */
function relPath(file: File, strip: boolean): string {
  const wp = (file as File & { webkitRelativePath?: string }).webkitRelativePath || ''
  if (wp && wp.includes('/')) {
    const segments = wp.split('/')
    if (strip) segments.shift()
    return segments.join('/')
  }
  return file.name
}

/** 映射后的目标路径（前 20 条预览）。 */
const preview = computed(() => files.value.slice(0, 20).map((f) => relPath(f, stripRoot.value)))
const totalSize = computed(() => files.value.reduce((sum, f) => sum + f.size, 0))
/** 将被覆盖的同名文件数（追加到当前版本时）。 */
const conflicts = computed(() => {
  if (newVersion.value) return 0
  return previewFilesAll.value.filter((p) => existing.value.has(p)).length
})
const previewFilesAll = computed(() => files.value.map((f) => relPath(f, stripRoot.value)))
const hasFolder = computed(() =>
  files.value.some((f) => ((f as File & { webkitRelativePath?: string }).webkitRelativePath || '').includes('/'))
)

watch(() => props.visible, async (open) => {
  if (open) {
    files.value = []
    stripRoot.value = true
    newVersion.value = false
    uploader.value = null
    uploading.value = false
    existing.value = new Set()
    if (props.dataset) {
      try {
        const list = await listDatasetFiles(props.dataset.id)
        existing.value = new Set(list.map((f) => f.path))
      } catch { /* ignore */ }
    }
    window.addEventListener('keydown', onKey)
  } else {
    window.removeEventListener('keydown', onKey)
  }
})
function onKey(e: KeyboardEvent): void { if (e.key === 'Escape') emit('close') }
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))

function onPickFiles(e: Event): void {
  const input = e.target as HTMLInputElement
  files.value = input.files ? Array.from(input.files) : []
}
function onDrop(e: DragEvent): void {
  e.preventDefault()
  files.value = e.dataTransfer?.files ? Array.from(e.dataTransfer.files) : []
}

async function submit(): Promise<void> {
  if (!props.dataset || !files.value.length || uploading.value) return
  uploading.value = true
  try {
    let targetId = props.dataset.id
    if (newVersion.value) {
      const created = await createNextDatasetVersion(props.dataset.id)
      targetId = String(created.id)
    }
    const up = useDatasetUpload(() => targetId, () => {
      toast.success(tt('dataset.appendDone', '追加完成'))
      emit('success', targetId)
    }, () => stripRoot.value)
    uploader.value = up
    await up.upload(files.value)
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="`${tt('dataset.appendFiles', '追加文件')} · ${props.dataset?.name || ''}`" :busy="uploading" @close="emit('close')">
          <div class="dialog__body">
            <p class="hint muted">
              {{ tt('dataset.appendHint', '上传到当前版本根 v1/；选择文件夹时默认剥离顶层文件夹名，仅保留其内容。') }}
            </p>
            <label class="dropzone" @dragover.prevent @drop="onDrop">
              <PhUploadSimple :size="20" />
              <span v-if="files.length">{{ tt('dataset.filesSelected', '已选择 {count} 个文件', { count: files.length }) }}</span>
              <span v-else>{{ tt('dataset.dropHintMulti', '点击选择或拖拽文件到此（可多选/目录）') }}</span>
              <input type="file" multiple hidden @change="onPickFiles" />
            </label>
            <label class="folder-pick">
              <PhFolder :size="15" />
              {{ tt('dataset.pickFolder', '选择文件夹') }}
              <input type="file" multiple webkitdirectory directory hidden @change="onPickFiles" />
            </label>

            <template v-if="files.length">
              <label v-if="hasFolder" class="opt">
                <input v-model="stripRoot" type="checkbox" />
                <span>{{ tt('dataset.stripRoot', '剥离顶层文件夹名（推荐）') }}</span>
              </label>
              <label class="opt">
                <input v-model="newVersion" type="checkbox" />
                <span>{{ tt('dataset.uploadNewVersion', '新建版本后上传') }}</span>
              </label>
              <p class="muted">{{ tt('estimate.size', '预计大小：{size}（{count} 个文件）', { size: formatBytes(totalSize), count: files.length }) }}
                <span v-if="conflicts" class="warn"> · {{ tt('dataset.conflictHint', '将覆盖 {n} 个同名文件', { n: conflicts }) }}</span>
              </p>
              <ul class="preview">
                <li v-for="(p, i) in preview" :key="i"><code>{{ p }}</code></li>
                <li v-if="files.length > preview.length" class="muted">… {{ files.length }}</li>
              </ul>
              <div v-if="uploader" class="progress">
                <div v-for="(it, i) in uploader.items" :key="i" class="progress__row">
                  <span class="name">{{ it.path }}</span>
                  <progress :value="it.uploaded" :max="it.size || 1" />
                  <span class="muted">{{ Math.round((it.uploaded / (it.size || 1)) * 100) }}%</span>
                </div>
              </div>
            </template>
          </div>
          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button type="button" class="btn btn--primary" :disabled="uploading || !files.length" @click="submit">
              {{ uploading ? tt('common.loading', '加载中...') : tt('common.confirm', '确认') }}
            </button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog { width: 560px; max-width: calc(100vw - var(--space-8)); background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); box-shadow: var(--shadow-lg); }
.dialog__header { display: flex; align-items: center; justify-content: space-between; padding: var(--space-4) var(--space-5); border-bottom: 1px solid var(--border); }
.dialog__title { margin: 0; font-size: var(--fs-h3); }
.dialog__close { border: none; background: transparent; color: var(--text-tertiary); cursor: pointer; }
.dialog__body { padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-3); }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-3); padding: var(--space-4) var(--space-5); border-top: 1px solid var(--border); }
.hint { margin: 0; font-size: var(--fs-small); }
.dropzone { display: flex; flex-direction: column; align-items: center; gap: var(--space-2); padding: var(--space-5); border: 1px dashed var(--border); border-radius: var(--radius-md); color: var(--text-secondary); cursor: pointer; }
.folder-pick { display: inline-flex; align-items: center; gap: var(--space-1); align-self: flex-start; padding: var(--space-1) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); font-size: var(--fs-small); cursor: pointer; }
.opt { display: flex; align-items: center; gap: var(--space-2); font-size: var(--fs-small); cursor: pointer; }
.preview { list-style: none; margin: 0; padding: var(--space-2) var(--space-3); max-height: 160px; overflow: auto; border: 1px solid var(--border); border-radius: var(--radius-md); font-size: var(--fs-small); }
.preview code { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.progress { display: flex; flex-direction: column; gap: var(--space-1); max-height: 160px; overflow: auto; }
.progress__row { display: grid; grid-template-columns: 1fr 120px 42px; align-items: center; gap: var(--space-2); font-size: var(--fs-small); }
.progress__row progress { width: 100%; }
.name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid transparent; border-radius: var(--radius-md); cursor: pointer; }
.btn--ghost { background: var(--bg-surface); border-color: var(--border); color: var(--text-primary); }
.btn--primary { background: var(--color-primary); color: var(--color-text-inverse); }
.warn { color: var(--color-warning); }
.muted { color: var(--text-tertiary); }
</style>
