<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 容器控制台：命令/终端双模式（多标签、主题、历史、搜索、自动滚动、原始按键、重连）。 */
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { execComponent } from '@/api/components'
import ConfirmDialog from '@/components/common/ConfirmDialog.vue'
import FloatingPanel from '@/components/common/FloatingPanel.vue'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import { getRuntimeConfig } from '@/config/runtimeConfig'
import { getToken } from '@/utils/token'

const props = defineProps<{ visible: boolean; componentId: string; componentName?: string; nodeName?: string; status?: string }>()
const emit = defineEmits<{ (e: 'close'): void }>()

const toast = useToast()
const mode = ref<'cmd' | 'term'>('cmd')
const input = ref('')
const running = ref(false)
const lines = ref<string[]>([])

const HIST_MAX = 100
const HIST_PAGE = 10
const history = ref<string[]>([])
let hIndex = -1
let draft = ''
const histKey = computed(() => `maas.console.history.${props.componentId}`)
function loadHistory(): void {
  try { history.value = JSON.parse(localStorage.getItem(histKey.value) || '[]').slice(-HIST_MAX) } catch { history.value = [] }
  hIndex = history.value.length
  draft = ''
}
function persistHistory(): void { try { localStorage.setItem(histKey.value, JSON.stringify(history.value)) } catch { /* ignore */ } }
function pushHistory(cmd: string): void {
  if (history.value[history.value.length - 1] !== cmd) history.value.push(cmd)
  if (history.value.length > HIST_MAX) history.value = history.value.slice(-HIST_MAX)
  hIndex = history.value.length
  draft = ''
  persistHistory()
}
function setInput(i: number): void {
  if (i < 0 || i > history.value.length) return
  hIndex = i
  input.value = i >= history.value.length ? draft : history.value[i]
}
loadHistory()
watch(() => props.componentId, loadHistory)

const quick = [
  'cat /etc/os-release', 'uname -a', 'id', "cat /proc/1/cmdline | tr '\\0' ' '",
  'cat /proc/meminfo | head -5', 'cat /proc/loadavg', 'df -h', 'ls -la /', 'env'
]
const runnable = (): boolean => !props.status || props.status === 'running' || props.status === 'deploying'
const stripAnsi = (s: string): string => s.replace(/\x1b\[[0-9;?]*[a-zA-Z]/g, '')
const escapeHtml = (s: string): string => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c] as string))

// ---------- 输出区：自动滚动 ----------
const outEl = ref<HTMLElement | null>(null)
const autoScroll = ref(true)
const unseen = ref(0)
function isBottom(el: HTMLElement): boolean { return el.scrollHeight - el.scrollTop - el.clientHeight <= 12 }
function onScroll(e: Event): void {
  const el = e.target as HTMLElement
  if (isBottom(el)) { autoScroll.value = true; unseen.value = 0 } else { autoScroll.value = false }
}
function scrollBottom(): void { void nextTick(() => { const el = outEl.value; if (el) el.scrollTop = el.scrollHeight }) }
function notifyAppend(n = 1): void { if (autoScroll.value) scrollBottom(); else unseen.value += n }
function goBottom(): void { autoScroll.value = true; unseen.value = 0; scrollBottom() }
function resetScroll(): void { autoScroll.value = true; unseen.value = 0; scrollBottom() }

// ---------- 命令模式 ----------
const showLineNo = ref(localStorage.getItem('maas.console.lineno') === '1')
const cmdDisplay = computed(() => lines.value.flatMap((l) => l.split('\n')))
function toggleLineNo(): void { showLineNo.value = !showLineNo.value; try { localStorage.setItem('maas.console.lineno', showLineNo.value ? '1' : '0') } catch { /* ignore */ } }
async function copyOutput(): Promise<void> {
  try { await navigator.clipboard.writeText(outputText.value); toast.success(tt('node.copied', '已复制输出')) } catch { toast.error(tt('node.copyFailed', '复制失败')) }
}

// ---------- 输出搜索（Ctrl+F） ----------
const searchVisible = ref(false)
const searchQuery = ref('')
const searchIndex = ref(0)
const outputText = computed(() => (mode.value === 'cmd' ? cmdDisplay.value.join('\n') : (current.value?.lines || []).join('')))
const matchCount = computed(() => {
  const q = searchQuery.value.toLowerCase()
  if (!q) return 0
  const low = outputText.value.toLowerCase()
  let n = 0, i = 0
  while (true) { const p = low.indexOf(q, i); if (p < 0) break; n++; i = p + q.length }
  return n
})
function segments(text: string): { t: string; hit: boolean }[] {
  const q = searchQuery.value.toLowerCase()
  if (!q) return [{ t: text, hit: false }]
  const low = text.toLowerCase(); const res: { t: string; hit: boolean }[] = []
  let i = 0
  while (true) {
    const p = low.indexOf(q, i)
    if (p < 0) { res.push({ t: text.slice(i), hit: false }); break }
    if (p > i) res.push({ t: text.slice(i, p), hit: false })
    res.push({ t: text.slice(p, p + q.length), hit: true })
    i = p + q.length
  }
  return res
}
const termHtml = computed(() => {
  const text = (current.value?.lines || []).join('')
  const q = searchQuery.value.toLowerCase()
  if (!q) return escapeHtml(text)
  const low = text.toLowerCase(); let out = ''; let i = 0
  while (true) {
    const p = low.indexOf(q, i)
    if (p < 0) { out += escapeHtml(text.slice(i)); break }
    out += escapeHtml(text.slice(i, p)) + '<mark class="hl">' + escapeHtml(text.slice(p, p + q.length)) + '</mark>'
    i = p + q.length
  }
  return out
})
function openSearch(): void {
  searchVisible.value = true
  void nextTick(() => (document.querySelector('.search-bar input') as HTMLInputElement | null)?.focus())
}
function closeSearch(): void { searchVisible.value = false; searchQuery.value = ''; searchIndex.value = 0 }
function nextMatch(prev: boolean): void {
  if (!matchCount.value) return
  searchIndex.value = (searchIndex.value + (prev ? -1 : 1) + matchCount.value) % matchCount.value
  void nextTick(() => outEl.value?.querySelectorAll('.hl')[searchIndex.value]?.scrollIntoView({ block: 'center' }))
}
watch(searchQuery, () => { searchIndex.value = 0; void nextTick(() => outEl.value?.querySelectorAll('.hl')[0]?.scrollIntoView({ block: 'center' })) })

