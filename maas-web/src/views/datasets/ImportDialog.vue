<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ImportDialog 导入新版本 —— 对照数据集规划 第 3 步
 *
 * 后端导入接口待接入：提交调用 importDataset（规划端点），失败时 toast 错误。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { FormDialog } from '@/components/common'
import { importDataset, estimateDatasetImport, type DatasetImportEstimate } from '@/api/datasets'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import type { Dataset } from '@/api/types'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; dataset?: Dataset | null }>()
const emit = defineEmits<{
  (e: 'close'): void
  (e: 'success', importTaskId: string): void
}>()

const toast = useToast()
const { formatBytes } = useLocale()

/** 体积“较大”阈值（1GiB）。 */
const LARGE_BYTES = 1024 * 1024 * 1024

const source = ref<'huggingface' | 'modelscope' | 'oss'>('huggingface')
const submitting = ref(false)

// 体积估算 + 一次性确认（勾选后按钮可用）
const confirmed = ref(false)
const estimating = ref(false)
const estimate = ref<DatasetImportEstimate | null>(null)

/** 是否外部来源（HF/ModelScope/HTTP/主机路径/SFTP）。 */
const isExternal = computed(() => ['huggingface', 'modelscope', 'http', 'host', 'sftp']
  .includes(props.dataset?.source ?? ''))

/** 可编辑来源（需用户填写 URL/路径）：HTTP / 主机路径 / SFTP。 */
const repoEditable = computed(() => ['http', 'host', 'sftp'].includes(props.dataset?.source ?? ''))
const repoInput = ref('')
const httpFiles = ref('')

/**
 * 已注册仓库：优先取 dataset.repoId；历史数据可能缺失，回退用名称（形如 org/name）。
 */
const repoId = computed(() => {
  const explicit = props.dataset?.repoId?.trim()
  if (explicit) return explicit
  const name = props.dataset?.name?.trim() ?? ''
  return isExternal.value && name.includes('/') ? name : ''
})
/** 可编辑来源使用输入值，其余用注册的仓库 ID。 */
const effectiveRepo = computed(() =>
  repoEditable.value ? repoInput.value.trim() : repoId.value
)
const sourceWire = computed(() => {
  const s = props.dataset?.source
  if (s === 'modelscope') return 'modelscope'
  if (s === 'http') return 'http'
  if (s === 'host') return 'local'
  if (s === 'sftp') return 'sftp'
  return 'hf'
})
/** 支持的外部来源。 */
const supported = computed(() => {
  const s = props.dataset?.source
  return !s || ['huggingface', 'modelscope', 'http', 'host', 'sftp'].includes(s)
})
const sourceLabel = computed(() => {
  switch (props.dataset?.source) {
    case 'modelscope':
      return 'ModelScope'
    case 'huggingface':
      return 'HuggingFace'
    case 'http':
      return 'HTTP'
    case 'host':
      return tt('datasetSource.host', '主机路径')
    case 'sftp':
      return 'SFTP'
    case 'oss':
      return 'OSS'
    case 'local':
      return tt('datasetSource.local', '本地')
    default:
      return props.dataset?.source ?? '—'
  }
})

/** 估算状态文案。 */
const estimateStatus = computed(() => {
  if (estimating.value) return tt('estimate.estimating', '正在估算体积...')
  if (estimate.value) {
    return estimate.value.known ? tt('estimate.queryDone', '已获取') : tt('estimate.queryFailed', '获取失败')
  }
  return tt('estimate.queryIdle', '未查询')
})

/** 导入写入的版本：导入不新建版本，注册后首次导入即初始版本 v1。 */
const targetVersion = computed(() => `v${props.dataset?.version ?? 1}`)

watch(
  () => props.visible,
  (open) => {
    if (open) {
      source.value = 'huggingface'
      submitting.value = false
      confirmed.value = false
      estimate.value = null
      estimating.value = false
      repoInput.value = repoId.value
      httpFiles.value = ''
      if (!repoEditable.value && repoId.value) void loadEstimate()
      window.addEventListener('keydown', onKey)
    } else {
      window.removeEventListener('keydown', onKey)
    }
  }
)

/** Esc 关闭。 */
function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape') emit('close')
}
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))

