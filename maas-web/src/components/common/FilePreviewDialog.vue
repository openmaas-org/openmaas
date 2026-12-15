<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * FilePreviewDialog 通用文件预览对话框
 *
 * - 文本文件：增量加载并追加显示（滚动到底自动加载），超大文件分片流式读取；
 * - 二进制文件：偏移 + 16 字节 HEX + ASCII 视图；
 * - 顶部显示文件名与可拷贝路径；支持「上一个/下一个」在不关闭对话框时切换文件。
 */
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { PhArrowLeft, PhArrowRight, PhArrowsIn, PhArrowsOut, PhCopy, PhListBullets, PhListNumbers, PhBinary, PhMagnifyingGlass, PhX, PhTextAa, PhCaretUp, PhCaretDown, PhMinus, PhDownloadSimple, PhArrowSquareOut, PhArrowClockwise, PhMagnifyingGlassPlus, PhMagnifyingGlassMinus, PhFileText } from '@phosphor-icons/vue'
import {
  PREVIEW_CHUNK_SIZE,
  type FileChunk,
  type FileChunkLoader,
  type FileUrlLoader,
  type ArchiveEntry,
  type ArchiveLoader,
  type ParquetLoader,
  type ParquetPreview,
  type PreviewFile
} from '@/api/filePreview'
import { useToast } from '@/composables/useToast'
import CopyButton from '@/components/common/CopyButton.vue'
import { useLocale } from '@/composables/useLocale'
import { copyText } from '@/utils/clipboard'
import { ansiToHtml, detectFormat, escapeHtml, hasAnsi, highlight, mediaKind, parseTableRows, prettyPrint, renderMarkdown, type MediaKind } from '@/utils/textFormat'
import { tt } from '@/utils/i18nText'

const props = withDefaults(
  defineProps<{
    visible: boolean
    files: PreviewFile[]
    loader: FileChunkLoader
    urlLoader?: FileUrlLoader
    archiveLoader?: ArchiveLoader
    parquetLoader?: ParquetLoader
    startIndex?: number
  }>(),
  { startIndex: 0 }
)
const emit = defineEmits<{ (e: 'update:visible', value: boolean): void }>()

const toast = useToast()
const { formatBytes } = useLocale()

/** 累计上限：超过后需手动“继续加载”。 */
const LOAD_CAP = 8 * 1024 * 1024

const index = ref(0)
const loading = ref(false)
const failed = ref(false)
const loadError = ref('')
const parquetError = ref('')
const archiveError = ref('')
const eof = ref(false)
const path = ref('')
const totalSize = ref(0)
const loadedBytes = ref(0)
const capLimit = ref(LOAD_CAP)
const binaryMode = ref(false)
const previewMode = ref<'content' | 'binary'>('content')
const text = ref('')
const hexRows = ref<Array<{ offset: number; hex: string; ascii: string }>>([])
const scrollBox = ref<HTMLElement | null>(null)
const FORMAT_LIMIT = 2 * 1024 * 1024

function readBool(key: string, def: boolean): boolean {
  try { const v = localStorage.getItem(key); return v == null ? def : v === '1' } catch { return def }
}
const formatOn = ref(readBool('maas.filePreview.format.v2', true))
const wrapOn = ref(readBool('maas.filePreview.wrap', true))
// 窗体尺寸（可缩放，记忆偏好；打开时按视口夹取）
const sizePref = (() => {
  try { return JSON.parse(localStorage.getItem('maas.filePreview.size') || '{}') } catch { return {} }
})()
const winWidth = ref<number>(sizePref.w || 920)
const winHeight = ref<number>(sizePref.h || 600)
const minimized = ref(false)
function toggleMinimize(): void { minimized.value = !minimized.value }
const maximized = ref(false)
let restoreSize = { w: 920, h: 600 }
function toggleMaximize(): void {
  minimized.value = false
  if (!maximized.value) {
    restoreSize = { w: winWidth.value, h: winHeight.value }
    winWidth.value = Math.max(480, window.innerWidth - 40)
    winHeight.value = Math.max(320, window.innerHeight - 40)
    maximized.value = true
  } else {
    winWidth.value = restoreSize.w
    winHeight.value = restoreSize.h
    maximized.value = false
    clampSize()
  }
}
const resizing = ref(false)
let resizeEdge = ''
let resizeStart = { x: 0, y: 0, w: 0, h: 0 }

function clampSize(): void {
  const maxW = Math.max(480, window.innerWidth - 40)
  const maxH = Math.max(320, window.innerHeight - 40)
  winWidth.value = Math.min(Math.max(winWidth.value, 480), maxW)
  winHeight.value = Math.min(Math.max(winHeight.value, 320), maxH)
}
function persistSize(): void {
  try { localStorage.setItem('maas.filePreview.size', JSON.stringify({ w: Math.round(winWidth.value), h: Math.round(winHeight.value) })) } catch { /* ignore */ }
}
function startResize(edge: string, e: PointerEvent): void {
  resizing.value = true
  resizeEdge = edge
  resizeStart = { x: e.clientX, y: e.clientY, w: winWidth.value, h: winHeight.value }
  ;(e.target as HTMLElement).setPointerCapture?.(e.pointerId)
  e.preventDefault()
}
function onResizeMove(e: PointerEvent): void {
  if (!resizing.value) return
  if (resizeEdge.includes('e')) winWidth.value = resizeStart.w + (e.clientX - resizeStart.x) * 2
  if (resizeEdge.includes('s')) winHeight.value = resizeStart.h + (e.clientY - resizeStart.y) * 2
  clampSize()
}
function endResize(): void {
  if (!resizing.value) return
  resizing.value = false
  persistSize()
}

// 窗体拖动（标题栏按住拖动）；最小化后同样可拖动
const drag = { active: false, sx: 0, sy: 0, ox: 0, oy: 0 }
const offsetX = ref(0)
const offsetY = ref(0)
function startDrag(e: PointerEvent): void {
  const el = e.target as HTMLElement
  if (el.closest('button, input, a, summary, .search-box, .resize-handle')) return
  drag.active = true
  drag.sx = e.clientX
  drag.sy = e.clientY
  drag.ox = offsetX.value
  drag.oy = offsetY.value
  window.addEventListener('pointermove', onDragMove)
  window.addEventListener('pointerup', endDrag)
  e.preventDefault()
}
function onDragMove(e: PointerEvent): void {
  if (!drag.active) return
  offsetX.value = drag.ox + (e.clientX - drag.sx)
  offsetY.value = drag.oy + (e.clientY - drag.sy)
}
function endDrag(): void {
  drag.active = false
  window.removeEventListener('pointermove', onDragMove)
  window.removeEventListener('pointerup', endDrag)
}

function scrollHeading(i: number): void {
  activeHeading.value = i
  const hs = scrollBox.value?.querySelectorAll('.preview__md h1, .preview__md h2, .preview__md h3, .preview__md h4, .preview__md h5, .preview__md h6')
  ;(hs?.[i] as HTMLElement | undefined)?.scrollIntoView({ block: 'start' })
}

function onCodeClick(e: MouseEvent): void {
  const ts = (e.target as HTMLElement).closest('.log-ts') as HTMLElement | null
  if (!ts) return
  query.value = ts.dataset.ts || ts.textContent || ''
  activeMatch.value = 0
}

/** Markdown/脚注内锚点：在窗内滚动跳转，阻止 hash 导航导致关闭。 */
function onMdClick(e: MouseEvent): void {
  const anchor = (e.target as HTMLElement).closest('a') as HTMLAnchorElement | null
  if (!anchor) return
  const href = anchor.getAttribute('href') || ''
  if (!href.startsWith('#')) return
  e.preventDefault()
  e.stopPropagation()
  const id = decodeURIComponent(href.slice(1))
  const target = scrollBox.value?.querySelector(`[id="${CSS.escape(id)}"]`) as HTMLElement | null
  target?.scrollIntoView({ block: 'start' })
}