// ---------- 历史搜索（Ctrl+R，命令模式） ----------
const histSearchVisible = ref(false)
const histIndex = ref(0)
const histResults = computed(() => {
  const q = input.value.trim().toLowerCase()
  return history.value.filter((h) => !q || h.toLowerCase().includes(q)).slice(-50).reverse()
})
function openHistSearch(): void { histSearchVisible.value = true; histIndex.value = 0 }
function pickHistory(i: number): void { const h = histResults.value[i]; if (h !== undefined) input.value = h; histSearchVisible.value = false }
watch(input, () => { if (histSearchVisible.value) histIndex.value = 0 })

async function run(cmd?: string): Promise<void> {
  const command = (cmd ?? input.value).trim()
  if (!command || running.value || !runnable()) return
  histSearchVisible.value = false
  running.value = true
  const ts = new Date().toLocaleTimeString()
  let added = 0
  const push = (s: string): void => { lines.value.push(s); added++ }
  push(`[${ts}] $ ${command}`)
  pushHistory(command)
  input.value = ''
  try {
    const res = await execComponent(props.componentId, command, 20)
    if (res.stdout) push(res.stdout.replace(/\s+$/, ''))
    if (res.stderr) push(`[stderr] ${res.stderr.replace(/\s+$/, '')}`)
    push(`[exit ${res.exitCode}]`)
    if (res.exitCode === 127) push(tt('containerConsole.commandMissing', '[hint] 命令不存在：镜像未安装该工具，可尝试读取 /proc 或改用镜像内工具。'))
  } catch (e) {
    toast.error((e as Error).message)
    push(`[error] ${(e as Error).message}`)
  } finally {
    running.value = false
    notifyAppend(added)
  }
}
function onKey(e: KeyboardEvent): void {
  if (e.ctrlKey && (e.key === 'r' || e.key === 'R')) { e.preventDefault(); openHistSearch(); return }
  if (histSearchVisible.value) {
    if (e.key === 'ArrowUp') { histIndex.value = Math.max(0, histIndex.value - 1); e.preventDefault(); return }
    if (e.key === 'ArrowDown') { histIndex.value = Math.min(histResults.value.length - 1, histIndex.value + 1); e.preventDefault(); return }
    if (e.key === 'Enter') { pickHistory(histIndex.value); e.preventDefault(); return }
    if (e.key === 'Escape') { histSearchVisible.value = false; e.preventDefault(); return }
    return
  }
  if (e.key === 'Enter') { void run(); return }
  if (e.key === 'ArrowUp') { if (hIndex > 0) setInput(hIndex - 1); e.preventDefault(); return }
  if (e.key === 'ArrowDown') { setInput(hIndex < history.value.length ? hIndex + 1 : history.value.length); e.preventDefault(); return }
  if (e.key === 'PageUp') { setInput(Math.max(0, hIndex - HIST_PAGE)); e.preventDefault(); return }
  if (e.key === 'PageDown') { setInput(Math.min(history.value.length, hIndex + HIST_PAGE)); e.preventDefault(); return }
}
function clear(): void {
  if (mode.value === 'cmd') lines.value = []
  else if (current.value) current.value.lines = []
  resetScroll()
}

// ---------- 终端模式（多标签） ----------
interface TermTab { id: number; title: string; ws: WebSocket | null; lines: string[]; connected: boolean; attempts: number; closing: boolean; shell?: string }
let seq = 0
const tabs = ref<TermTab[]>([])
const activeTab = ref(0)
const panelSize = ref({ width: 760, height: 480 })
const current = computed<TermTab | undefined>(() => tabs.value[activeTab.value])

// ---------- 最小化与状态持久化 ----------
const minimized = ref(false)
const stateKey = computed(() => `maas.console.state.${props.componentId}`)
function saveState(): void {
  try {
    localStorage.setItem(stateKey.value, JSON.stringify({
      mode: mode.value,
      minimized: minimized.value,
      tabs: tabs.value.slice(0, 5).map((tb) => ({ title: tb.title, data: tb.lines.join('').slice(-20000) }))
    }))
  } catch { /* ignore */ }
}
function loadState(): void {
  minimized.value = false
  try {
    const s = JSON.parse(localStorage.getItem(stateKey.value) || 'null')
    if (!s) return
    if (s.mode === 'term' || s.mode === 'cmd') mode.value = s.mode
    minimized.value = !!s.minimized
    if (Array.isArray(s.tabs) && s.tabs.length) {
      tabs.value = s.tabs.slice(0, 5).map((it: { title?: string; data?: string }) => {
        const id = ++seq
        return { id, title: it.title || `shell ${id}`, ws: null, lines: [it.data || ''], connected: false, attempts: 0, closing: false }
      })
      activeTab.value = 0
    }
  } catch { /* ignore */ }
}
loadState()
watch(() => props.componentId, () => { if (props.visible) { loadHistory(); loadState() } })
function toggleMinimize(): void { minimized.value = true; saveState() }
function restoreConsole(): void {
  minimized.value = false
  saveState()
  void nextTick(() => { const tab = current.value; if (tab) sendResize(tab) })
}

// ---------- 终端样式主题 ----------
interface Theme { id: string; name: string; bg: string; fg: string; fontSize: number }
const presets: Theme[] = [
  { id: 'midnight', name: tt('containerConsole.theme.midnight', '午夜蓝'), bg: '#0d1117', fg: '#c9d1d9', fontSize: 13 },
  { id: 'matrix', name: tt('containerConsole.theme.matrix', '墨绿'), bg: '#0b1f16', fg: '#c7f0d8', fontSize: 13 },
  { id: 'solar', name: 'Solarized', bg: '#002b36', fg: '#93a1a1', fontSize: 13 },
  { id: 'light', name: tt('containerConsole.theme.light', '浅色'), bg: '#f6f8fa', fg: '#24292f', fontSize: 13 },
  { id: 'contrast', name: tt('containerConsole.theme.contrast', '高对比'), bg: '#000000', fg: '#ffffff', fontSize: 14 }
]
const style = ref<Theme>({ ...presets[0] })
const styleVisible = ref(false)
function loadStyle(): void {
  try {
    const saved = localStorage.getItem('maas.term.style')
    if (saved) style.value = { ...style.value, ...JSON.parse(saved) }
  } catch { /* ignore */ }
}
function applyPreset(t: Theme): void { style.value = { ...t }; persistStyle() }
function persistStyle(): void { try { localStorage.setItem('maas.term.style', JSON.stringify(style.value)) } catch { /* ignore */ } }
loadStyle()