async function loadEstimate(): Promise<void> {
  if (!repoId.value) return
  estimating.value = true
  try {
    const timeout = new Promise<DatasetImportEstimate>((_, reject) =>
      setTimeout(() => reject(new Error('estimate timeout')), 10000))
    estimate.value = await Promise.race([estimateDatasetImport(repoId.value), timeout])
  } catch {
    estimate.value = null
  } finally {
    estimating.value = false
  }
}

async function submit(): Promise<void> {
  if (!props.dataset || !effectiveRepo.value || !confirmed.value || !supported.value) return
  submitting.value = true
  try {
    const files = props.dataset?.source === 'http' && httpFiles.value.trim()
      ? httpFiles.value.split(/[\n,]+/).map((s) => s.trim()).filter(Boolean)
      : undefined
    const res = await importDataset(props.dataset.id, {
      source: sourceWire.value,
      repoId: effectiveRepo.value,
      files
    })
    toast.success(tt('dataset.importCreated', '导入任务已创建'))
    emit('success', res.taskId)
  } catch (e) {
    toast.error((e as Error).message || tt('dataset.importUnsupported', '导入接口后端待接入'))
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
        <FormDialog :title="tt('dataset.import', '导入')" :busy="submitting" width="460px" @close="emit('close')">
          <div class="dialog__body">
            <p class="hint">{{ tt('dataset.importIntoVersion', '导入到版本') }}：<strong>{{ targetVersion }}</strong></p>

            <div class="readonly">
              <div><span class="muted">{{ tt('dataset.name', '名称') }}</span><strong>{{ props.dataset?.name || '—' }}</strong></div>
              <div><span class="muted">{{ tt('common.source', '来源') }}</span><span>{{ sourceLabel }}</span></div>
              <div><span class="muted">{{ tt('dataset.registeredRepo', '仓库') }}</span><span>{{ repoId || '—' }}</span></div>
            </div>

            <p v-if="!supported" class="warn">{{ tt('dataset.importUnsupportedSource', '当前来源暂不支持导入（仅支持 HuggingFace / ModelScope / HTTP / 主机路径 / SFTP）') }}</p>

            <!-- 可编辑来源：HTTP / 主机路径 / SFTP -->
            <template v-else-if="repoEditable">
              <label class="field">
                <span class="field__label">
                  {{ props.dataset?.source === 'http' ? tt('dataset.httpUrl', '数据 URL / 清单地址')
                    : props.dataset?.source === 'sftp' ? tt('dataset.sftpUrl', 'SFTP 地址（sftp://user@host/path）')
                    : tt('dataset.hostPath', '主机路径（挂载路径）') }}
                </span>
                <input v-model="repoInput" class="field__control"
                  :placeholder="props.dataset?.source === 'sftp' ? 'sftp://user@host:22/data' : 'https://example.com/data/ 或 /mnt/data'" />
              </label>
              <label v-if="props.dataset?.source === 'http'" class="field">
                <span class="field__label">{{ tt('dataset.httpFiles', '文件模式/URL（每行一个，可空=全部）') }}</span>
                <textarea v-model="httpFiles" class="field__control field__control--area" rows="3" placeholder="*.jsonl&#10;https://example.com/x.bin"></textarea>
              </label>
              <div class="estimate">
                <div class="estimate__head">
                  <p class="estimate__title">{{ tt('estimate.confirmTitle', '确认导入') }}</p>
                  <span class="muted">{{ tt('estimate.sourceNoteNamed', '来源：{source}', { source: sourceLabel }) }}</span>
                </div>
                <label class="confirm-check">
                  <input v-model="confirmed" type="checkbox" />
                  <span>{{ tt('estimate.iUnderstand', '我已了解，继续导入') }}</span>
                </label>
              </div>
            </template>

            <template v-else>
              <div v-if="repoId" class="repo-actions">
                <button class="btn" type="button" :disabled="estimating" @click="loadEstimate">
                  {{ tt('estimate.queryButton', '查询大小') }}
                </button>
                <span class="muted">{{ estimateStatus }}</span>
              </div>
              <p v-else class="warn">{{ tt('dataset.importNoRepo', '缺少仓库信息（本地注册或未填写仓库 ID），无法按仓库导入') }}</p>

              <div v-if="repoId" class="estimate">
                <div class="estimate__head">
                  <p class="estimate__title">{{ tt('estimate.confirmTitle', '确认导入') }}</p>
                  <span class="muted">{{ tt('estimate.sourceNoteNamed', '来源：{source}', { source: sourceLabel }) }}</span>
                </div>
                <p v-if="estimating" class="muted">{{ tt('estimate.estimating', '正在估算体积...') }}</p>
                <template v-else-if="estimate?.known">
                  <p>{{ tt('estimate.size', '预计大小：{size}（{count} 个文件）', { size: formatBytes(estimate.totalBytes), count: estimate.fileCount }) }}</p>
                  <p v-if="estimate.totalBytes >= LARGE_BYTES" class="warn">
                    {{ tt('estimate.largeWarning', '该仓库较大，下载可能耗时并占用存储空间') }}
                  </p>
                  <div v-if="estimate.largeFiles.length" class="estimate__files">
                    <span class="muted">{{ tt('estimate.largeFiles', '较大文件') }}</span>
                    <ul>
                      <li v-for="f in estimate.largeFiles" :key="f.path">
                        <code>{{ f.path }}</code>
                        <span>{{ formatBytes(f.size) }}</span>
                      </li>
                    </ul>
                  </div>
                </template>
                <p v-else class="muted">{{ tt('estimate.unknown', '无法获取体积信息，可直接继续') }}</p>
                <label class="confirm-check">
                  <input v-model="confirmed" type="checkbox" />
                  <span>{{ tt('estimate.iUnderstand', '我已了解，继续导入') }}</span>
                </label>
              </div>
            </template>
          </div>
          <template #footer>
            <button type="button" class="btn btn--ghost" @click="emit('close')">{{ tt('common.cancel', '取消') }}</button>
            <button
              type="button"
              class="btn btn--primary"
              :disabled="submitting || estimating || !effectiveRepo || !confirmed || !supported"
              @click="submit"
            >
              {{ submitting ? tt('common.loading', '加载中...') : tt('common.confirm', '确认导入') }}
            </button>
          </template>
        </FormDialog>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.dialog-overlay {
  position: fixed;
  inset: 0;
  z-index: 1000;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--overlay);
}
.dialog {
  width: 460px;
  max-width: calc(100vw - var(--space-8));
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
}
.dialog__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--border);
}
.dialog__title {
  margin: 0;
  font-size: var(--fs-h3);
  font-weight: var(--fw-semibold);
}
.dialog__close {
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
}
.dialog__body {
  padding: var(--space-5);
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}
.hint {
  margin: 0;
  color: var(--text-secondary);
}
.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}
.field__label {
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.field__control {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
}
.field__control--area {
  height: auto;
  padding: var(--space-2) var(--space-3);
  resize: vertical;
  font-family: inherit;
}
.dialog__footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-top: 1px solid var(--border);
}
.btn {
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  font-size: var(--fs-body);
  cursor: pointer;
}
.btn--ghost {
  background: var(--bg-surface);
  border-color: var(--border);
  color: var(--text-primary);
}
.btn--primary {
  background: var(--color-primary);
  color: var(--color-text-inverse);
}
.dialog-enter-active,
.dialog-leave-active {
  transition: opacity var(--transition-normal);
}
.dialog-enter-from,
.dialog-leave-to {
  opacity: 0;
}
.estimate {
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-muted);
  font-size: var(--fs-body);
}
.estimate__title {
  margin: 0 0 var(--space-2);
  font-weight: var(--fw-semibold);
}
.estimate__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
}
.estimate__head .estimate__title {
  margin-bottom: var(--space-2);
}
.readonly {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  font-size: var(--fs-body);
}
.readonly div {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
}
.readonly strong {
  color: var(--text-primary);
}
.repo-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}
.repo-actions .btn {
  height: 32px;
  padding: 0 var(--space-3);
  font-size: var(--fs-small);
}
.estimate p {
  margin: var(--space-1) 0;
}
.estimate__files ul {
  list-style: none;
  margin: var(--space-1) 0 0;
  padding: 0;
}
.estimate__files li {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  padding: 2px 0;
}
.estimate__files code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.confirm-check {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-3);
  cursor: pointer;
}
.warn {
  color: var(--color-warning);
}
.muted {
  color: var(--text-tertiary);
}
</style>