const lineNumOn = ref(readBool('maas.filePreview.lineNum', false))
const query = ref('')
const logLevel = ref<'ALL' | 'INFO' | 'WARN' | 'ERROR' | 'DEBUG'>('ALL')
const logFrom = ref('')
const logTo = ref('')
const csvModel = computed(() => {
  if (!formatOn.value || formatDisabled.value || !['csv', 'tsv'].includes(fmt.value.kind)) return null
  return parseTableRows(text.value, fmt.value.kind === 'tsv' ? '\t' : ',')
})
const csvSearch = ref('')
const csvSortKey = ref(-1)
const csvSortDir = ref<1 | -1>(1)
const csvRows = computed(() => {
  const m = csvModel.value
  if (!m) return []
  const q = csvSearch.value.trim().toLowerCase()
  let rows = m.rows
  if (q) rows = rows.filter((r) => r.some((c) => (c || '').toLowerCase().includes(q)))
  if (csvSortKey.value >= 0) {
    const k = csvSortKey.value
    rows = [...rows].sort((a, b) => {
      const av = a[k] ?? ''
      const bv = b[k] ?? ''
      const an = Number(av)
      const bn = Number(bv)
      const cmp = !Number.isNaN(an) && !Number.isNaN(bn) && av !== '' && bv !== ''
        ? an - bn : String(av).localeCompare(String(bv))
      return cmp * csvSortDir.value
    })
  }
  return rows
})
function toggleCsvSort(i: number): void {
  if (csvSortKey.value === i) csvSortDir.value = csvSortDir.value === 1 ? -1 : 1
  else { csvSortKey.value = i; csvSortDir.value = 1 }
}
const mdHeadings = computed(() => {
  if (fmt.value.kind !== 'markdown' || !formatOn.value) return []
  const out: Array<{ level: number; text: string }> = []
  let inCode = false
  for (const ln of lines.value) {
    if (/^\s*```/.test(ln)) { inCode = !inCode; continue }
    if (inCode) continue
    const m = /^(#{1,6})\s+(.*)$/.exec(ln)
    if (m) out.push({ level: m[1].length, text: m[2] })
  }
  return out
})
const tocOpen = ref(false)
const activeHeading = ref(-1)

/** CSV 可见行 → CSV 文本。 */
function csvText(rows: string[][]): string {
  const esc = (v: string) => (/[",\n]/.test(v) ? `"${v.replace(/"/g, '""')}"` : v)
  const head = csvModel.value?.head ?? []
  return [head, ...rows].map((r) => r.map(esc).join(',')).join('\n')
}
async function copyCsv(): Promise<void> {
  const ok = await copyText(csvText(csvRows.value))
  if (ok) toast.success(tt('filePreview.copied', '已复制'))
  else toast.error(tt('common.copyFailed', '复制失败'))
}
function exportCsv(): void {
  const blob = new Blob([csvText(csvRows.value)], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = (current.value?.name || 'data') + '.csv'
  a.click()
  URL.revokeObjectURL(url)
}

/** 滚动定位当前章节（scroll-spy）。 */
function updateSpy(): void {
  if (!mdHeadings.value.length) { activeHeading.value = -1; return }
  const box = scrollBox.value
  if (!box) return
  const hs = box.querySelectorAll<HTMLElement>('.preview__md h1, .preview__md h2, .preview__md h3, .preview__md h4, .preview__md h5, .preview__md h6')
  const top = box.getBoundingClientRect().top + 8
  let current = -1
  hs.forEach((el, i) => { if (el.getBoundingClientRect().top <= top) current = i })
  activeHeading.value = current
}
const activeMatch = ref(0)
const windowStart = ref(0)
const VIRT_LINES = 2000
const ROW_H = 20

watch([formatOn, wrapOn, lineNumOn], () => {
  try {
    localStorage.setItem('maas.filePreview.format.v2', formatOn.value ? '1' : '0')
    localStorage.setItem('maas.filePreview.wrap', wrapOn.value ? '1' : '0')
    localStorage.setItem('maas.filePreview.lineNum', lineNumOn.value ? '1' : '0')
  } catch { /* ignore */ }
})

let decoder: TextDecoder | null = null
let remainder = new Uint8Array(0)

const current = computed<PreviewFile | undefined>(() => props.files[index.value])
/** 标题显示文件名（完整路径仅在副行显示）。 */
const displayName = computed(() => {
  const name = current.value?.name || ''
  return name.split('/').filter(Boolean).pop() || name
})
const capped = computed(() => loadedBytes.value >= capLimit.value && !eof.value)
const canPrev = computed(() => index.value > 0)
const canNext = computed(() => index.value < props.files.length - 1)

// ---- 媒体预览（图像/SVG/音频/视频/PDF，预签名直链） ----
const kind = computed<MediaKind>(() => (props.urlLoader ? mediaKind(current.value?.name) : null))
const isImage = computed(() => kind.value === 'image' || kind.value === 'svg')
const mediaUrl = ref('')
const mediaFailed = ref(false)
const mediaLoadError = ref(false)
const mediaZoom = ref(1)
const mediaRotate = ref(0)
const mediaActive = computed(() => !!mediaUrl.value && (!!kind.value || isFont.value))
const mediaStyle = computed(() => (isImage.value ? { transform: `scale(${mediaZoom.value}) rotate(${mediaRotate.value}deg)` } : {}))

async function loadMedia(): Promise<void> {
  mediaUrl.value = ''
  mediaFailed.value = false
  mediaLoadError.value = false
  if (!kind.value || !props.urlLoader || !current.value) return
  const file = current.value
  try {
    const res = await props.urlLoader(file)
    mediaUrl.value = res.url
    path.value = res.name
    totalSize.value = file.size ?? 0
  } catch {
    mediaFailed.value = true
    // 降级：回退分片文本/HEX 预览
    void load(true)
  }
}
/** 浏览器加载预签名媒体失败：域名/DNS/CORS/TLS 的可见反馈。 */
function onMediaError(): void {
  mediaLoadError.value = true
  mediaFailed.value = true
}

function openCurrent(): void {
  if (isParquet.value) {
    void loadParquet()
  } else if (isArchive.value) {
    void loadArchive()
  } else if (kind.value || isFont.value) {
    void loadMedia().then(() => { if (isFont.value) return loadFont() })
  } else {
    void load(true)
  }
}
function zoomMedia(delta: number): void {
  mediaZoom.value = Math.min(5, Math.max(0.2, mediaZoom.value + delta))
}
function rotateMedia(): void {
  mediaRotate.value = (mediaRotate.value + 90) % 360
}
function resetMedia(): void {
  mediaZoom.value = 1
  mediaRotate.value = 0
}

// ---- Jupyter Notebook（.ipynb，纯前端解析） ----
const isNotebook = computed(() => (current.value?.name || '').toLowerCase().endsWith('.ipynb'))
interface NbCell { type: 'markdown' | 'code' | 'raw'; source: string; outputs: Array<{ kind: string; text: string }> }
const notebook = computed<NbCell[]>(() => {
  if (!isNotebook.value || !text.value) return []
  try {
    const doc = JSON.parse(text.value)
    const cells: NbCell[] = []
    for (const c of doc.cells || []) {
      const src = Array.isArray(c.source) ? c.source.join('') : String(c.source || '')
      const outputs: Array<{ kind: string; text: string }> = []
      for (const o of c.outputs || []) {
        if (o.text) outputs.push({ kind: 'stream', text: Array.isArray(o.text) ? o.text.join('') : String(o.text) })
        else if (o.data) {
          const plain = o.data['text/plain']
          if (plain) outputs.push({ kind: 'plain', text: Array.isArray(plain) ? plain.join('') : String(plain) })
        } else if (o.ename) outputs.push({ kind: 'error', text: `${o.ename}: ${o.evalue || ''}` })
      }
      cells.push({ type: c.cell_type, source: src, outputs })
    }
    return cells
  } catch { return [] }
})

// ---- 字体（ttf/otf/woff/woff2） ----
const FONT_EXT = new Set(['ttf', 'otf', 'woff', 'woff2'])
const isFont = computed(() => {
  const ext = (current.value?.name || '').toLowerCase().split('.').pop() || ''
  return FONT_EXT.has(ext) && !!props.urlLoader
})
const fontReady = ref(false)
const FONT_NAMES = 'AaBbCcDdEeFfGgHhIiJjKkLlMmNnOoPpQqRrSsTtUuVvWwXxYyZz 0123456789'
// ---- 压缩包（只读列目录 + 单条目预览） ----
const ARCHIVE_EXT = /(\.zip|\.tar|\.tar\.gz|\.tgz|\.gz)$/i
const isArchive = computed(() => !!props.archiveLoader && ARCHIVE_EXT.test(current.value?.name || ''))
const archiveMode = ref(false)
const archiveLoading = ref(false)
const archiveEntries = ref<ArchiveEntry[]>([])
const entryView = ref<{ name: string; text: string; binary: boolean; url?: string } | null>(null)

async function loadArchive(): Promise<void> {
  archiveMode.value = true
  entryView.value = null
  archiveEntries.value = []
  archiveError.value = ''
  archiveLoading.value = true
  path.value = current.value?.name || ''
  totalSize.value = current.value?.size ?? 0
  try {
    archiveEntries.value = await props.archiveLoader!.list(current.value!)
  } catch (e) {
    archiveError.value = (e as Error).message || tt('filePreview.failed', '读取失败')
    toast.error((e as Error).message)
  } finally {
    archiveLoading.value = false
  }
}

async function openEntry(entry: ArchiveEntry): Promise<void> {
  if (entry.dir) return
  try {
    const chunk = await props.archiveLoader!.read(current.value!, entry.path)
    const name = entry.path.split('/').pop() || entry.path
    const kind = mediaKind(name)
    if (kind === 'image' || kind === 'svg') {
      const blob = new Blob([chunk.bytes as BlobPart])
      entryView.value = { name: entry.path, text: '', binary: true, url: URL.createObjectURL(blob) }
    } else if (chunk.binary) {
      let hex = ''
      for (let i = 0; i < chunk.bytes.length; i += 16) {
        const slice = chunk.bytes.subarray(i, i + 16)
        const h = Array.from(slice, (b) => b.toString(16).padStart(2, '0')).join(' ')
        let ascii = ''
        for (const b of slice) ascii += b >= 0x20 && b < 0x7f ? String.fromCharCode(b) : '.'
        hex += `${i.toString(16).padStart(8, '0')}  ${h.padEnd(47, ' ')}  |${ascii}|\n`
      }
      entryView.value = { name: entry.path, text: hex, binary: true }
    } else {
      entryView.value = { name: entry.path, text: new TextDecoder('utf-8').decode(chunk.bytes), binary: false }
    }
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function closeEntry(): void {
  if (entryView.value?.url) URL.revokeObjectURL(entryView.value.url)
  entryView.value = null
}

// ---- Parquet（列式数据预览） ----
const isParquet = computed(() => !!props.parquetLoader
  && (current.value?.name || '').toLowerCase().endsWith('.parquet'))

/** 暂不支持语义预览的扩展名：保留下载/打开/HEX 兜底。 */
const unsupported = computed(() => /(^|\.)(arrow|feather|docx|xlsx|xls|pptx|ods|odt|glb|gltf|stl|obj|fbx|dcm|npy|npz|h5|hdf5|safetensors|onnx|gguf|pt|pth|bin|ckpt|sqlite|db|7z|rar|tbz2|txz|bz2|xz|zst)$/i.test(current.value?.name || '')
  || /(\.tar\.bz2|\.tar\.xz)$/i.test(current.value?.name || ''))

/** 获取当前文件预签名直链。 */
async function currentFileUrl(): Promise<{ url: string; name: string } | null> {
  if (!props.urlLoader || !current.value) return null
  try {
    return await props.urlLoader(current.value)
  } catch (e) {
    toast.error((e as Error).message)
    return null
  }
}

/** 新窗口打开（未支持格式/错误态的兜底入口）。 */
async function openExternal(): Promise<void> {
  const res = await currentFileUrl()
  if (!res) return
  const a = document.createElement('a')
  a.href = res.url
  a.target = '_blank'
  a.rel = 'noreferrer'
  a.click()
}

/** 下载当前文件（未支持格式/错误态的兜底入口）。 */
async function downloadCurrent(): Promise<void> {
  const res = await currentFileUrl()
  if (!res) return
  const a = document.createElement('a')
  a.href = res.url
  a.download = displayName.value || res.name.split('/').pop() || 'download'
  a.click()
}
const parquetLoading = ref(false)
const parquet = ref<ParquetPreview | null>(null)

async function loadParquet(): Promise<void> {
  parquet.value = null
  parquetError.value = ''
  parquetLoading.value = true
  path.value = current.value?.name || ''
  totalSize.value = current.value?.size ?? 0
  try {
    parquet.value = await props.parquetLoader!(current.value!, 100)
  } catch (e) {
    parquetError.value = (e as Error).message || tt('filePreview.failed', '读取失败')
    toast.error((e as Error).message)
  } finally {
    parquetLoading.value = false
  }
}

async function loadFont(): Promise<void> {
  fontReady.value = false
  if (!isFont.value || !mediaUrl.value) return
  try {
    const face = new FontFace('MaaS-Preview-Font', `url(${mediaUrl.value})`)
    await face.load()
    document.fonts.add(face)
    fontReady.value = true
  } catch { fontReady.value = false }
}

/** 当前文件格式。 */
const fmt = computed(() => detectFormat(current.value?.name, text.value.slice(0, 4096)))

/** 格式标识，帮助用户确认当前预览方式。 */
const formatLabel = computed(() => {
  const kind = fmt.value.kind
  const labels: Record<string, string> = {
    json: 'JSON', jsonl: 'JSONL', xml: 'XML', html: 'HTML',
    csv: 'CSV', tsv: 'TSV', markdown: 'Markdown', diff: 'Diff',
    log: 'Log', code: fmt.value.lang ? `Code · ${fmt.value.lang}` : 'Code',
    text: '纯文本'
  }
  return labels[kind] || kind
})
const oversized = computed(() => text.value.length > FORMAT_LIMIT)
/** 视口格式化：超大文本仅对可见行做高亮/格式化。 */
const viewportFormat = computed(() => formatOn.value && oversized.value && fmt.value.kind !== 'markdown')
const formatDisabled = computed(() => binaryMode.value || fmt.value.kind === 'text')

/** Markdown 渲染（超大文本不渲染，避免阻塞）。 */
const formattedHtml = computed(() => {
  if (!formatOn.value || formatDisabled.value || fmt.value.kind !== 'markdown' || oversized.value) return ''
  return renderMarkdown(text.value)
})

/** 原始行数组。 */
const lines = computed(() => (text.value.length ? text.value.split('\n') : []))

/** 非视口模式下的结构化美化文本行（缓存，避免逐行重算）。 */
const prettyLines = computed<string[] | null>(() => {
  if (!formatOn.value || formatDisabled.value || viewportFormat.value) return null
  if (fmt.value.kind === 'markdown' || fmt.value.kind === 'code') return null
  const pretty = prettyPrint(text.value, fmt.value)
  return pretty != null ? pretty.split('\n') : null
})

/** 日志级别过滤。 */
function lineTimestamp(ln: string): string {
  const m = /^(\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2})/.exec(ln)
  return m ? m[1].replace(' ', 'T') : ''
}
function logMatch(ln: string): boolean {
  const ts = lineTimestamp(ln)
  if (logFrom.value && (!ts || ts < logFrom.value)) return false
  if (logTo.value && (!ts || ts > logTo.value)) return false
  switch (logLevel.value) {
    case 'ERROR': return /\b(ERROR|FATAL)\b/.test(ln)
    case 'WARN': return /\b(WARN|WARNING)\b/.test(ln)
    case 'INFO': return /\bINFO\b/.test(ln)
    case 'DEBUG': return /\b(DEBUG|TRACE)\b/.test(ln)
    default: return true
  }
}
const logLines = computed(() => (fmt.value.kind === 'log' && (logLevel.value !== 'ALL' || logFrom.value || logTo.value))
  ? lines.value.filter(logMatch) : lines.value)

/** 当前展示行（格式化后以美化结果为准；否则原文行）。 */
const displayLines = computed(() => prettyLines.value ?? (fmt.value.kind === 'log' ? logLines.value : lines.value))
const lineCount = computed(() => displayLines.value.length)

/** 搜索命中（行号 + 行内起始）。 */
const searchActive = computed(() => query.value.trim().length > 0 && !binaryMode.value)
const matchers = computed<Array<{ line: number; start: number }>>(() => {
  const q = query.value.trim()
  if (!q || !searchActive.value) return []
  const out: Array<{ line: number; start: number }> = []
  const lower = q.toLowerCase()
  displayLines.value.forEach((ln, i) => {
    const hay = ln.toLowerCase()
    let from = 0
    while (true) {
      const at = hay.indexOf(lower, from)
      if (at < 0) break
      out.push({ line: i, start: at })
      from = at + lower.length
    }
  })
  return out
})
const matchesByLine = computed(() => {
  const map = new Map<number, number[]>()
  matchers.value.forEach((m, gi) => {
    const list = map.get(m.line) || []
    list.push(gi)
    map.set(m.line, list)
  })
  return map
})

/** 渲染单行（搜索标记 / 视口格式化 / 代码高亮 / 原文）。 */
function renderLine(i: number): string {
  const ln = displayLines.value[i] ?? ''
  const q = query.value.trim()
  if (searchActive.value && q) {
    const hits = matchesByLine.value.get(i) || []
    if (!hits.length) return escapeHtml(ln)
    let out = ''
    let last = 0
    for (const gi of hits) {
      const m = matchers.value[gi]
      out += escapeHtml(ln.slice(last, m.start))
      const cls = gi === activeMatch.value ? 'mark mark--active' : 'mark'
      out += `<mark class="${cls}" data-mi="${gi}">${escapeHtml(ln.slice(m.start, m.start + q.length))}</mark>`
      last = m.start + q.length
    }
    return out + escapeHtml(ln.slice(last))
  }
  // ANSI 颜色码解析（任意文本/日志/代码）
  if (formatOn.value && hasAnsi(ln)) return ansiToHtml(ln)
  if (formatOn.value && !formatDisabled.value) {
    if (fmt.value.kind === 'log') {
      if (hasAnsi(ln)) return ansiToHtml(ln)
      let h = escapeHtml(ln)
      h = h.replace(/^(\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2}(?:[.,]\d+)?)/, `<span class="log-ts" data-ts="$1">$1</span>`)
      h = h.replace(/\b(ERROR|FATAL)\b/g, '<span class="log-err">$1</span>')
      h = h.replace(/\b(WARN|WARNING)\b/g, '<span class="log-warn">$1</span>')
      h = h.replace(/\b(INFO)\b/g, '<span class="log-info">$1</span>')
      h = h.replace(/\b(DEBUG|TRACE)\b/g, '<span class="log-dbg">$1</span>')
      return h
    }
    if (hasAnsi(ln) && fmt.value.kind !== 'markdown') return ansiToHtml(ln)
    if (fmt.value.kind === 'diff') {
      const cls = ln.startsWith('+') && !ln.startsWith('+++') ? 'tk-add'
        : ln.startsWith('-') && !ln.startsWith('---') ? 'tk-del'
          : ln.startsWith('@@') ? 'tk-hunk' : ''
      return cls ? `<span class="${cls}">${escapeHtml(ln)}</span>` : escapeHtml(ln)
    }
    if (fmt.value.kind === 'code') return highlight(ln, fmt.value.lang)
    if (viewportFormat.value) {
      const lang = langForKind()
      return lang ? highlight(ln, lang) : escapeHtml(ln)
    }
    if (prettyLines.value) {
      const lang = langForKind()
      return lang ? highlight(ln, lang) : escapeHtml(ln)
    }
  }
  return escapeHtml(ln)
}

/** 结构化/代码的语法高亮语言。 */
function langForKind(): string {
  const k = fmt.value.kind
  if (k === 'json' || k === 'jsonl') return 'json'
  if (k === 'xml' || k === 'html') return 'xml'
  return ''
}

const virtual = computed(() => lineCount.value > VIRT_LINES)
const boxHeight = ref(600)
const visibleCount = computed(() => Math.max(20, Math.ceil(boxHeight.value / ROW_H) + 10))
const windowEnd = computed(() => Math.min(lineCount.value, windowStart.value + visibleCount.value))
const renderedRows = computed(() => {
  const from = virtual.value ? windowStart.value : 0
  const to = virtual.value ? windowEnd.value : lineCount.value
  const out: Array<{ html: string; no: number }> = []
  for (let i = from; i < to; i += 1) out.push({ html: renderLine(i), no: i + 1 })
  return out
})
const padTop = computed(() => (virtual.value ? windowStart.value * ROW_H : 0))
const padBottom = computed(() => (virtual.value ? Math.max(0, (lineCount.value - windowEnd.value) * ROW_H) : 0))

/** 可复制的格式化纯文本（超大文本不回传，避免内存峰值）。 */
const formattedPlain = computed(() => {
  if (!formatOn.value || formatDisabled.value || oversized.value) return ''
  return prettyPrint(text.value, fmt.value) ?? ''
})

function jumpMatch(delta: number): void {
  const total = matchers.value.length
  if (!total) return
  activeMatch.value = (activeMatch.value + delta + total) % total
  const line = matchers.value[activeMatch.value].line
  if (virtual.value) {
    windowStart.value = Math.max(0, Math.min(line - Math.floor(visibleCount.value / 2), Math.max(0, lineCount.value - visibleCount.value)))
  }
  requestAnimationFrame(() => {
    const el = scrollBox.value?.querySelector<HTMLElement>(`[data-mi="${activeMatch.value}"]`)
    el?.scrollIntoView({ block: 'center' })
  })
}

async function copyFormatted(): Promise<void> {
  if (!formattedPlain.value) { toast.error(tt('filePreview.nothingToCopy', '暂无可复制内容')); return }
  const ok = await copyText(formattedPlain.value)
  if (ok) toast.success(tt('filePreview.copiedFormatted', '已复制格式化内容'))
  else toast.error(tt('common.copyFailed', '复制失败'))
}

function reset(): void {
  loading.value = false
  failed.value = false
  loadError.value = ''
  eof.value = false
  path.value = ''
  totalSize.value = 0
  loadedBytes.value = 0
  capLimit.value = LOAD_CAP
  text.value = ''
  hexRows.value = []
  remainder = new Uint8Array(0)
  decoder = new TextDecoder('utf-8')
  mediaUrl.value = ''
  mediaFailed.value = false
  mediaZoom.value = 1
  mediaRotate.value = 0
  fontReady.value = false
  archiveMode.value = false
  archiveEntries.value = []
  archiveLoading.value = false
  archiveError.value = ''
  parquet.value = null
  parquetError.value = ''
  parquetLoading.value = false
  closeEntry()
}

function appendHex(chunk: FileChunk): void {
  const merged = new Uint8Array(remainder.length + chunk.bytes.length)
  merged.set(remainder, 0)
  merged.set(chunk.bytes, remainder.length)
  const fullRows = Math.floor(merged.length / 16)
  const base = loadedBytes.value - remainder.length
  const rows = hexRows.value
  for (let r = 0; r < fullRows; r++) {
    const slice = merged.subarray(r * 16, r * 16 + 16)
    const hex = Array.from(slice, (b) => b.toString(16).padStart(2, '0')).join(' ')
    let ascii = ''
    for (const b of slice) ascii += b >= 0x20 && b < 0x7f ? String.fromCharCode(b) : '.'
    rows.push({ offset: base + r * 16, hex, ascii })
  }
  remainder = merged.subarray(fullRows * 16)
}

/** 切换「内容预览 / 二进制(hex)」：重置并重新按需加载（共享能力，避免整块下载）。 */
function switchPreview(mode: 'content' | 'binary'): void {
  if (previewMode.value === mode) return
  previewMode.value = mode
  reset()
  binaryMode.value = mode === 'binary'
  void load(true)
  if (mode === 'content') {
    if (kind.value) void loadMedia()
    if (isParquet.value) void loadParquet()
  }
}

function append(chunk: FileChunk): void {
  if (previewMode.value === 'binary') binaryMode.value = true
  else if (chunk.binary) binaryMode.value = true
  if (binaryMode.value) {
    appendHex(chunk)
  } else {
    text.value += decoder!.decode(chunk.bytes, { stream: !chunk.eof })
  }
}

async function load(first: boolean): Promise<void> {
  const file = current.value
  if (!file) return
  if (first) {
    reset()
    binaryMode.value = previewMode.value === 'binary'
  }
  if (loading.value) return
  loading.value = true
  failed.value = false
  try {
    const offset = first ? 0 : loadedBytes.value
    const chunk = await props.loader(file, offset, PREVIEW_CHUNK_SIZE)
    append(chunk)
    path.value = chunk.path
    totalSize.value = chunk.size
    loadedBytes.value += chunk.bytes.length
    eof.value = chunk.eof
  } catch (e) {
    failed.value = true
    loadError.value = (e as Error).message || tt('filePreview.failed', '读取失败')
    toast.error((e as Error).message)
  } finally {
    loading.value = false
  }
}

/** 滚动到底自动加载（未到末尾且未达上限）。 */
function onScroll(): void {
  const box = scrollBox.value
  if (!box) return
  if (virtual.value) {
    windowStart.value = Math.max(0, Math.floor(box.scrollTop / ROW_H) - 5)
  }
  updateSpy()
  if (eof.value || loading.value || capped.value) return
  if (box.scrollTop + box.clientHeight >= box.scrollHeight - 96) {
    void load(false)
  }
}

function go(delta: number): void {
  const next = index.value + delta
  if (next < 0 || next >= props.files.length) return
  index.value = next
  reset()
  if (previewMode.value === 'binary') {
    // 保持二进制模式浏览：直接按 Range 读取 hex
    binaryMode.value = true
    void load(true)
  } else {
    openCurrent()
  }
}

async function copyContent(): Promise<void> {
  const content = binaryMode.value
    ? hexRows.value
        .map((r) => `${r.offset.toString(16).padStart(8, '0')}  ${r.hex.padEnd(47, ' ')}  |${r.ascii}|`)
        .join('\n')
    : text.value
  if (!content) {
    toast.error(tt('filePreview.nothingToCopy', '暂无可复制内容'))
    return
  }
  const ok = await copyText(content)
  if (ok) toast.success(tt('filePreview.copied', '已复制'))
  else toast.error(tt('common.copyFailed', '复制失败'))
}

function close(): void {
  emit('update:visible', false)
}

function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape') close()
  else if (e.key === 'ArrowLeft') go(-1)
  else if (e.key === 'ArrowRight') go(1)
}

watch(
  () => props.visible,
  (open) => {
    if (open) {
      index.value = Math.min(Math.max(props.startIndex, 0), Math.max(props.files.length - 1, 0))
      offsetX.value = 0
      offsetY.value = 0
      previewMode.value = 'content'
      reset()
      clampSize()
      openCurrent()
      void nextTick(syncBoxHeight)
      window.addEventListener('keydown', onKey)
      window.addEventListener('pointermove', onResizeMove)
      window.addEventListener('pointerup', endResize)
    } else {
      reset()
      window.removeEventListener('keydown', onKey)
      window.removeEventListener('pointermove', onResizeMove)
      window.removeEventListener('pointerup', endResize)
    }
  }
)
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKey)
  window.removeEventListener('pointermove', onResizeMove)
  window.removeEventListener('pointerup', endResize)
  window.removeEventListener('pointermove', onDragMove)
  window.removeEventListener('pointerup', endDrag)
  boxObserver?.disconnect()
})