const rawMode = ref(localStorage.getItem('maas.term.raw') !== '0')
function toggleRaw(): void { rawMode.value = !rawMode.value; try { localStorage.setItem('maas.term.raw', rawMode.value ? '1' : '0') } catch { /* ignore */ } }

function addTab(): void {
  tabs.value.push({ id: ++seq, title: `shell ${seq}`, ws: null, lines: [], connected: false, attempts: 0, closing: false })
  activeTab.value = tabs.value.length - 1
  connectTab(tabs.value[tabs.value.length - 1])
  resetScroll()
  saveState()
}
const pendingClose = ref<number | null>(null)
const confirmCloseVisible = ref(false)
function closeTab(i: number): void {
  if (tabs.value[i]?.connected) { pendingClose.value = i; confirmCloseVisible.value = true; return }
  doClose(i)
}
function doClose(i: number): void {
  const tab = tabs.value[i]
  if (tab) { tab.closing = true; try { tab.ws?.send(JSON.stringify({ type: 'close' })) } catch { /* ignore */ } tab.ws?.close() }
  tabs.value.splice(i, 1)
  activeTab.value = Math.max(0, Math.min(activeTab.value, tabs.value.length - 1))
  pendingClose.value = null
  confirmCloseVisible.value = false
  resetScroll()
  saveState()
}
function pushTerm(tab: TermTab, s: string): void {
  tab.lines.push(s)
  if (tab.lines.length > 5000) tab.lines.splice(0, tab.lines.length - 5000)
  if (tab === current.value) notifyAppend(1)
}
function connectTab(tab: TermTab): void {
  if (tab.ws || !runnable()) return
  const proto = location.protocol === 'https:' ? 'wss' : 'ws'
  const token = getToken()
  const wsBase = (getRuntimeConfig().wsBaseUrl || `${proto}://${location.host}`).replace(/\/$/, '')
  const ws = new WebSocket(`${wsBase}/ws/containers/exec?componentId=${encodeURIComponent(props.componentId)}&token=${encodeURIComponent(token)}`)
  tab.ws = ws
  ws.onopen = () => { tab.connected = true; tab.attempts = 0; sendResize(tab) }
  ws.onmessage = (ev) => {
    try {
      const f = JSON.parse(ev.data)
      if (f.type === 'data') pushTerm(tab, stripAnsi(f.data))
      else if (f.type === 'exit') { pushTerm(tab, f.reason === 'idle' ? '\r\n[session closed: idle]' : '\r\n[session closed]'); tab.connected = false }
      else if (f.type === 'error') { pushTerm(tab, `[error] ${f.message}`); tab.connected = false }
      else if (f.type === 'file_progress' && f.dir === 'upload') {
        const tr = runningUpload(); if (tr) tr.received = f.received
        if (uploadAck && f.received >= uploadExpected) { const a = uploadAck; uploadAck = null; a() }
      } else if (f.type === 'file_progress' && f.dir === 'download') {
        const tr = runningDownload(); if (tr) { tr.received = f.received; tr.size = f.total || tr.size }
      } else if (f.type === 'file_chunk') {
        if (downloadState) downloadState.parts.push(base64ToBytes(f.data))
      } else if (f.type === 'file_done') {
        const tr = f.dir === 'upload' ? runningUpload() : runningDownload()
        if (tr) { tr.status = 'done'; tr.received = tr.size || tr.received; tr.sha256 = f.sha256 }
        if (f.dir === 'download' && downloadState) { saveBlob(downloadState.t.name, downloadState.parts); downloadState = null }
        toast.success(f.dir === 'upload' ? tt('node.uploadDone', '上传完成') : tt('node.downloadDone', '下载完成'))
        if (filePanelVisible.value) listPath(filePath.value)
      } else if (f.type === 'file_error') {
        const tr = runningUpload() || runningDownload()
        if (tr) { tr.status = 'error'; tr.error = f.message }
        if (downloadState) downloadState = null
        toast.error(f.message || tt('node.fileError', '文件传输失败'))
      } else if (f.type === 'file_list') {
        fileEntries.value = f.entries || []
        filePath.value = f.path || filePath.value
        fileError.value = f.error || ''
      }
    } catch { pushTerm(tab, String(ev.data)) }
  }
  ws.onclose = () => {
    tab.ws = null
    failTransfers(tt('node.fileDisconnected', '连接已断开，传输中断'))
    if (!tab.closing && runnable() && tab.attempts < 3 && tabs.value.includes(tab)) {
      tab.attempts++
      tab.connected = false
      pushTerm(tab, `\r\n[disconnected, reconnecting ${tab.attempts}/3...]`)
      window.setTimeout(() => { if (tabs.value.includes(tab)) connectTab(tab) }, 1000 * tab.attempts)
    } else { tab.connected = false }
  }
  ws.onerror = () => { tab.connected = false }
}
function reconnect(): void { const tab = current.value; if (!tab) return; tab.attempts = 0; connectTab(tab) }
function sendResize(tab: TermTab): void {
  if (!tab.ws || tab.ws.readyState !== WebSocket.OPEN) return
  const rows = Math.max(8, Math.floor((panelSize.value.height - 140) / (style.value.fontSize + 5)))
  const cols = Math.max(20, Math.floor((panelSize.value.width - 40) / (style.value.fontSize * 0.6)))
  tab.ws.send(JSON.stringify({ type: 'resize', rows, cols }))
}
function onPanelResize(size: { width: number; height: number }): void {
  panelSize.value = size
  tabs.value.forEach((t) => sendResize(t))
}
const termInput = ref('')
function sendTerm(): void {
  const tab = current.value
  if (!tab?.ws || tab.ws.readyState !== WebSocket.OPEN || !termInput.value) return
  tab.ws.send(JSON.stringify({ type: 'input', data: termInput.value + '\n' }))
  termInput.value = ''
}
function sendRaw(data: string): void {
  const tab = current.value
  if (!tab?.ws || tab.ws.readyState !== WebSocket.OPEN || !data) return
  tab.ws.send(JSON.stringify({ type: 'input', data }))
}
/** 原始按键透传：特殊键/控制键在此发送，可打印字符交给 input 事件（兼容 IME/粘贴）。 */
function onRawKey(e: KeyboardEvent): void {
  if ((e.ctrlKey || e.metaKey) && (e.key === 'f' || e.key === 'F')) return
  if (!current.value?.connected) return
  if (e.ctrlKey && e.shiftKey && (e.key === 'C' || e.key === 'c')) {
    const sel = window.getSelection()?.toString()
    if (sel) { navigator.clipboard.writeText(sel); toast.success(tt('node.copied', '已复制输出')) }
    e.preventDefault(); return
  }
  if (e.isComposing) return
  const map: Record<string, string> = {
    Enter: '\r', Tab: '\t', Backspace: '\x7f', Escape: '\x1b', Delete: '\x1b[3~',
    ArrowUp: '\x1b[A', ArrowDown: '\x1b[B', ArrowRight: '\x1b[C', ArrowLeft: '\x1b[D',
    Home: '\x1b[H', End: '\x1b[F', PageUp: '\x1b[5~', PageDown: '\x1b[6~'
  }
  if (map[e.key]) { e.preventDefault(); sendRaw(map[e.key]); return }
  if (e.ctrlKey && !e.altKey && !e.metaKey && e.key.length === 1) {
    const code = e.key.toUpperCase().charCodeAt(0) - 64
    if (code >= 1 && code <= 26) { e.preventDefault(); sendRaw(String.fromCharCode(code)) }
  }
}
const composing = ref(false)
function onRawInput(e: Event): void {
  if (composing.value) return
  const el = e.target as HTMLInputElement
  if (el.value) { sendRaw(el.value); el.value = '' }
}
function onCompositionEnd(e: CompositionEvent): void {
  composing.value = false
  const el = e.target as HTMLInputElement
  if (el.value) { sendRaw(el.value); el.value = '' }
}
function download(): void {
  const tab = current.value
  if (!tab) return
  const blob = new Blob([tab.lines.join('')], { type: 'text/plain' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = `${props.componentName || props.componentId}-${tab.title}.txt`
  a.click()
  URL.revokeObjectURL(a.href)
}

// ---------- 文件传输（浏览器 ↔ 容器） ----------
interface Transfer { id: number; dir: 'upload' | 'download'; name: string; size: number; received: number; status: 'running' | 'done' | 'error'; sha256?: string; error?: string; file?: File; path?: string }
const transfers = ref<Transfer[]>([])
const transfersVisible = ref(false)
const filePanelVisible = ref(false)
const filePath = ref('/tmp')
const fileEntries = ref<Array<{ name: string; dir: boolean; size: number; mtime: number }>>([])
const fileError = ref('')
const dragOver = ref(false)
const uploadInput = ref<HTMLInputElement | null>(null)
const uploadDir = ref(localStorage.getItem('maas.file.dir') || '/tmp')
const FILE_CHUNK = 16 * 1024
const FILE_MAX = 512 * 1024 * 1024
let transferSeq = 0
let uploadAck: (() => void) | null = null
let uploadReject: ((e: Error) => void) | null = null
let uploadExpected = 0
let downloadState: { t: Transfer; parts: Uint8Array[] } | null = null
const uploadQueue: File[] = []
let uploadBusy = false

const wrap = ref(localStorage.getItem('maas.term.wrap') !== '0')
function toggleWrap(): void { wrap.value = !wrap.value; try { localStorage.setItem('maas.term.wrap', wrap.value ? '1' : '0') } catch { /* ignore */ } }
const autoCopy = ref(localStorage.getItem('maas.term.autocopy') === '1')
function toggleAutoCopy(): void { autoCopy.value = !autoCopy.value; try { localStorage.setItem('maas.term.autocopy', autoCopy.value ? '1' : '0') } catch { /* ignore */ } }
function onOutMouseUp(): void {
  if (!autoCopy.value) return
  const sel = window.getSelection()?.toString()
  if (sel) void navigator.clipboard.writeText(sel)
}

function tabWs(): WebSocket | null {
  const tab = current.value
  return tab?.ws && tab.ws.readyState === WebSocket.OPEN ? tab.ws : null
}
function bytesToBase64(bytes: Uint8Array): string {
  let s = ''
  const c = 0x8000
  for (let i = 0; i < bytes.length; i += c) s += String.fromCharCode.apply(null, Array.from(bytes.subarray(i, i + c)))
  return btoa(s)
}
function base64ToBytes(b64: string): Uint8Array {
  const bin = atob(b64)
  const out = new Uint8Array(new ArrayBuffer(bin.length))
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i)
  return out
}
function waitUploadAck(): Promise<void> { return new Promise((resolve, reject) => { uploadAck = resolve; uploadReject = reject }) }
/** 缓冲背压：等待 WS 发送缓冲降到阈值以下。 */
async function waitBuffer(ws: WebSocket): Promise<void> {
  while (ws.bufferedAmount > 1024 * 1024) {
    await new Promise((r) => setTimeout(r, 30))
    if (ws.readyState !== WebSocket.OPEN) throw new Error(tt('containerConsole.disconnected', '连接已断开'))
  }
}
function failTransfers(msg: string): void {
  for (const tr of transfers.value) {
    if (tr.status === 'running') { tr.status = 'error'; tr.error = msg }
  }
  if (uploadReject) { const r = uploadReject; uploadReject = null; uploadAck = null; r(new Error(msg)) }
  downloadState = null
}
function runningUpload(): Transfer | undefined { return transfers.value.find((x) => x.dir === 'upload' && x.status === 'running') }
function runningDownload(): Transfer | undefined { return transfers.value.find((x) => x.dir === 'download' && x.status === 'running') }

function onPick(e: Event): void {
  const input = e.target as HTMLInputElement
  if (input.files?.length) void uploadFiles(Array.from(input.files))
  input.value = ''
}
function onDrop(e: DragEvent): void {
  dragOver.value = false
  if (e.dataTransfer?.files?.length) void uploadFiles(Array.from(e.dataTransfer.files))
}
function onPaste(e: ClipboardEvent): void {
  const files = e.clipboardData?.files
  if (files?.length) { void uploadFiles(Array.from(files)) }
}
async function uploadFiles(files: File[]): Promise<void> {
  const ws = tabWs()
  if (!ws) { toast.error(tt('node.fileNoConn', '终端未连接，无法传输文件')); return }
  try { localStorage.setItem('maas.file.dir', uploadDir.value) } catch { /* ignore */ }
  for (const f of files) {
    if (f.size > FILE_MAX) { toast.error(tt('node.fileTooLarge', '文件超过 512MB 上限')); continue }
    uploadQueue.push(f)
  }
  if (uploadBusy) return
  uploadBusy = true
  try {
    while (uploadQueue.length) {
      const file = uploadQueue.shift() as File
      const wsNow = tabWs()
      if (!wsNow) { toast.error(tt('node.fileNoConn', '终端未连接，无法传输文件')); break }
      const tr: Transfer = { id: ++transferSeq, dir: 'upload', name: file.name, size: file.size, received: 0, status: 'running', file }
      transfers.value.push(tr); transfersVisible.value = true
      uploadExpected = 0
      uploadAck = null
      const dest = `${uploadDir.value.replace(/\/+$/, '')}/${file.name}`
      try {
        wsNow.send(JSON.stringify({ type: 'file_upload_start', path: dest, name: file.name, size: file.size }))
        const bytes = new Uint8Array(await file.arrayBuffer())
        for (let off = 0; off < bytes.length; off += FILE_CHUNK) {
          await waitBuffer(wsNow)
          const slice = bytes.subarray(off, off + FILE_CHUNK)
          uploadExpected += slice.length
          const ack = waitUploadAck()
          wsNow.send(JSON.stringify({ type: 'file_upload_chunk', data: bytesToBase64(slice) }))
          await ack
        }
        wsNow.send(JSON.stringify({ type: 'file_upload_end' }))
      } catch (e) {
        tr.status = 'error'; tr.error = (e as Error).message
      }
    }
  } finally { uploadBusy = false }
}
function retryTransfer(tr: Transfer): void {
  if (tr.dir === 'upload' && tr.file) { tr.status = 'running'; tr.error = ''; tr.received = 0; void uploadFiles([tr.file]) }
  else if (tr.dir === 'download' && tr.path) { tr.status = 'running'; tr.error = ''; tr.received = 0; downloadFile(tr.path) }
}
function downloadFile(path: string): void {
  const ws = tabWs()
  if (!ws) { toast.error(tt('node.fileNoConn', '终端未连接，无法传输文件')); return }
  const name = path.split('/').pop() || 'file'
  const tr: Transfer = { id: ++transferSeq, dir: 'download', name, size: 0, received: 0, status: 'running', path }
  transfers.value.push(tr); transfersVisible.value = true
  downloadState = { t: tr, parts: [] }
  ws.send(JSON.stringify({ type: 'file_download', path }))
}
function listPath(p: string): void {
  const ws = tabWs()
  if (!ws) { toast.error(tt('node.fileNoConn', '终端未连接，无法浏览文件')); return }
  filePath.value = p
  fileError.value = ''
  ws.send(JSON.stringify({ type: 'file_list', path: p }))
}
function openFilePanel(): void {
  filePanelVisible.value = !filePanelVisible.value
  if (filePanelVisible.value) listPath(filePath.value || uploadDir.value)
}
function openEntry(name: string, dir: boolean): void {
  const p = `${filePath.value.replace(/\/+$/, '')}/${name}`
  if (dir) listPath(p); else downloadFile(p)
}
function parentPath(): void {
  const p = filePath.value.replace(/\/+$/, '')
  const idx = p.lastIndexOf('/')
  listPath(idx <= 0 ? '/' : p.slice(0, idx))
}
function formatSize(n: number): string { if (n < 1024) return n + 'B'; if (n < 1024 * 1024) return (n / 1024).toFixed(1) + 'KB'; return (n / 1024 / 1024).toFixed(1) + 'MB' }
function saveBlob(name: string, parts: Uint8Array[]): void {
  const blob = new Blob(parts as unknown as BlobPart[], { type: 'application/octet-stream' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = name
  a.click()
  URL.revokeObjectURL(a.href)
}
function clearDone(): void { transfers.value = transfers.value.filter((x) => x.status === 'running') }

// ---------- 标签重命名 ----------
const editingTab = ref<number | null>(null)
const editTitle = ref('')
function startRename(i: number): void {
  editingTab.value = i
  editTitle.value = tabs.value[i]?.title || ''
  void nextTick(() => { const el = document.querySelector('.term-rename') as HTMLInputElement | null; el?.focus(); el?.select() })
}
function saveRename(i: number): void {
  if (editingTab.value !== i) return
  const name = editTitle.value.trim()
  if (name && tabs.value[i]) tabs.value[i].title = name
  editingTab.value = null
  saveState()
}

// ---------- 全局快捷键 ----------
function onGlobalKey(e: KeyboardEvent): void {
  if (!props.visible || minimized.value) return
  if ((e.ctrlKey || e.metaKey) && (e.key === 'f' || e.key === 'F')) { e.preventDefault(); openSearch(); return }
  if (e.key === 'Escape') {
    if (histSearchVisible.value) histSearchVisible.value = false
    else if (searchVisible.value) closeSearch()
  }
}

watch(() => props.visible, (v) => {
  window.removeEventListener('keydown', onGlobalKey)
  window.removeEventListener('beforeunload', saveState)
  if (v) {
    if (mode.value === 'term' && !tabs.value.length) addTab()
    window.addEventListener('keydown', onGlobalKey)
    window.addEventListener('beforeunload', saveState)
  } else {
    saveState()
    tabs.value.forEach((t) => { t.closing = true; t.ws?.close() })
    tabs.value = []
  }
}, { immediate: true })
watch(mode, (m) => { if (m === 'term' && !tabs.value.length) addTab(); resetScroll(); saveState() })
watch(activeTab, () => resetScroll())
let saveTimer: ReturnType<typeof setInterval> | null = null
saveTimer = setInterval(() => { if (props.visible) saveState() }, 5000)
onBeforeUnmount(() => {
  if (saveTimer) clearInterval(saveTimer)
  saveState()
  tabs.value.forEach((t) => t.ws?.close())
  window.removeEventListener('keydown', onGlobalKey)
  window.removeEventListener('beforeunload', saveState)
})
</script>

<template>
  <button v-if="visible && minimized" class="console-dock" type="button" @click="restoreConsole">
    <i :class="current?.connected ? 'dot on' : 'dot'" />
    {{ tt('node.console', '容器控制台') }} · {{ componentName || componentId }}
    <span v-if="tabs.length" class="console-dock__count">{{ tabs.length }}</span>
  </button>
  <FloatingPanel :visible="visible" :minimized="minimized" :storage-key="componentId"
    :title="`${tt('node.console', '容器控制台')} · ${componentName || componentId}`"
    :width="760" :height="480" @minimize="toggleMinimize" @resize="onPanelResize" @close="emit('close')">
    <div class="console" @dragover.prevent="dragOver = true" @dragleave="dragOver = false" @drop.prevent="onDrop" @paste="onPaste">
      <input ref="uploadInput" type="file" multiple style="display:none" @change="onPick" />
      <div v-if="dragOver" class="drop-hint">{{ tt('node.dropHint', '松开以上传到容器') }}</div>
      <p v-if="!runnable()" class="console__warn">{{ tt('node.consoleNotRunning', '组件未运行，无法执行命令（先启动组件）') }}</p>
      <div class="console__toolbar">
        <button class="tab" :class="{ 'is-active': mode === 'cmd' }" type="button" @click="mode = 'cmd'">{{ tt('node.modeCmd', '命令') }}</button>
        <button class="tab" :class="{ 'is-active': mode === 'term' }" type="button" @click="mode = 'term'">{{ tt('node.modeTerm', '终端') }}</button>
        <template v-if="mode === 'cmd'">
          <span v-for="q in quick" :key="q" class="chip" @click="run(q)">{{ q }}</span>
          <button class="btn" type="button" @click="toggleLineNo"># {{ showLineNo ? tt('node.lineNoOff', '隐藏行号') : tt('node.lineNoOn', '行号') }}</button>
          <button class="btn" type="button" :disabled="!lines.length" @click="copyOutput">⧉ {{ tt('node.copyOutput', '复制输出') }}</button>
        </template>
        <template v-else>
          <button class="btn" type="button" :disabled="!runnable()" @click="addTab">+ {{ tt('node.newSession', '新建会话') }}</button>
          <button v-if="current && !current.connected && runnable()" class="btn" type="button" @click="reconnect">⟳ {{ tt('node.reconnect', '重新连接') }}</button>
          <button class="btn" type="button" @click="download">⬇ {{ tt('node.download', '下载输出') }}</button>
          <button class="btn" type="button" @click="styleVisible = !styleVisible">🎨 {{ tt('node.style', '样式') }}</button>
          <button class="btn" type="button" :title="tt('node.rawHint', '直接发送按键到容器 TTY')" @click="toggleRaw">{{ rawMode ? '⌨ ' + tt('node.rawOn', '原始按键') : tt('node.rawOff', '整行发送') }}</button>
          <button class="btn" type="button" :disabled="!runnable()" @click="uploadInput?.click()">⬆ {{ tt('node.upload', '上传') }}</button>
          <button class="btn" type="button" @click="openFilePanel">🗂 {{ tt('node.files', '文件') }}</button>
          <button class="btn" type="button" @click="transfersVisible = !transfersVisible">⇅ {{ tt('node.transfers', '传输') }}<template v-if="transfers.length"> ({{ transfers.length }})</template></button>
        </template>
        <button class="link" type="button" @click="clear">{{ tt('node.clear', '清屏') }}</button>
        <button class="link" type="button" :title="tt('node.searchHint', 'Ctrl+F 搜索输出 / Ctrl+R 搜索历史')" @click="openSearch">🔍</button>
      </div>

      <div v-if="mode === 'term' && styleVisible" class="style-bar">
        <select class="select" :value="style.id" @change="applyPreset(presets.find((p) => p.id === ($event.target as HTMLSelectElement).value) as Theme)">
          <option v-for="p in presets" :key="p.id" :value="p.id">{{ p.name }}</option>
        </select>
        <label>{{ tt('node.bg', '背景') }}<input v-model="style.bg" type="color" @change="persistStyle" /></label>
        <label>{{ tt('node.fg', '文字') }}<input v-model="style.fg" type="color" @change="persistStyle" /></label>
        <label>{{ tt('node.fontSize', '字号') }}<input v-model.number="style.fontSize" type="number" min="10" max="20" @change="persistStyle" /></label>
        <label class="chk"><input type="checkbox" :checked="wrap" @change="toggleWrap" />{{ tt('node.wrap', '自动换行') }}</label>
        <label class="chk"><input type="checkbox" :checked="autoCopy" @change="toggleAutoCopy" />{{ tt('node.autoCopy', '选中复制') }}</label>
      </div>

      <div v-if="searchVisible" class="search-bar">
        <input v-model="searchQuery" :placeholder="tt('node.searchPlaceholder', '查找输出…')" @keydown.enter.prevent="nextMatch($event.shiftKey)" @keydown.esc="closeSearch" />
        <span class="search-count">{{ matchCount ? searchIndex + 1 : 0 }}/{{ matchCount }}</span>
        <button class="btn" type="button" @click="nextMatch(true)">↑</button>
        <button class="btn" type="button" @click="nextMatch(false)">↓</button>
        <button class="link" type="button" @click="closeSearch">×</button>
      </div>

      <div v-if="mode === 'term'" class="tabbar">
        <span v-for="(t, i) in tabs" :key="t.id" class="term-tab" :class="{ 'is-active': i === activeTab }" @click="activeTab = i">
          <input v-if="editingTab === i" class="term-rename" v-model="editTitle" @keydown.enter="saveRename(i)" @keydown.esc="editingTab = null" @blur="saveRename(i)" />
          <span v-else class="term-tab__name" :title="tt('node.renameHint', '双击重命名')" @dblclick.stop="startRename(i)">{{ t.title }}</span>
          <i :class="t.connected ? 'dot on' : 'dot'" /> <button type="button" @click.stop="closeTab(i)">×</button>
        </span>
      </div>

      <div class="console__outwrap">
        <div v-if="mode === 'cmd'" ref="outEl" class="console__out console__out--cmd" tabindex="0" @scroll="onScroll">
          <div v-for="(l, i) in cmdDisplay" :key="i" class="out-line">
            <span v-if="showLineNo" class="out-ln">{{ i + 1 }}</span>
            <span class="out-tx"><template v-for="(sg, j) in segments(l)" :key="j"><mark v-if="sg.hit" class="hl">{{ sg.t }}</mark><template v-else>{{ sg.t }}</template></template></span>
          </div>
        </div>
        <pre v-else ref="outEl" class="console__out" :class="{ 'console__out--nowrap': !wrap }" tabindex="0" :style="{ background: style.bg, color: style.fg, fontSize: style.fontSize + 'px' }" @scroll="onScroll" @mouseup="onOutMouseUp" v-html="termHtml" />
        <button v-if="!autoScroll" class="console__jump" type="button" @click="goBottom">↓ {{ tt('node.backToBottom', '回到底部') }}<template v-if="unseen"> ({{ unseen }})</template></button>
      </div>

      <div v-if="mode === 'term' && transfersVisible && transfers.length" class="transfers">
        <div class="transfers__head"><span>{{ tt('node.transfers', '传输') }}</span><button class="link" type="button" @click="clearDone">{{ tt('node.clearDone', '清除已完成') }}</button></div>
        <div v-for="tr in transfers" :key="tr.id" class="transfers__item">
          <span class="transfers__name">{{ tr.dir === 'upload' ? '⬆' : '⬇' }} {{ tr.name }}</span>
          <span class="transfers__bar"><i :style="{ width: (tr.size ? Math.min(100, tr.received / tr.size * 100) : 0) + '%' }" :class="{ err: tr.status === 'error', ok: tr.status === 'done' }" /></span>
          <span class="transfers__pct">{{ tr.status === 'done' ? '✓' : tr.status === 'error' ? '✕' : (tr.size ? Math.round(tr.received / tr.size * 100) + '%' : '…') }}</span>
          <button v-if="tr.status === 'error'" class="link" type="button" :title="tt('node.retry', '重试')" @click="retryTransfer(tr)">↻</button>
        </div>
      </div>

      <div v-if="mode === 'term' && filePanelVisible" class="file-panel">
        <div class="file-panel__path">
          <button class="link" type="button" @click="parentPath">..</button>
          <input v-model="filePath" class="control" @keydown.enter="listPath(filePath)" />
          <input v-model="uploadDir" class="control file-panel__dir" :title="tt('node.uploadDir', '上传目录')" />
          <button class="btn" type="button" :disabled="!runnable()" @click="uploadInput?.click()">{{ tt('node.uploadHere', '上传到此处') }}</button>
        </div>
        <p v-if="fileError" class="bad">{{ fileError }}</p>
        <div class="file-panel__list">
          <div v-for="en in fileEntries" :key="en.name" class="file-panel__row" @click="openEntry(en.name, en.dir)">
            <span>{{ en.dir ? '📁' : '📄' }}</span><span class="file-panel__nm">{{ en.name }}</span>
            <span v-if="!en.dir" class="muted">{{ formatSize(en.size) }}</span>
            <button v-if="!en.dir" class="link" type="button" @click.stop="downloadFile(`${filePath.replace(/\/+$/, '')}/${en.name}`)">⬇</button>
          </div>
          <p v-if="!fileEntries.length && !fileError" class="muted">—</p>
        </div>
      </div>

      <div v-if="mode === 'cmd' && histSearchVisible" class="hist-search">
        <div class="hist-search__title">{{ tt('node.histSearch', '历史搜索') }} (Ctrl+R)</div>
        <div v-for="(h, i) in histResults" :key="i" class="hist-search__item" :class="{ active: i === histIndex }" @click="pickHistory(i)">{{ h }}</div>
        <div v-if="!histResults.length" class="hist-search__empty">{{ tt('node.noMatch', '无匹配') }}</div>
      </div>

      <div v-if="mode === 'cmd'" class="console__input">
        <span class="prompt">$</span>
        <input v-model="input" :disabled="running || !runnable()" :placeholder="tt('node.cmdPlaceholder', '输入命令，↑/↓ 历史，Ctrl+R 搜索')" @keydown="onKey" />
        <button class="btn btn--primary" type="button" :disabled="running || !runnable()" @click="run()">{{ tt('node.run', '执行') }}</button>
      </div>
      <div v-else class="console__input">
        <span class="prompt" :style="{ color: style.fg }">$</span>
        <input v-if="rawMode" class="term-raw" :disabled="!current?.connected" @keydown="onRawKey" @input="onRawInput"
          @compositionstart="composing = true" @compositionend="onCompositionEnd" />
        <input v-else v-model="termInput" :disabled="!current?.connected" @keydown.enter="sendTerm" />
      </div>
    </div>

    <ConfirmDialog v-model:visible="confirmCloseVisible" :title="tt('node.closeSession', '关闭会话')"
      :message="tt('node.closeSessionMsg', '会话仍在运行，确定关闭该终端会话？')" :danger="true"
      @confirm="pendingClose !== null && doClose(pendingClose)" @cancel="pendingClose = null" />
  </FloatingPanel>
</template>

<style scoped>
.console { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.console__warn { margin: 0; padding: var(--space-2) var(--space-3); color: var(--color-warning, #d97706); font-size: var(--fs-small); }
.console__toolbar { display: flex; gap: 6px; flex-wrap: wrap; align-items: center; padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); }
.style-bar { display: flex; gap: var(--space-3); align-items: center; flex-wrap: wrap; padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); font-size: var(--fs-small); }
.style-bar label { display: inline-flex; align-items: center; gap: 4px; color: var(--text-secondary); }
.select { height: 28px; border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: inherit; }
.tab { border: 1px solid var(--border); background: none; padding: 2px 10px; border-radius: 999px; cursor: pointer; color: var(--text-secondary); font-size: var(--fs-small); }
.tab.is-active { color: var(--color-primary); border-color: var(--color-primary); }
.chip { padding: 2px 8px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); cursor: pointer; }
.chip:hover { border-color: var(--color-primary); color: var(--color-primary); }
.search-bar { display: flex; align-items: center; gap: 6px; padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); }
.search-bar input { flex: 1; height: 28px; padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.search-count { font-size: var(--fs-small); color: var(--text-secondary); min-width: 3ch; text-align: center; }
.tabbar { display: flex; gap: 4px; padding: 4px var(--space-3) 0; border-bottom: 1px solid var(--border); overflow-x: auto; }
.term-tab { display: inline-flex; align-items: center; gap: 6px; padding: 2px 8px; border: 1px solid var(--border); border-bottom: none; border-radius: 6px 6px 0 0; font-size: var(--fs-small); cursor: pointer; white-space: nowrap; }
.term-tab.is-active { background: var(--bg-elevated, var(--bg-surface)); border-color: var(--color-primary); }
.term-tab button { border: none; background: none; cursor: pointer; color: var(--text-secondary); }
.term-rename { width: 8ch; height: 20px; padding: 0 4px; border: 1px solid var(--color-primary); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); font-size: var(--fs-small); }
.dot { width: 7px; height: 7px; border-radius: 50%; background: var(--text-secondary); display: inline-block; }
.dot.on { background: var(--color-success); }
.console__outwrap { position: relative; flex: 1; min-height: 0; display: flex; flex-direction: column; }
.console__out { flex: 1; min-height: 0; margin: 0; overflow: auto; padding: var(--space-2) var(--space-3); background: #0d1117; color: #c9d1d9; font-family: var(--font-mono, monospace); font-size: 13px; white-space: pre-wrap; outline: none; }
.console__out--cmd { white-space: normal; }
.out-line { display: flex; gap: var(--space-2); }
.out-ln { flex: none; width: 3ch; text-align: right; color: #6e7681; user-select: none; }
.out-tx { flex: 1; white-space: pre-wrap; word-break: break-all; }
:deep(mark.hl) { background: #f0c000; color: #111; }
.console__jump { position: absolute; right: var(--space-3); bottom: var(--space-3); padding: 4px 10px; border: 1px solid var(--color-primary); border-radius: 999px; background: var(--bg-surface); color: var(--color-primary); font-size: var(--fs-small); cursor: pointer; box-shadow: 0 4px 12px rgba(0,0,0,0.25); }
.hist-search { max-height: 160px; overflow: auto; border-top: 1px solid var(--border); background: var(--bg-elevated, var(--bg-surface)); }
.hist-search__title { padding: 4px var(--space-3); font-size: var(--fs-small); color: var(--text-secondary); }
.hist-search__item { padding: 2px var(--space-3); font-family: var(--font-mono, monospace); font-size: var(--fs-small); cursor: pointer; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.hist-search__item.active { background: var(--color-primary); color: var(--color-text-inverse); }
.hist-search__empty { padding: 4px var(--space-3); color: var(--text-tertiary); font-size: var(--fs-small); }
.console__input { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-2) var(--space-3); border-top: 1px solid var(--border); }
.console__input input { flex: 1; height: var(--control-height); padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); font-family: var(--font-mono, monospace); }
.prompt { color: var(--text-secondary); font-family: var(--font-mono, monospace); }
.console-dock { position: fixed; right: 20px; bottom: 20px; z-index: 1199; display: inline-flex; align-items: center; gap: 6px; padding: 6px 12px; border: 1px solid var(--color-primary); border-radius: 999px; background: var(--bg-surface); color: var(--color-primary); cursor: pointer; box-shadow: 0 6px 18px rgba(0,0,0,0.25); font-size: var(--fs-small); }
.console__out--nowrap { white-space: pre; overflow-x: auto; }
.drop-hint { position: absolute; inset: 0; z-index: 5; display: flex; align-items: center; justify-content: center; background: rgba(0,0,0,0.45); color: #fff; font-size: var(--fs-h4); pointer-events: none; }
.chk { display: inline-flex; align-items: center; gap: 4px; }
.transfers { max-height: 120px; overflow: auto; border-top: 1px solid var(--border); padding: var(--space-1) var(--space-3); font-size: var(--fs-small); }
.transfers__head { display: flex; justify-content: space-between; color: var(--text-secondary); }
.transfers__item { display: flex; align-items: center; gap: var(--space-2); }
.transfers__name { flex: 1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.transfers__bar { flex: 1; height: 6px; background: var(--bg-subtle, var(--border)); border-radius: 999px; overflow: hidden; }
.transfers__bar i { display: block; height: 100%; background: var(--color-primary); }
.transfers__bar i.ok { background: var(--color-success); }
.transfers__bar i.err { background: var(--color-danger); }
.transfers__pct { width: 40px; text-align: right; color: var(--text-secondary); }
.file-panel { border-top: 1px solid var(--border); padding: var(--space-2) var(--space-3); font-size: var(--fs-small); }
.file-panel__path { display: flex; gap: var(--space-2); align-items: center; }
.file-panel__path .control { height: 28px; padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.file-panel__path input { flex: 1; }
.file-panel__dir { max-width: 160px; }
.file-panel__list { max-height: 160px; overflow: auto; margin-top: var(--space-1); }
.file-panel__row { display: flex; gap: var(--space-2); align-items: center; padding: 2px 0; cursor: pointer; }
.file-panel__row:hover { background: var(--bg-hover, var(--bg-subtle)); }
.file-panel__nm { flex: 1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.console-dock__count { display: inline-block; min-width: 16px; text-align: center; padding: 0 5px; border-radius: 999px; background: var(--color-primary); color: var(--color-text-inverse); font-size: 11px; }
</style>