let boxObserver: ResizeObserver | null = null
function syncBoxHeight(): void {
  const box = scrollBox.value
  if (!box) return
  boxHeight.value = box.clientHeight
  if (!boxObserver && typeof ResizeObserver !== 'undefined') {
    boxObserver = new ResizeObserver(() => { if (scrollBox.value) boxHeight.value = scrollBox.value.clientHeight })
    boxObserver.observe(box)
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="dialog">
      <div v-if="visible" class="preview-overlay" @mousedown.self="close">
        <div
      class="preview"
      :class="{ 'preview--min': minimized, 'is-dragging': drag.active }"
      role="dialog"
      aria-modal="true"
      :style="minimized
        ? { transform: `translate(${offsetX}px, ${offsetY}px)` }
        : { width: winWidth + 'px', height: winHeight + 'px', transform: `translate(${offsetX}px, ${offsetY}px)` }"
    >
          <header class="preview__header" @pointerdown="startDrag" @dblclick="minimized ? (minimized = false) : toggleMaximize()">
            <div class="preview__meta">
              <span class="preview__name">{{ displayName || tt('preview.title', '数据预览') }}</span>
              <div class="preview__path-row">
                <code class="preview__path">{{ path || current?.name }}</code>
                <CopyButton :text="path || current?.name || ''" :title="tt('common.copy', '复制')" />
              </div>
            </div>
            <div class="preview__actions">
              <button v-if="archiveMode" class="icon-btn" type="button" :title="tt('common.back', '返回')" @click="entryView ? closeEntry() : (archiveMode = false)">
                <PhArrowLeft :size="15" />
              </button>
              <template v-if="mediaActive">
                <template v-if="isImage">
                  <button class="icon-btn" type="button" :title="tt('filePreview.zoomOut', '缩小')" @click="zoomMedia(-0.25)"><PhMagnifyingGlassMinus :size="15" /></button>
                  <span class="muted">{{ Math.round(mediaZoom * 100) }}%</span>
                  <button class="icon-btn" type="button" :title="tt('filePreview.zoomIn', '放大')" @click="zoomMedia(0.25)"><PhMagnifyingGlassPlus :size="15" /></button>
                  <button class="icon-btn" type="button" :title="tt('filePreview.rotate', '旋转')" @click="rotateMedia"><PhArrowClockwise :size="15" /></button>
                  <button class="icon-btn" type="button" :title="tt('filePreview.resetView', '还原')" @click="resetMedia">1:1</button>
                </template>
                <a class="icon-btn" :href="mediaUrl" target="_blank" rel="noreferrer" :title="tt('filePreview.openNewTab', '新标签打开')"><PhArrowSquareOut :size="15" /></a>
                <a class="icon-btn" :href="mediaUrl" :download="displayName" :title="tt('filePreview.download', '下载')"><PhDownloadSimple :size="15" /></a>
              </template>
              <template v-if="!mediaActive">
              <button v-if="current" class="icon-btn" type="button" :title="tt('filePreview.openNewTab', '新标签打开')" @click="openExternal">
                <PhArrowSquareOut :size="15" />
              </button>
              <button v-if="current" class="icon-btn" type="button" :title="tt('filePreview.download', '下载')" @click="downloadCurrent">
                <PhDownloadSimple :size="15" />
              </button>
              <div v-if="!binaryMode" class="search-box">
                <PhMagnifyingGlass :size="14" />
                <input
                  v-model="query"
                  class="search-input"
                  :placeholder="tt('filePreview.search', '搜索')"
                  @input="activeMatch = 0"
                />
                <span class="muted search-count">{{ matchers.length ? (activeMatch + 1) + '/' + matchers.length : '0' }}</span>
                <button class="icon-btn icon-btn--sm" type="button" :disabled="!matchers.length" :title="tt('filePreview.prevMatch', '上一个')" @click="jumpMatch(-1)">
                  <PhCaretUp :size="13" />
                </button>
                <button class="icon-btn icon-btn--sm" type="button" :disabled="!matchers.length" :title="tt('filePreview.nextMatch', '下一个')" @click="jumpMatch(1)">
                  <PhCaretDown :size="13" />
                </button>
              </div>
              <template v-if="fmt.kind === 'log' && formatOn">
                <select v-model="logLevel" class="level-select" :title="tt('filePreview.logLevel', '级别')">
                  <option value="ALL">ALL</option>
                  <option value="INFO">INFO</option>
                  <option value="WARN">WARN</option>
                  <option value="ERROR">ERROR</option>
                  <option value="DEBUG">DEBUG</option>
                </select>
                <input v-model="logFrom" class="time-input" type="datetime-local" step="1" :title="tt('filePreview.logFrom', '起始时间')" />
                <span class="muted">~</span>
                <input v-model="logTo" class="time-input" type="datetime-local" step="1" :title="tt('filePreview.logTo', '结束时间')" />
              </template>
              <button
                v-if="mdHeadings.length >= 2"
                class="icon-btn"
                :class="{ 'is-on': tocOpen }"
                type="button"
                :title="tt('filePreview.toc', '目录')"
                @click="tocOpen = !tocOpen"
              >
                <PhListBullets :size="15" />
              </button>
              <button
                class="icon-btn"
                :class="{ 'is-on': lineNumOn }"
                type="button"
                :title="tt('filePreview.lineNumbers', '行号')"
                @click="lineNumOn = !lineNumOn"
              >
                <PhListNumbers :size="15" />
              </button>
              <span class="format-badge">{{ formatLabel }}</span>
              <button
                v-if="formattedPlain"
                class="icon-btn"
                type="button"
                :title="tt('filePreview.copyFormatted', '复制格式化内容')"
                @click="copyFormatted"
              >
                <PhCopy :size="15" />
              </button>
              <button
                class="icon-btn"
                :class="{ 'is-on': formatOn }"
                type="button"
                :disabled="formatDisabled"
                :title="viewportFormat ? tt('filePreview.viewportFormat', '视口格式化（仅当前可见行）') : tt('filePreview.format', '格式化')"
                @click="formatOn = !formatOn"
              >
                <PhTextAa :size="15" />
              </button>
              <button
                class="icon-btn"
                :class="{ 'is-on': wrapOn }"
                type="button"
                :title="tt('filePreview.wrap', '软换行')"
                @click="wrapOn = !wrapOn"
              >
                <PhArrowRight :size="15" style="transform: rotate(90deg)" />
              </button>
              <button class="icon-btn" type="button" :title="tt('filePreview.copyContent', '复制内容')" @click="copyContent">
                <PhCopy :size="15" />
              </button>
              </template>
              <button class="icon-btn" type="button" :disabled="!canPrev" :title="tt('filePreview.previous', '上一个')" @click="go(-1)">
                <PhArrowLeft :size="15" />
              </button>
              <button class="icon-btn" type="button" :disabled="!canNext" :title="tt('filePreview.next', '下一个')" @click="go(1)">
                <PhArrowRight :size="15" />
              </button>
              <div v-if="props.loader && !archiveMode" class="mode-switch" role="tablist">
                <button class="mode-switch__btn" :class="{ 'is-active': previewMode === 'content' }" type="button" role="tab"
                  :aria-selected="previewMode === 'content'" @click="switchPreview('content')">
                  <PhFileText :size="13" /> {{ tt('filePreview.contentMode', '内容预览') }}
                </button>
                <button class="mode-switch__btn" :class="{ 'is-active': previewMode === 'binary' }" type="button" role="tab"
                  :aria-selected="previewMode === 'binary'" @click="switchPreview('binary')">
                  <PhBinary :size="13" /> {{ tt('filePreview.binaryMode', '二进制') }}
                </button>
              </div>
              <button
                class="icon-btn"
                type="button"
                :title="minimized ? tt('common.restore', '还原') : tt('filePreview.minimize', '最小化')"
                @click="toggleMinimize"
              >
                <PhMinus v-if="!minimized" :size="15" />
                <PhArrowsOut v-else :size="15" />
              </button>
              <button
                class="icon-btn"
                type="button"
                :title="maximized ? tt('common.restore', '还原') : tt('filePreview.maximize', '最大化')"
                @click="toggleMaximize"
              >
                <PhArrowsIn v-if="maximized" :size="15" />
                <PhArrowsOut v-else :size="15" />
              </button>
              <button class="icon-btn" type="button" :title="tt('common.close', '关闭')" @click="close">
                <PhX :size="15" weight="bold" />
              </button>
            </div>
          </header>
          <aside v-if="tocOpen && mdHeadings.length" class="md-toc-float">
            <div class="md-toc-title">{{ tt('filePreview.toc', '目录') }}</div>
            <ul>
              <li v-for="(h, i) in mdHeadings" :key="i" :class="[`lvl-${h.level}`, { 'is-active': activeHeading === i }]" @click="scrollHeading(i)">
                {{ h.text }}
              </li>
            </ul>
          </aside>

          <div ref="scrollBox" class="preview__body" @scroll="onScroll">
            <div v-if="unsupported && previewMode !== 'binary'" class="preview__notice">
              <div>
                <strong>{{ tt('preview.unsupported', '暂不支持预览此类型数据') }}</strong>
                <span class="muted">{{ tt('preview.downloadHint', '您可以直接下载文件查看') }}</span>
              </div>
              <span class="preview__notice-actions">
                <button class="link" type="button" @click="openExternal">{{ tt('filePreview.openNewTab', '新标签打开') }}</button>
                <button class="link" type="button" @click="downloadCurrent">{{ tt('filePreview.download', '下载') }}</button>
              </span>
            </div>
            <div v-if="isParquet && previewMode !== 'binary'" class="pq">
              <p v-if="parquetLoading" class="muted">{{ tt('common.loading', '加载中...') }}</p>
              <div v-else-if="parquetError" class="preview__error">
                <span>{{ parquetError }}</span>
                <button class="link" type="button" @click="loadParquet">{{ tt('common.retry', '重试') }}</button>
                <button class="link" type="button" @click="downloadCurrent">{{ tt('filePreview.download', '下载') }}</button>
              </div>
              <template v-else-if="parquet">
                <p class="muted">{{ tt('filePreview.parquetMeta', '{rows} 行 · {cols} 列', { rows: parquet.rowCount, cols: parquet.columns.length }) }}</p>
                <div class="csv-wrap">
                  <table class="csv-table">
                    <thead>
                      <tr>
                        <th v-for="(c, i) in parquet.columns" :key="i">{{ c.name }}<span class="muted"> · {{ c.type }}</span></th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr v-for="(row, ri) in parquet.rows" :key="ri">
                        <td v-for="(cell, ci) in row" :key="ci">{{ cell }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </template>
            </div>
            <div v-else-if="archiveMode" class="archive">
              <p v-if="archiveLoading" class="muted">{{ tt('common.loading', '加载中...') }}</p>
              <div v-else-if="archiveError" class="preview__error">
                <span>{{ archiveError }}</span>
                <button class="link" type="button" @click="loadArchive">{{ tt('common.retry', '重试') }}</button>
                <button class="link" type="button" @click="downloadCurrent">{{ tt('filePreview.download', '下载') }}</button>
              </div>
              <template v-else-if="entryView">
                <div class="archive__bar">
                  <button class="link" type="button" @click="closeEntry">← {{ tt('filePreview.archiveBack', '返回列表') }}</button>
                  <span class="mono">{{ entryView.name }}</span>
                </div>
                <img v-if="entryView.url" :src="entryView.url" class="archive__img" :alt="entryView.name" />
                <pre v-else class="preview__pre archive__pre">{{ entryView.text }}</pre>
              </template>
              <ul v-else class="archive__list">
                <li v-for="e in archiveEntries" :key="e.path" :class="{ 'is-dir': e.dir }" @click="openEntry(e)">
                  <span class="archive__name mono">{{ e.path }}</span>
                  <span class="muted">{{ e.dir ? '' : formatBytes(e.size) }}</span>
                </li>
              </ul>
            </div>
            <div v-else-if="mediaActive && previewMode !== 'binary'" class="media" :class="`media--${kind}`">
              <img v-if="isImage && !mediaLoadError" :src="mediaUrl" :alt="current?.name" class="media__img" :style="mediaStyle" @error="onMediaError" />
              <audio v-else-if="kind === 'audio' && !mediaLoadError" :src="mediaUrl" controls class="media__audio" @error="onMediaError" />
              <video v-else-if="kind === 'video' && !mediaLoadError" :src="mediaUrl" controls class="media__video" @error="onMediaError" />
              <iframe v-else-if="kind === 'pdf' && !mediaLoadError" :src="mediaUrl" class="media__pdf" :title="current?.name" sandbox="allow-same-origin allow-scripts" @error="onMediaError" />
              <div v-if="mediaLoadError" class="preview__error media-error">
                <span>无法加载文件：对象存储域名不可达，或 DNS/CORS/TLS 配置不正确。</span>
                <button class="link" type="button" @click="loadMedia">{{ tt('common.retry', '重试') }}</button>
                <a class="link" :href="mediaUrl" target="_blank" rel="noreferrer">{{ tt('filePreview.openNewTab', '新标签打开') }}</a>
              </div>
              <div v-else-if="isFont" class="font">
                <p v-if="!fontReady" class="muted">{{ tt('common.loading', '加载中...') }}</p>
                <template v-else>
                  <div class="font__lines" :style="{ fontFamily: 'MaaS-Preview-Font' }">
                    <p class="font__lg">{{ FONT_NAMES }}</p>
                    <p class="font__md">{{ FONT_NAMES }}</p>
                    <p class="font__sm">{{ FONT_NAMES }}</p>
                    <p>{{ tt('filePreview.fontSample', '字体样例：永和九年，岁在癸丑，暮春之初。The quick brown fox jumps over the lazy dog. 0123456789') }}</p>
                  </div>
                </template>
              </div>
            </div>
            <div v-else-if="isNotebook && notebook.length && !oversized && previewMode !== 'binary'" class="nb">
              <div v-for="(cell, ci) in notebook" :key="ci" class="nb__cell" :class="`nb__cell--${cell.type}`">
                <div class="nb__src" v-html="cell.type === 'markdown' ? renderMarkdown(cell.source) : highlight(cell.source, 'python')" />
                <pre v-for="(out, oi) in cell.outputs" :key="oi" class="nb__out" :class="{ 'is-error': out.kind === 'error' }">{{ out.text }}</pre>
              </div>
            </div>
            <div v-else-if="failed" class="preview__error">
              <span>{{ loadError || tt('filePreview.failed', '读取失败') }}</span>
              <button class="link" type="button" @click="openCurrent">{{ tt('common.retry', '重试') }}</button>
              <button class="link" type="button" @click="downloadCurrent">{{ tt('filePreview.download', '下载') }}</button>
            </div>
            <p v-else-if="loading && loadedBytes === 0" class="muted">{{ tt('common.loading', '加载中...') }}</p>
            <template v-else-if="binaryMode || previewMode === 'binary'">
              <pre class="preview__pre"><span
                v-for="row in hexRows"
                :key="row.offset"
                class="hex-row"
              >{{ row.offset.toString(16).padStart(8, '0') }}  {{ row.hex.padEnd(47, ' ') }}  |{{ row.ascii }}|
</span></pre>
            </template>
            <div v-else-if="formatOn && fmt.kind === 'markdown' && !formatDisabled && !query.trim()" class="preview__md" v-html="formattedHtml" @click="onMdClick" />
            <div v-else-if="csvModel" class="csv-wrap">
              <div class="csv-tools">
                <PhMagnifyingGlass :size="14" />
                <input v-model="csvSearch" class="search-input" :placeholder="tt('filePreview.csvSearch', '搜索')" />
                <span class="muted">{{ csvRows.length }} / {{ csvModel.rows.length }}</span>
                <button class="link" type="button" @click="copyCsv">{{ tt('filePreview.copyCsv', '复制') }}</button>
                <button class="link" type="button" @click="exportCsv">{{ tt('filePreview.exportCsv', '导出 CSV') }}</button>
              </div>
              <table class="csv-table">
                <thead>
                  <tr>
                    <th
                      v-for="(h, i) in csvModel.head"
                      :key="i"
                      :class="{ 'is-sorted': csvSortKey === i }"
                      @click="toggleCsvSort(i)"
                    >
                      {{ h }}<span v-if="csvSortKey === i">{{ csvSortDir === 1 ? ' ▲' : ' ▼' }}</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="(row, ri) in csvRows" :key="ri">
                    <td v-for="(_c, ci) in csvModel.head" :key="ci">{{ row[ci] ?? '' }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div v-else class="preview__code" :class="{ 'is-wrap': wrapOn && !virtual }" @click="onCodeClick">
              <div :style="{ height: padTop + 'px' }" />
              <div
                v-for="row in renderedRows"
                :key="row.no"
                class="code-row"
                :data-line="row.no"
                :style="{ minHeight: ROW_H + 'px' }"
              >
                <span v-if="lineNumOn" class="code-ln">{{ row.no }}</span>
                <span class="code-cell" v-html="row.html" />
              </div>
              <div :style="{ height: padBottom + 'px' }" />
            </div>
          </div>

          <footer class="preview__footer">
            <span v-if="isParquet || archiveMode" class="muted">
              {{ tt('baseModel.size', '大小') }} {{ formatBytes(totalSize) }}
            </span>
            <span v-else class="muted">
              {{ tt('filePreview.loaded', '已加载 {loaded} / {total}', { loaded: formatBytes(loadedBytes), total: formatBytes(totalSize) }) }}
              <template v-if="binaryMode"> · {{ tt('filePreview.binary', '二进制') }}</template>
              <template v-if="eof"> · {{ tt('filePreview.eof', '已到文件末尾') }}</template>
            </span>
            <button
              v-if="capped"
              class="btn"
              type="button"
              @click="capLimit += LOAD_CAP; load(false)"
            >
              {{ tt('filePreview.loadMore', '继续加载') }}
            </button>
          </footer>
          <span class="resize-handle resize-e" @pointerdown="startResize('e', $event)" />
          <span class="resize-handle resize-s" @pointerdown="startResize('s', $event)" />
          <span class="resize-handle resize-se" @pointerdown="startResize('se', $event)" />
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.preview-overlay {
  position: fixed;
  inset: 0;
  z-index: 1200;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--overlay);
}
.preview {
  display: flex;
  flex-direction: column;
  max-width: calc(100vw - 40px);
  max-height: calc(100vh - 40px);
  position: relative;
  max-width: calc(100vw - var(--space-8));
  height: calc(100vh - var(--space-8));
  background: var(--bg-elevated);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-lg);
  overflow: hidden;
}
.preview__header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2) var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--border);
}
.preview__meta {
  display: flex;
  flex: 1 1 260px;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.preview__name {
  font-weight: var(--fw-semibold);
  color: var(--text-primary);
}
.format-badge { padding: 1px 6px; border: 1px solid var(--border); border-radius: var(--radius-sm); color: var(--text-tertiary); font-size: var(--fs-caption); white-space: nowrap; }
.preview__path-row {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}
.preview__path {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-small);
  color: var(--text-tertiary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  user-select: text;
  cursor: text;
  flex: 1;
  min-width: 0;
}
.preview__actions {
  display: flex;
  flex: 1 1 560px;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-1);
  min-width: 0;
}
.icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-secondary);
  cursor: pointer;
}
.icon-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}
.preview__body {
  flex: 1;
  overflow: auto;
  padding: var(--space-4);
  background: var(--bg-muted);
}
.preview__pre {
  margin: 0;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-mono);
  line-height: 1.5;
  color: var(--text-primary);
  white-space: pre;
}
.media {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  overflow: auto;
  padding: var(--space-3);
}
.media__img { max-width: 100%; max-height: 100%; transition: transform var(--transition-fast); background: var(--bg-muted); }
.media--svg .media__img { background: transparent; }
.media__audio { width: min(560px, 100%); }
.media__video { max-width: 100%; max-height: 100%; }
.media__pdf { width: 100%; height: 100%; min-height: 70vh; border: none; }
.preview__notice { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-3); padding: var(--space-2) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-muted); font-size: var(--fs-small); }
.preview__notice-actions { display: inline-flex; gap: var(--space-3); flex: none; }
.preview__error { display: flex; align-items: center; gap: var(--space-3); color: var(--color-danger); font-size: var(--fs-small); }
.font { width: 100%; }
.font__lines p { margin: var(--space-3) 0; color: var(--text-primary); word-break: break-word; }
.font__lg { font-size: 40px; line-height: 1.3; }
.font__md { font-size: 24px; }
.font__sm { font-size: 14px; color: var(--text-secondary) !important; }
.nb { display: flex; flex-direction: column; gap: var(--space-3); padding: var(--space-3); }
.nb__cell { border: 1px solid var(--border); border-radius: var(--radius-sm); overflow: hidden; }
.nb__cell--markdown { background: var(--bg-surface); }
.nb__cell--code { background: var(--bg-muted); }
.nb__src { padding: var(--space-2) var(--space-3); font-size: var(--fs-body); overflow: auto; }
.nb__cell--code .nb__src { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); white-space: pre; }
.nb__out { margin: 0; padding: var(--space-2) var(--space-3); border-top: 1px dashed var(--border); font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); white-space: pre-wrap; color: var(--text-secondary); }
.nb__out.is-error { color: var(--color-danger); }
.pq { padding: var(--space-2); overflow: auto; }
.archive { padding: var(--space-2); }
.archive__list { list-style: none; margin: 0; padding: 0; }
.archive__list li { display: flex; justify-content: space-between; gap: var(--space-3); padding: var(--space-1) var(--space-2); border-bottom: 1px dashed var(--border); cursor: pointer; }
.archive__list li:hover { background: var(--bg-hover); }
.archive__list li.is-dir { color: var(--text-secondary); cursor: default; }
.archive__name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.archive__bar { display: flex; align-items: center; gap: var(--space-3); padding: var(--space-2); border-bottom: 1px solid var(--border); }
.archive__img { max-width: 100%; max-height: 70vh; display: block; margin: var(--space-3) auto; }
.archive__pre { margin: var(--space-2) 0 0; }
a.icon-btn { text-decoration: none; display: inline-flex; align-items: center; justify-content: center; }
.mode-switch { display: inline-flex; gap: 2px; border: 1px solid var(--border); border-radius: var(--radius-md); padding: 2px; margin-right: 6px; }
.mode-switch__btn { display: inline-flex; align-items: center; gap: 4px; border: none; background: none; cursor: pointer; padding: 3px 8px; border-radius: var(--radius-sm); font-size: var(--fs-small); color: var(--text-secondary); }
.mode-switch__btn.is-active { background: var(--color-primary-weak, rgba(64,128,255,0.14)); color: var(--text-primary); font-weight: 600; }

.hex-row {
  display: block;
}
.preview__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-top: 1px solid var(--border);
  font-size: var(--fs-small);
}
.muted {
  color: var(--text-tertiary);
}
.btn {
  height: var(--control-height);
  padding: 0 var(--space-4);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  cursor: pointer;
}
.dialog-enter-active,
.dialog-leave-active {
  transition: opacity var(--transition-normal);
}
.dialog-enter-from,
.dialog-leave-to {
  opacity: 0;
}
.preview__pre.is-wrap {
  white-space: pre-wrap;
  word-break: break-word;
}
.preview__pre.formatted {
  white-space: pre-wrap;
  word-break: break-word;
}
.icon-btn.is-on {
  color: var(--color-primary);
}
.preview__md {
  padding: var(--space-4);
  font-size: var(--fs-body);
  line-height: 1.7;
  color: var(--text-primary);
}
.preview__md h1, .preview__md h2, .preview__md h3, .preview__md h4 { margin: var(--space-3) 0 var(--space-2); }
.preview__md p { margin: var(--space-2) 0; }
.preview__md ul { margin: var(--space-2) 0; padding-left: var(--space-5); }
.preview__md blockquote { margin: var(--space-2) 0; padding-left: var(--space-3); border-left: 3px solid var(--border); color: var(--text-secondary); }
.preview__md code { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; }
.preview__md .md-pre { background: var(--bg-muted); padding: var(--space-3); border-radius: var(--radius-md); overflow: auto; }
.tk-kw { color: var(--color-primary); }
.tk-str { color: var(--color-success); }
.tk-com { color: var(--text-tertiary); font-style: italic; }
.tk-num { color: var(--color-warning); }
.search-box {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  padding: 0 var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
}
.search-input {
  width: 120px;
  border: none;
  background: transparent;
  color: var(--text-primary);
  font-size: var(--fs-small);
  outline: none;
}
.search-count { font-size: 11px; min-width: 30px; text-align: center; }
.icon-btn--sm { width: 22px; height: 22px; }
.preview__code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--fs-mono);
  line-height: 20px;
  overflow: auto;
  padding: var(--space-3) var(--space-4);
}
.code-row { display: flex; gap: var(--space-3); white-space: pre; }
.preview__code.is-wrap .code-row { white-space: pre-wrap; word-break: break-word; }
.code-ln {
  flex: none;
  width: 44px;
  text-align: right;
  color: var(--text-tertiary);
  user-select: none;
}
.code-cell { flex: 1; min-width: 0; }
.mark { background: color-mix(in srgb, var(--color-warning) 35%, transparent); color: inherit; }
.mark--active { background: var(--color-warning); color: #000; }
.md-table { border-collapse: collapse; margin: var(--space-2) 0; }
.md-table th, .md-table td { border: 1px solid var(--border); padding: 2px var(--space-2); }
.md-task { list-style: none; }
.resize-handle { position: absolute; z-index: 3; }
.resize-e { top: 0; right: -3px; width: 6px; height: 100%; cursor: ew-resize; }
.resize-s { left: 0; bottom: -3px; height: 6px; width: 100%; cursor: ns-resize; }
.resize-se { right: 0; bottom: 0; width: 14px; height: 14px; cursor: nwse-resize; background: linear-gradient(135deg, transparent 50%, var(--border) 50%); }
.preview__md img.md-img { max-width: 100%; height: auto; border-radius: var(--radius-sm); }
.preview__md hr { border: none; border-top: 1px solid var(--border); margin: var(--space-3) 0; }
.preview__md del { color: var(--text-tertiary); }
.preview__md .md-footnotes { margin-top: var(--space-2); padding-left: var(--space-5); font-size: var(--fs-small); }
.preview__md .md-fnref a { text-decoration: none; }
.preview__md ol { padding-left: var(--space-5); }
.tk-key { color: var(--color-info, #4aa3ff); }
.preview__md .md-toc { border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-3) var(--space-4); margin-bottom: var(--space-4); background: var(--bg-muted); }
.preview__md .md-toc-title { font-weight: var(--fw-semibold); margin-bottom: var(--space-2); }
.preview__md .md-toc ul { list-style: none; padding-left: 0; margin: 0; }
.preview__md .md-toc-l2 { padding-left: var(--space-3); }
.preview__md .md-toc-l3 { padding-left: var(--space-5); }
.preview__md .md-toc-l4, .preview__md .md-toc-l5, .preview__md .md-toc-l6 { padding-left: var(--space-6); }
.preview__md .md-toc a { color: var(--color-primary); text-decoration: none; }
.preview__md .md-toc { position: static; }
.preview__md .md-toc summary { cursor: pointer; }
.preview__md .md-toc[open] .md-toc-title { margin-bottom: var(--space-2); }
.tk-add { color: var(--color-success); }
.tk-del { color: var(--color-danger); }
.tk-hunk { color: var(--color-primary); }
</style>

<style>
/* v-html 注入内容样式（非 scoped，否则不生效） */
.tk-kw { color: #7e67ff; }
.tk-str { color: #16a34a; }
.tk-com { color: #9ca3af; font-style: italic; }
.tk-num { color: #d97706; }
.tk-key { color: #2563eb; }
.tk-add { color: #16a34a; }
.tk-del { color: #dc2626; }
.tk-hunk { color: #2563eb; }
.mark { background: rgba(250, 204, 21, 0.4); color: inherit; }
.mark--active { background: #facc15; color: #000; }
.md-img { max-width: 100%; height: auto; border-radius: 4px; }
.md-pre { background: rgba(127,127,127,0.12); padding: 8px 12px; border-radius: 6px; overflow: auto; }
.md-ul, .md-table, .md-footnotes, .md-toc ul { margin: 8px 0; }
.md-ul { padding-left: 20px; }
.md-task { list-style: none; }
.md-table { border-collapse: collapse; }
.md-table th, .md-table td { border: 1px solid var(--border, #d0d5dd); padding: 2px 10px; }
.md-footnotes { padding-left: 20px; font-size: 12px; }
.md-fnref a { text-decoration: none; }
.md-toc { position: static; border: 1px solid var(--border, #d0d5dd); border-radius: 6px; padding: 8px 12px; margin-bottom: 12px; background: rgba(127,127,127,0.06); }
.md-toc summary { cursor: pointer; font-weight: 600; }
.md-toc ul { list-style: none; padding-left: 0; margin: 6px 0 0; }
.md-toc-l2 { padding-left: 12px; }
.md-toc-l3 { padding-left: 24px; }
.md-toc-l4, .md-toc-l5, .md-toc-l6 { padding-left: 36px; }
.md-toc a { color: #2563eb; text-decoration: none; }
.md-toc [id] { scroll-margin-top: 12px; }
.preview--min {
  position: fixed;
  right: 20px;
  bottom: 20px;
  width: 380px !important;
  height: auto !important;
}
.preview--min .preview__body,
.preview--min .preview__footer { display: none; }
.csv-wrap { overflow: auto; padding: var(--space-3) var(--space-4); }
</style>
<style>
.csv-table { border-collapse: collapse; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; }
.csv-table th, .csv-table td { border: 1px solid var(--border, #d0d5dd); padding: 2px 8px; white-space: nowrap; }
.csv-table thead th { position: sticky; top: 0; background: rgba(127,127,127,0.15); font-weight: 600; }
.log-ts { color: #6b7280; }
.log-err { color: #dc2626; font-weight: 600; }
.log-warn { color: #d97706; font-weight: 600; }
.log-info { color: #2563eb; }
.log-dbg { color: #9ca3af; }
.preview__header { cursor: move; }
.preview.is-dragging { user-select: none; }
.csv-tools { display: flex; align-items: center; gap: var(--space-2); margin-bottom: var(--space-2); }
.csv-table thead th { cursor: pointer; user-select: none; }
.csv-table thead th.is-sorted { color: var(--color-primary); }
.level-select {
  height: 26px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--fs-small);
}
.md-toc-float {
  position: absolute;
  top: 48px;
  right: 12px;
  width: 260px;
  max-height: 70%;
  overflow: auto;
  z-index: 5;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-elevated);
  box-shadow: var(--shadow-lg);
  padding: var(--space-3);
  font-size: var(--fs-small);
}
.md-toc-float ul { list-style: none; margin: var(--space-2) 0 0; padding: 0; }
.md-toc-float li { padding: 2px 0; cursor: pointer; color: var(--text-secondary); }
.md-toc-float li:hover { color: var(--color-primary); }
.md-toc-float .lvl-2 { padding-left: var(--space-2); }
.md-toc-float .lvl-3 { padding-left: var(--space-4); }
.md-toc-float .lvl-4, .md-toc-float .lvl-5, .md-toc-float .lvl-6 { padding-left: var(--space-5); }
.time-input { height: 26px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); font-size: 11px; }
.md-toc-float li.is-active { color: var(--color-primary); font-weight: var(--fw-semibold); }
</style>
