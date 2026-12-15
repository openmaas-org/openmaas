<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 镜像规约编辑：JSON/YAML 双格式、自研高亮、格式化/校验、引导式表单、模板库。 */
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import {
  createImageSpec, updateImageSpec, validateImageSpec, convertImageSpec, formatImageSpec,
  listSpecTemplates, diffImageSpecs, getReferenceCatalog, type ImageSpecDetail, type SpecValidation, type SpecTemplate, type ReferenceItem
} from '@/api/images'
import { ConfirmDialog, FloatingPanel, FormSection } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'
import { useDraftFields } from '@/composables/useDraftForm'
import { specAssist, createConversation, streamSpecChat } from '@/api/assistant'

const props = defineProps<{ visible: boolean; spec?: ImageSpecDetail | null }>()
const emit = defineEmits<{ (e: 'close'): void; (e: 'saved'): void }>()

const toast = useToast()
const mode = ref<'json' | 'yaml'>('json')
const text = ref('')
const result = ref<SpecValidation | null>(null)
const saving = ref(false)
const busy = ref(false)
const templates = ref<SpecTemplate[]>([])
const templateId = ref('')
const assistReq = ref('')
const assisting = ref('')
const assistNote = ref('')
const refCatalog = ref<ReferenceItem[]>([])
const baseImagePick = ref('')
const chatVisible = ref(false)
const chatId = ref('')
const chatMsgs = ref<Array<{ role: string; content: string }>>([])
const chatInput = ref('')
const chatStreaming = ref(false)
const diffPreview = ref<{ proposed: string; entries: Array<{ path: string; left?: string; right?: string; kind: string }> } | null>(null)
const model = ref<Record<string, any> | null>(null)
const draftEnabled = computed(() => !props.spec)
const draft = useDraftFields('spec-editor', { text, mode }, draftEnabled)

// ---------- 窗体 / 样式 / 编辑器选项 ----------
const minimized = ref(false)
const dirtyConfirmVisible = ref(false)
const initialText = ref('')
const taEl = ref<HTMLTextAreaElement | null>(null)
const hlEl = ref<HTMLElement | null>(null)
const gutterEl = ref<HTMLElement | null>(null)

interface EditorStyle {
  id: string; name: string; bg: string; fg: string; font: string; fontSize: number
  key: string; str: string; num: string; bool: string; punct: string; cmt: string
  field: string; enum: string; hash: string
}
const MONO = "ui-monospace, 'JetBrains Mono', 'Fira Code', Menlo, Consolas, monospace"
const specPresets: EditorStyle[] = [
  { id: 'midnight', name: tt('imageSpec.theme.midnight', '午夜蓝'), bg: '#0d1117', fg: '#c9d1d9', font: MONO, fontSize: 13,
    key: '#79c0ff', str: '#a5d6ff', num: '#f2cc60', bool: '#ff7b72', punct: '#8b949e', cmt: '#8b949e', field: '#7ee787', enum: '#d2a8ff', hash: '#ffa657' },
  { id: 'matrix', name: tt('imageSpec.theme.matrix', '墨绿'), bg: '#0b1f16', fg: '#c7f0d8', font: MONO, fontSize: 13,
    key: '#7ee787', str: '#c7f0d8', num: '#ffd479', bool: '#ff9e9e', punct: '#5f8f74', cmt: '#5f8f74', field: '#8ff0b5', enum: '#b5f0d0', hash: '#ffe08a' },
  { id: 'solar', name: 'Solarized', bg: '#002b36', fg: '#93a1a1', font: MONO, fontSize: 13,
    key: '#268bd2', str: '#2aa198', num: '#d33682', bool: '#cb4b16', punct: '#586e75', cmt: '#586e75', field: '#b58900', enum: '#6c71c4', hash: '#859900' },
  { id: 'light', name: tt('imageSpec.theme.light', '浅色'), bg: '#f6f8fa', fg: '#24292f', font: MONO, fontSize: 13,
    key: '#0550ae', str: '#0a3069', num: '#953800', bool: '#cf222e', punct: '#57606a', cmt: '#6e7781', field: '#116329', enum: '#8250df', hash: '#953800' },
  { id: 'contrast', name: tt('imageSpec.theme.contrast', '高对比'), bg: '#000000', fg: '#ffffff', font: MONO, fontSize: 14,
    key: '#7ab8ff', str: '#c8e1ff', num: '#ffd166', bool: '#ff6b6b', punct: '#b0b0b0', cmt: '#9a9a9a', field: '#5eff9e', enum: '#d7a9ff', hash: '#ffb454' }
]
const editorVars = computed(() => ({
  background: style.value.bg,
  '--tk-key': style.value.key, '--tk-str': style.value.str, '--tk-num': style.value.num,
  '--tk-bool': style.value.bool, '--tk-punct': style.value.punct, '--tk-cmt': style.value.cmt,
  '--tk-field': style.value.field, '--tk-enum': style.value.enum, '--tk-hash': style.value.hash
}))
const style = ref<EditorStyle>({ ...specPresets[0] })
const styleBarVisible = ref(false)
function loadEditorStyle(): void { try { const s = localStorage.getItem('maas.spec.editor.style'); if (s) style.value = { ...style.value, ...JSON.parse(s) } } catch { /* ignore */ } }
function persistStyle(): void { try { localStorage.setItem('maas.spec.editor.style', JSON.stringify(style.value)) } catch { /* ignore */ } }
function applyPreset(p: EditorStyle): void { style.value = { ...p }; persistStyle() }
loadEditorStyle()

const wrap = ref(localStorage.getItem('maas.spec.editor.wrap') === '1')
const showLineNo = ref(localStorage.getItem('maas.spec.editor.lineno') !== '0')
const tabSize = ref(Number(localStorage.getItem('maas.spec.editor.tab') || 2))
const effLineNo = computed(() => showLineNo.value && !wrap.value)
function toggleWrap(): void { wrap.value = !wrap.value; try { localStorage.setItem('maas.spec.editor.wrap', wrap.value ? '1' : '0') } catch { /* ignore */ } syncScroll() }
function toggleLineNo(): void { showLineNo.value = !showLineNo.value; try { localStorage.setItem('maas.spec.editor.lineno', showLineNo.value ? '1' : '0') } catch { /* ignore */ } }
function setTabSize(): void { try { localStorage.setItem('maas.spec.editor.tab', String(tabSize.value)) } catch { /* ignore */ } }

const findVisible = ref(false)
const findQuery = ref('')
const findInput = ref<HTMLInputElement | null>(null)
const findTotal = computed(() => {
  const q = findQuery.value.toLowerCase()
  if (!q) return 0
  const t = text.value.toLowerCase()
  let n = 0; let i = 0
  while (true) { const p = t.indexOf(q, i); if (p < 0) break; n++; i = p + q.length }
  return n
})
function openFind(): void { findVisible.value = true; void nextTick(() => findInput.value?.focus()) }
function closeFind(): void { findVisible.value = false; findQuery.value = '' }
function lineOfIndex(i: number): number { return text.value.slice(0, i).split('\n').length - 1 }
function scrollToLine(line: number): void {
  const ta = taEl.value; if (!ta) return
  const lineHeight = style.value.fontSize + 5
  ta.scrollTop = Math.max(0, line * lineHeight - ta.clientHeight / 3)
}
function findNext(): void {
  const ta = taEl.value
  if (!ta || !findQuery.value) return
  const q = findQuery.value.toLowerCase(); const low = text.value.toLowerCase()
  let idx = low.indexOf(q, ta.selectionEnd || 0)
  if (idx < 0) idx = low.indexOf(q, 0)
  if (idx < 0) return
  ta.focus(); ta.setSelectionRange(idx, idx + q.length)
  scrollToLine(lineOfIndex(idx)); onEditorScroll()
}
function insertTab(): void {
  const ta = taEl.value; if (!ta) return
  const s = ta.selectionStart; const e = ta.selectionEnd
  const sp = ' '.repeat(tabSize.value)
  text.value = text.value.slice(0, s) + sp + text.value.slice(e)
  void nextTick(() => { ta.selectionStart = ta.selectionEnd = s + sp.length })
}
function onEditorScroll(): void {
  const ta = taEl.value; if (!ta) return
  if (hlEl.value) { hlEl.value.scrollTop = ta.scrollTop; hlEl.value.scrollLeft = ta.scrollLeft }
  if (gutterEl.value) { gutterEl.value.scrollTop = ta.scrollTop }
  activeLineTop.value = currentLine.value * activeLineHeight.value - ta.scrollTop
}
function syncScroll(): void { void nextTick(onEditorScroll) }
watch(text, syncScroll)
watch(mode, syncScroll)

const dirty = computed(() => text.value !== initialText.value)
function requestClose(): void { if (dirty.value) dirtyConfirmVisible.value = true; else emit('close') }
function confirmClose(): void { dirtyConfirmVisible.value = false; emit('close') }
function jumpToError(msg: string): void {
  const ta = taEl.value; if (!ta) return
  const cands = msg.match(/[A-Za-z_][A-Za-z0-9_.]{2,}/g) || []
  for (const c of cands) {
    const i = text.value.indexOf(c)
    if (i >= 0) { ta.focus(); ta.setSelectionRange(i, i + c.length); scrollToLine(lineOfIndex(i)); onEditorScroll(); return }
  }
}

const baseImageOptions = computed(() => refCatalog.value.filter((x) => x.kind === 'base' || x.kind === 'engine'))

async function loadReferenceCatalog(): Promise<void> {
  try { refCatalog.value = await getReferenceCatalog() } catch { refCatalog.value = [] }
}

function onPickBaseImage(): void {
  const item = refCatalog.value.find((x) => x.ref === baseImagePick.value)
  if (!item || !model.value) return
  model.value.spec = model.value.spec || {}
  model.value.spec.baseImage = item.ref
  model.value.spec.baseImageOrigin = 'local'
  delete model.value.spec.baseImageRegistry
  if (item.digest && item.digest.startsWith('sha256:')) model.value.spec.baseImageDigest = item.digest
  if (item.platforms?.length) model.value.spec.platforms = [...item.platforms]
  if (item.vendor) model.value.spec.vendor = item.vendor
  if (item.accelerator) model.value.spec.accelerator = item.accelerator
  void applyModel()
}

const SAMPLE = `{
  "apiVersion": "image.maas.io/v1",
  "kind": "ImageSpec",
  "metadata": { "name": "my-runtime" },
  "spec": {
    "baseImage": "public/base:ubuntu24.04-amd64-rocm",
    "platforms": ["linux/amd64"],
    "build": { "mode": "structured", "systemPackages": ["curl"] }
  }
}`

watch(() => props.visible, (open) => {
  if (open) {
    text.value = prettyJson(props.spec?.specJson) || SAMPLE
    mode.value = 'json'
    result.value = null
    templateId.value = ''
    assistNote.value = ''
    chatVisible.value = false
    diffPreview.value = null
    minimized.value = false
    if (!props.spec) draft.restore()
    initialText.value = text.value
    void parseToModel()
    void loadTemplates()
    void loadReferenceCatalog()
  }
})

function prettyJson(s?: string): string {
  if (!s) return ''
  try { return JSON.stringify(JSON.parse(s), null, 2) } catch { return s }
}

async function loadTemplates(): Promise<void> {
  try { templates.value = await listSpecTemplates() } catch { templates.value = [] }
}

const lines = computed(() => text.value.split('\n'))
const hlSource = ref(text.value)
let hlTimer: ReturnType<typeof setTimeout> | null = null
watch(text, (v) => {
  if (hlTimer) clearTimeout(hlTimer)
  hlTimer = setTimeout(() => { hlSource.value = v }, 100)
})
const hlDegraded = computed(() => hlSource.value.length > 500_000)
const highlighted = computed(() => {
  if (hlDegraded.value) return esc(hlSource.value)
  return mode.value === 'json' ? highlightJson(hlSource.value) : highlightYaml(hlSource.value)
})

const esc = (s: string): string => s.replace(/[&<>]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;' }[c] as string))

const KNOWN_FIELDS = new Set(['apiVersion', 'kind', 'metadata', 'name', 'description', 'labels', 'spec',
  'baseImage', 'baseImageDigest', 'baseImageOrigin', 'baseImageRegistry', 'platforms', 'vendor', 'accelerator', 'build', 'mode', 'systemPackages',
  'python', 'version', 'packageManager', 'channels', 'indexUrl', 'requirements', 'frameworks', 'source',
  'installOptions', 'method', 'pip', 'hashes', 'files', 'dest', 'content', 'env', 'entrypoint', 'cmd',
  'dockerfile', 'inline', 'path', 'buildArgs', 'postBuild', 'command', 'shell', 'healthcheck', 'test',
  'interval', 'timeout', 'retries', 'startPeriod', 'output', 'namespace', 'repository', 'tag', 'security',
  'rootless', 'network', 'egressAllow', 'resources', 'cpu', 'memoryMib', 'diskMib', 'timeoutSeconds', 'tags', 'license'])
const ENUM_VALUES = new Set(['structured', 'dockerfile', 'pip', 'conda', 'nvidia', 'amd', 'intel', 'cpu',
  'cuda', 'rocm', 'none', 'mirror', 'rebuild', 'self-built', 'CMD', 'CMD-SHELL', 'NONE', 'proxy', 'egress-list'])
const DIGEST_RE = /^sha256:[a-f0-9]{64}$/
function valueClass(v: string): string {
  if (ENUM_VALUES.has(v)) return 'tk-enum'
  if (DIGEST_RE.test(v)) return 'tk-hash'
  return 'tk-str'
}
function punct(s: string): string { return s.replace(/([{}\[\]:,])/g, '<span class="tk-punct">$1</span>') }

function highlightJson(src: string): string {
  let out = ''
  let i = 0
  const re = /("(?:\\.|[^"\\])*"\s*:)|("(?:\\.|[^"\\])*")|(\b-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?\b)|(\btrue\b|\bfalse\b|\bnull\b)/g
  let m: RegExpExecArray | null
  while ((m = re.exec(src)) !== null) {
    out += punct(esc(src.slice(i, m.index)))
    if (m[1]) {
      const key = m[1].replace(/^"/, '').replace(/"\s*:$/, '').trim()
      out += `<span class="${KNOWN_FIELDS.has(key) ? 'tk-field' : 'tk-key'}">${esc(m[1])}</span>`
    } else if (m[2]) {
      out += `<span class="${valueClass(m[2].slice(1, -1))}">${esc(m[2])}</span>`
    } else if (m[3]) {
      out += `<span class="tk-num">${esc(m[3])}</span>`
    } else {
      out += `<span class="tk-bool">${esc(m[4])}</span>`
    }
    i = m.index + m[0].length
  }
  out += punct(esc(src.slice(i)))
  return out
}

function yamlValue(s: string): string {
  if (!s) return esc(s)
  const lead = s.slice(0, s.length - s.trimStart().length)
  const t = s.trim()
  if (/^-?\d+(\.\d+)?$/.test(t)) return esc(lead) + `<span class="tk-num">${esc(t)}</span>`
  if (/^(true|false|null|~)$/.test(t)) return esc(lead) + `<span class="tk-bool">${esc(t)}</span>`
  return esc(lead) + `<span class="${valueClass(t.replace(/^["']|["']$/g, ''))}">${esc(t)}</span>`
}

function highlightYaml(src: string): string {
  return src.split('\n').map((line) => {
    if (/^\s*---\s*$/.test(line)) return `<span class="tk-punct">${esc(line)}</span>`
    const comment = line.indexOf('#')
    let body = line
    let tail = ''
    if (comment >= 0) { body = line.slice(0, comment); tail = `<span class="tk-cmt">${esc(line.slice(comment))}</span>` }
    const dm = /^(\s*)(-\s+)(.*)$/.exec(body)
    if (dm) {
      const km = /^([A-Za-z0-9_.-]+):(.*)$/.exec(dm[3])
      const head = esc(dm[1]) + `<span class="tk-punct">${esc(dm[2])}</span>`
      if (km) return head + `<span class="${KNOWN_FIELDS.has(km[1]) ? 'tk-field' : 'tk-key'}">${esc(km[1])}</span>:${yamlValue(km[2])}` + tail
      return head + yamlValue(dm[3]) + tail
    }
    const km = /^(\s*)([A-Za-z0-9_.-]+):(.*)$/.exec(body)
    if (km) return esc(km[1]) + `<span class="${KNOWN_FIELDS.has(km[2]) ? 'tk-field' : 'tk-key'}">${esc(km[2])}</span>:${yamlValue(km[3])}` + tail
    return yamlValue(body) + tail
  }).join('\n')
}

/** 规范化嵌套对象，避免引导表单访问 undefined。 */
function normalizeModel(): void {
  const m = model.value
  if (!m || typeof m !== 'object') return
  m.metadata = m.metadata || {}
  m.spec = m.spec || {}
  m.spec.build = m.spec.build || { mode: 'structured' }
  m.spec.build.python = m.spec.build.python || { version: '', packageManager: 'pip' }
}

const currentLine = ref(0)
const activeLineTop = ref(0)
const activeLineHeight = computed(() => style.value.fontSize + 5)
const gotoLineNo = ref<number | null>(null)
const gotoInput = ref<HTMLInputElement | null>(null)

function updateActiveLine(): void {
  const ta = taEl.value; if (!ta) return
  currentLine.value = lineOfIndex(ta.selectionStart || 0)
  activeLineTop.value = currentLine.value * activeLineHeight.value - ta.scrollTop
}

const ARRAY_CONTAINERS = new Set(['frameworks', 'pip', 'files', 'postBuild'])
const CONTAINERS = new Set(['metadata', 'spec', 'build', 'python', 'frameworks', 'pip', 'files', 'postBuild', 'healthcheck', 'output', 'security', 'resources'])

function fieldPathAt(lineNo: number): string {
  const lines = text.value.split('\n')
  const m = (lines[lineNo] || '').match(/^\s*(?:-\s+)?["']?([A-Za-z0-9_]+)["']?\s*:/)
  if (!m) return ''
  const key = m[1]
  let prefix = ''
  for (let i = lineNo - 1; i >= 0; i--) {
    const cm = (lines[i] || '').match(/^\s*["']?([A-Za-z0-9_]+)["']?\s*:/)
    if (cm && CONTAINERS.has(cm[1])) {
      prefix = cm[1] === 'build' ? 'spec.build' : cm[1]
      break
    }
  }
  if (prefix && ARRAY_CONTAINERS.has(prefix)) return prefix
  return prefix ? `${prefix}.${key}` : key
}

function findGuideField(path: string): HTMLElement | null {
  if (!path) return null
  const guide = document.querySelector('.guide'); if (!guide) return null
  const els = Array.from(guide.querySelectorAll<HTMLElement>('[data-fk]'))
  let hit = els.find((e) => e.dataset.fk === path)
  if (!hit) { const seg = path.split('.').pop(); hit = els.find((e) => e.dataset.fk && e.dataset.fk.split('.').pop() === seg) }
  return hit || null
}

function locateField(): void {
  const path = fieldPathAt(currentLine.value)
  const el = findGuideField(path)
  if (!el) return
  el.scrollIntoView({ block: 'center' })
  el.classList.add('flash')
  window.setTimeout(() => el.classList.remove('flash'), 1200)
}

function onCursorMove(): void { updateActiveLine(); locateField() }

function goto(): void {
  const n = Number(gotoLineNo.value || 0)
  const ta = taEl.value
  if (!ta || n < 1 || n > lines.value.length) return
  const idx = lines.value.slice(0, n - 1).join('\n').length + (n > 1 ? 1 : 0)
  ta.focus(); ta.setSelectionRange(idx, idx)
  scrollToLine(n - 1); onEditorScroll(); updateActiveLine()
}

const parseError = ref('')
let internalUpdate = false
let parseTimer: ReturnType<typeof setTimeout> | null = null
watch(text, () => {
  if (internalUpdate) { internalUpdate = false; return }
  if (parseTimer) clearTimeout(parseTimer)
  parseTimer = setTimeout(() => { if (mode.value === 'json') void parseToModel(true) }, 300)
})

async function parseToModel(silent = false): Promise<void> {
  if (!text.value.trim()) { model.value = null; parseError.value = ''; return }
  try {
    let m: Record<string, unknown>
    if (mode.value === 'json') {
      m = JSON.parse(text.value)
    } else {
      const r = await convertImageSpec(text.value, 'json')
      if (!r.json) throw new Error(tt('imageSpec.convertFailed', '转换失败'))
      m = JSON.parse(r.json)
    }
    model.value = m
    normalizeModel()
    parseError.value = ''
  } catch (e) {
    parseError.value = (e as Error).message
    if (!silent) { /* 保留最后一次有效对象 */ }
  }
}

async function switchMode(next: 'json' | 'yaml'): Promise<void> {
  if (next === mode.value) return
  busy.value = true
  try {
    const r = await convertImageSpec(text.value, next)
    result.value = { valid: r.valid, errors: r.errors ?? [], warnings: r.warnings ?? [] }
    if ((next === 'yaml' && r.yaml) || (next === 'json' && r.json)) {
      text.value = (next === 'yaml' ? r.yaml : r.json) as string
      mode.value = next
    } else {
      toast.error(tt('images.specConvertFail', '转换失败，请先修复语法'))
    }
  } finally { busy.value = false }
}

async function onFormat(): Promise<void> {
  busy.value = true
  try {
    const r = await formatImageSpec(text.value, mode.value)
    text.value = r.text
    await parseToModel()
  } catch (e) { toast.error((e as Error).message) } finally { busy.value = false }
}

async function onValidate(): Promise<void> {
  busy.value = true
  try {
    result.value = await validateImageSpec(text.value)
    await parseToModel()
  } catch (e) { toast.error((e as Error).message) } finally { busy.value = false }
}

async function applyModel(): Promise<void> {
  if (!model.value) return
  const json = JSON.stringify(model.value, null, 2)
  internalUpdate = true
  if (mode.value === 'yaml') {
    try {
      const r = await convertImageSpec(json, 'yaml')
      text.value = r.yaml || json
      return
    } catch { /* fall back to json */ }
  }
  text.value = json
}

async function onTemplateChange(): Promise<void> {
  const t = templates.value.find((x) => x.id === templateId.value)
  if (!t) return
  mode.value = 'json'
  text.value = prettyJson(t.specJson)
  result.value = null
  await parseToModel()
}

async function onAssist(action: 'generate' | 'fix' | 'explain'): Promise<void> {
  assisting.value = action
  assistNote.value = ''
  try {
    const r = await specAssist({
      action,
      requirement: assistReq.value.trim() || undefined,
      spec: action === 'generate' ? undefined : text.value,
      errors: result.value?.errors
    })
    if (action === 'explain') {
      assistNote.value = r.text
    } else {
      mode.value = 'json'
      text.value = r.text
      await parseToModel()
      result.value = await validateImageSpec(text.value)
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally { assisting.value = '' }
}

function extractJson(s: string): string | null {
  const t = s.trim()
  const fence = /```(?:json)?\s*([\s\S]*?)```/i.exec(t)
  const body = fence ? fence[1] : t
  const i = body.indexOf('{'); const j = body.lastIndexOf('}')
  if (i < 0 || j <= i) return null
  const cand = body.slice(i, j + 1)
  try { JSON.parse(cand); return cand } catch { return null }
}

async function openChat(): Promise<void> {
  chatVisible.value = true
  if (!chatId.value) {
    try { const c = await createConversation({ title: tt('imageSpec.chatTitle', '镜像规约编辑') }); chatId.value = c.id } catch { /* ignore */ }
  }
}

async function sendChat(): Promise<void> {
  const msg = chatInput.value.trim()
  if (!msg || chatStreaming.value || !chatId.value) return
  chatInput.value = ''
  chatMsgs.value.push({ role: 'user', content: msg })
  chatMsgs.value.push({ role: 'assistant', content: '' })
  const ap = chatMsgs.value[chatMsgs.value.length - 1]
  chatStreaming.value = true
  try {
    await streamSpecChat({ conversationId: chatId.value, message: msg, spec: text.value }, {
      onDelta: (d) => { ap.content += d },
      onDone: async () => {
        const json = extractJson(ap.content)
        if (!json) { toast.error(tt('images.specChatNoJson', '未解析到规约 JSON，请调整描述')); return }
        const proposed = JSON.stringify(JSON.parse(json), null, 2)
        try {
          const entries = await diffImageSpecs(text.value, proposed)
          diffPreview.value = { proposed, entries }
        } catch {
          diffPreview.value = { proposed, entries: [] }
        }
      },
      onError: (e) => toast.error(e.message)
    })
  } catch (e) {
    toast.error((e as Error).message)
  } finally { chatStreaming.value = false }
}

async function applyDiff(): Promise<void> {
  if (!diffPreview.value) return
  mode.value = 'json'
  text.value = diffPreview.value.proposed
  diffPreview.value = null
  await parseToModel()
  try { result.value = await validateImageSpec(text.value) } catch { /* ignore */ }
}

async function onSave(): Promise<void> {
  saving.value = true
  try {
    if (props.spec) await updateImageSpec(props.spec.id, text.value)
    else await createImageSpec(text.value)
    draft.clear()
    initialText.value = text.value
    toast.success(tt('images.saved', '已保存'))
    emit('saved')
  } catch (e) {
    toast.error((e as Error).message)
  } finally { saving.value = false }
}

/* ---------- 引导式表单辅助 ---------- */
const envText = computed({
  get: () => Object.entries(model.value?.spec?.build?.env || {}).map(([k, v]) => `${k}=${v}`).join('\n'),
  set: (v: string) => {
    if (!model.value) return
    const env: Record<string, string> = {}
    v.split('\n').filter((l) => l.trim()).forEach((l) => { const i = l.indexOf('='); if (i > 0) env[l.slice(0, i).trim()] = l.slice(i + 1) })
    model.value.spec.build = model.value.spec.build || {}
    model.value.spec.build.env = env
    void applyModel()
  }
})
const systemPackagesText = computed({
  get: () => (model.value?.spec?.build?.systemPackages || []).join(', '),
  set: (v: string) => { if (model.value) { model.value.spec.build.systemPackages = v.split(/[,\s]+/).filter(Boolean); void applyModel() } }
})
const platformsText = computed({
  get: () => (model.value?.spec?.platforms || []).join(', '),
  set: (v: string) => { if (model.value) { model.value.spec.platforms = v.split(/[,\s]+/).filter(Boolean); void applyModel() } }
})
const labelsText = computed({
  get: () => Object.entries(model.value?.metadata?.labels || {}).map(([k, v]) => `${k}=${v}`).join('\n'),
  set: (v: string) => {
    if (!model.value) return
    model.value.metadata.labels = {}
    v.split('\n').filter((l) => l.trim()).forEach((l) => { const i = l.indexOf('='); if (i > 0) model.value!.metadata.labels[l.slice(0, i).trim()] = l.slice(i + 1) })
    void applyModel()
  }
})
const buildArgsText = computed({
  get: () => Object.entries(model.value?.spec?.build?.buildArgs || {}).map(([k, v]) => `${k}=${v}`).join('\n'),
  set: (v: string) => {
    const b = ensureBuild(); if (!b) return
    b.buildArgs = {}
    v.split('\n').filter((l) => l.trim()).forEach((l) => { const i = l.indexOf('='); if (i > 0) b.buildArgs[l.slice(0, i).trim()] = l.slice(i + 1) })
    void applyModel()
  }
})
const tagsText = computed({
  get: () => (model.value?.spec?.tags || []).join(', '),
  set: (v: string) => { if (model.value) { model.value.spec.tags = v.split(/[,\s]+/).filter(Boolean); void applyModel() } }
})
function ensureBuild(): any {
  if (!model.value) return null
  model.value.spec = model.value.spec || {}
  model.value.spec.build = model.value.spec.build || { mode: 'structured' }
  return model.value.spec.build
}
function csvGet(v?: string[]): string { return (v || []).join(', ') }
function csvSet(assign: (arr: string[]) => void, val: string): void { assign(val.split(/[,\s]+/).filter(Boolean)); void applyModel() }
function specObj(): any { return model.value?.spec }
function hc(): any { const s = specObj(); if (!s) return null; s.healthcheck = s.healthcheck || { test: [] }; return s.healthcheck }
function hcCmd(): string { const t0 = specObj()?.healthcheck?.test?.[0]; return ['CMD', 'CMD-SHELL', 'NONE'].includes(t0) ? t0 : 'CMD-SHELL' }
function hcRest(): string { return (specObj()?.healthcheck?.test || []).slice(1).join(' ') }
function setHcCmd(cmd: string): void { const h = hc(); if (h) { h.test = [cmd, ...hcRest().split(/\s+/).filter(Boolean)]; void applyModel() } }
function setHcRest(v: string): void { const h = hc(); if (h) { h.test = [hcCmd(), ...v.split(/\s+/).filter(Boolean)]; void applyModel() } }
// 内置候选项
const pythonVersions = ['3.9', '3.10', '3.11', '3.12', '3.13']
const frameworkNames = ['torch', 'torchvision', 'torchaudio', 'transformers', 'deepspeed', 'accelerate', 'peft', 'trl', 'flash-attn', 'xformers', 'bitsandbytes', 'vllm', 'sglang', 'numpy', 'scipy', 'datasets', 'sentencepiece']
const pipNames = ['requests', 'safetensors', 'sentencepiece', 'protobuf', 'pillow', 'numpy', 'einops', 'pydantic']
const envKeys = ['PYTHONUNBUFFERED', 'CUDA_VISIBLE_DEVICES', 'HF_ENDPOINT', 'HF_HOME', 'TZ', 'MAAS_TZ', 'NCCL_DEBUG', 'OMP_NUM_THREADS']
const licenseList = ['apache', 'mit', 'bsd', 'llama', 'qwen', 'gemma', 'commercial', 'custom']
const outputTags = ['latest', 'v1', 'v1.0', 'stable']
const hcTimings = ['5s', '10s', '30s', '60s', '120s']
const platformPresets = ['linux/amd64', 'linux/arm64', 'linux/amd64, linux/arm64']
const resourcePresets = ['1', '2', '4', '8', '16']
const accelOptions = ['cuda', 'rocm', 'none']
const vendorOptions = ['nvidia', 'amd', 'intel', 'cpu']

function copySpec(): void {
  void navigator.clipboard.writeText(text.value).then(
    () => toast.success(tt('common.copied', '已复制')),
    () => toast.error(tt('common.copyFailed', '复制失败')))
}
function downloadSpec(): void {
  const name = model.value?.metadata?.name || 'image-spec'
  const blob = new Blob([text.value], { type: mode.value === 'yaml' ? 'text/yaml' : 'application/json' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = `${name}.${mode.value === 'yaml' ? 'yaml' : 'json'}`
  a.click()
  URL.revokeObjectURL(a.href)
}

function addPip(): void { const b = ensureBuild(); if (b) { b.pip = b.pip || []; b.pip.push({ name: 'requests' }); void applyModel() } }
function removePip(i: number): void { const b = ensureBuild(); if (b) { b.pip.splice(i, 1); void applyModel() } }
function addFramework(): void { const b = ensureBuild(); if (b) { b.frameworks = b.frameworks || []; b.frameworks.push({ name: 'torch', version: '2.4.0' }); void applyModel() } }
function removeFramework(i: number): void { const b = ensureBuild(); if (b) { b.frameworks.splice(i, 1); void applyModel() } }
function addFile(): void { const b = ensureBuild(); if (b) { b.files = b.files || []; b.files.push({ dest: '/opt/app/', content: '' }); void applyModel() } }
function removeFile(i: number): void { const b = ensureBuild(); if (b) { b.files.splice(i, 1); void applyModel() } }
function addPostBuild(): void { if (!model.value) return; model.value.spec.postBuild = model.value.spec.postBuild || []; model.value.spec.postBuild.push({ shell: 'rm -rf /var/cache/*' }); void applyModel() }
function removePostBuild(i: number): void { if (model.value?.spec?.postBuild) { model.value.spec.postBuild.splice(i, 1); void applyModel() } }
function onKey(e: KeyboardEvent): void {
  if (e.key === 'Escape') { findVisible.value ? closeFind() : requestClose(); return }
  if ((e.ctrlKey || e.metaKey) && !e.shiftKey && (e.key === 'f' || e.key === 'F')) { e.preventDefault(); openFind(); return }
  if ((e.ctrlKey || e.metaKey) && !e.shiftKey && (e.key === 'g' || e.key === 'G')) { e.preventDefault(); openFind(); void nextTick(() => gotoInput.value?.focus()); return }
  if ((e.ctrlKey || e.metaKey) && e.key === 's') { e.preventDefault(); void onSave() }
  if ((e.ctrlKey || e.metaKey) && e.shiftKey && (e.key === 'F' || e.key === 'f')) { e.preventDefault(); void onFormat() }
}
watch(() => props.visible, (open) => { if (open) window.addEventListener('keydown', onKey); else window.removeEventListener('keydown', onKey) })
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))
</script>

<template>
  <button v-if="visible && minimized" class="spec-dock" type="button" @click="minimized = false">
    {{ tt('images.specEditor', '镜像规约') }} · {{ spec?.name || tt('images.newSpec', '新建规约') }}<span v-if="dirty"> *</span>
  </button>
  <FloatingPanel :visible="visible" :minimized="minimized" storage-key="spec-editor"
    :title="`${tt('images.specEditor', '镜像规约')} · ${spec?.name || tt('images.newSpec', '新建规约')}${dirty ? ' *' : ''}`"
    :width="1180" :height="800" @minimize="minimized = true" @close="requestClose">
    <div class="spec-body">
      <header class="spec-toolbar">
        <div class="seg">
          <button type="button" :class="{ on: mode === 'json' }" @click="switchMode('json')">JSON</button>
          <button type="button" :class="{ on: mode === 'yaml' }" @click="switchMode('yaml')">YAML</button>
        </div>
        <select v-model="templateId" class="control control--sm" @change="onTemplateChange">
          <option value="">{{ tt('images.specTemplate', '模板库') }}</option>
          <option v-for="t in templates" :key="t.id" :value="t.id">{{ t.name }}</option>
        </select>
        <button class="btn btn--ghost btn--sm" type="button" :disabled="busy" @click="onFormat">{{ tt('images.format', '格式化') }}</button>
        <button class="btn btn--ghost btn--sm" type="button" :disabled="busy" @click="onValidate">{{ tt('images.validate', '校验') }}</button>
        <button class="btn btn--ghost btn--sm" type="button" @click="styleBarVisible = !styleBarVisible">🎨 {{ tt('common.style', '样式') }}</button>
        <button class="btn btn--ghost btn--sm" type="button" @click="toggleWrap">{{ wrap ? tt('images.noWrap', '不换行') : tt('images.wrap', '自动换行') }}</button>
        <button class="btn btn--ghost btn--sm" type="button" @click="toggleLineNo">{{ showLineNo ? tt('images.hideLineNo', '隐藏行号') : tt('images.showLineNo', '行号') }}</button>
        <button class="btn btn--ghost btn--sm" type="button" @click="openFind">🔍 {{ tt('images.find', '查找') }}</button>
        <button class="btn btn--ghost btn--sm" type="button" @click="copySpec">{{ tt('common.copy', '复制') }}</button>
        <button class="btn btn--ghost btn--sm" type="button" @click="downloadSpec">{{ tt('common.download', '下载') }}</button>
      </header>

      <div v-if="styleBarVisible" class="style-bar">
        <select class="control control--sm" :value="style.id" @change="applyPreset(specPresets.find((p) => p.id === ($event.target as HTMLSelectElement).value) as EditorStyle)">
          <option v-for="p in specPresets" :key="p.id" :value="p.id">{{ p.name }}</option>
        </select>
        <label>{{ tt('images.bg', '背景') }}<input v-model="style.bg" type="color" @change="persistStyle" /></label>
        <label>{{ tt('images.fg', '文字') }}<input v-model="style.fg" type="color" @change="persistStyle" /></label>
        <label>{{ tt('images.font', '字体') }}<input v-model="style.font" class="control control--sm" @change="persistStyle" /></label>
        <label>{{ tt('images.fontSize', '字号') }}<input v-model.number="style.fontSize" type="number" min="10" max="22" class="control control--sm num" @change="persistStyle" /></label>
        <label>Tab<input v-model.number="tabSize" type="number" min="1" max="8" class="control control--sm num" @change="setTabSize" /></label>
      </div>

      <div v-if="findVisible" class="find-bar">
        <input ref="findInput" v-model="findQuery" class="control control--sm find-input" :placeholder="tt('images.findPlaceholder', '查找…')" @keydown.enter.prevent="findNext" @keydown.esc="closeFind" />
        <span class="muted">{{ findTotal }}</span>
        <button class="btn btn--ghost btn--sm" type="button" @click="findNext">{{ tt('images.findNext', '下一个') }}</button>
        <input ref="gotoInput" v-model.number="gotoLineNo" type="number" min="1" class="control control--sm num" :placeholder="tt('images.gotoLine', '行')" @keydown.enter.prevent="goto" />
        <button class="btn btn--ghost btn--sm" type="button" @click="goto">{{ tt('images.goto', '跳转') }}</button>
        <button class="mini" type="button" @click="closeFind">×</button>
      </div>

          <div class="assist-bar">
            <input v-model="assistReq" class="control control--sm assist-input" :placeholder="tt('images.specAssistHint', '描述你想要的镜像，或点“修复”按当前规约与错误修正')" />
            <button class="btn btn--ghost btn--sm" type="button" :disabled="!!assisting" @click="onAssist('generate')">{{ assisting === 'generate' ? '…' : tt('images.specGenerate', '智伴生成') }}</button>
            <button class="btn btn--ghost btn--sm" type="button" :disabled="!!assisting" @click="onAssist('fix')">{{ assisting === 'fix' ? '…' : tt('images.specFix', '智伴修复') }}</button>
            <button class="btn btn--ghost btn--sm" type="button" :disabled="!!assisting" @click="onAssist('explain')">{{ assisting === 'explain' ? '…' : tt('images.specExplain', '解释') }}</button>
            <button class="btn btn--ghost btn--sm" type="button" @click="openChat">{{ tt('images.specChat', '智伴对话') }}</button>
          </div>
          <div v-if="assistNote" class="assist-note">{{ assistNote }}</div>

          <div class="spec-dialog__body">
            <div class="editor" :style="editorVars">
              <div v-show="effLineNo" ref="gutterEl" class="gutter" :style="{ color: style.fg, fontFamily: style.font, fontSize: style.fontSize + 'px', lineHeight: '1.5' }">
                <span v-for="(_, i) in lines" :key="i">{{ i + 1 }}</span>
              </div>
              <div class="code-wrap">
                <div class="active-line" :style="{ top: activeLineTop + 'px', height: activeLineHeight + 'px', display: effLineNo ? 'block' : 'none' }" />
                <pre ref="hlEl" class="code-hl" v-html="highlighted" :style="{ color: style.fg, fontFamily: style.font, fontSize: style.fontSize + 'px', lineHeight: '1.5', tabSize: tabSize, whiteSpace: wrap ? 'pre-wrap' : 'pre' }" />
                <textarea ref="taEl" v-model="text" class="code-ta" spellcheck="false" wrap="off"
                  :style="{ fontFamily: style.font, fontSize: style.fontSize + 'px', lineHeight: '1.5', tabSize: tabSize, caretColor: style.fg, whiteSpace: wrap ? 'pre-wrap' : 'pre' }"
                  @blur="parseToModel()" @scroll="onEditorScroll" @keydown.tab.prevent="insertTab"
                  @click="onCursorMove" @keyup="onCursorMove" @select="onCursorMove" />
              </div>
            </div>

            <aside class="guide">
              <p v-if="parseError" class="parse-err">⚠ {{ tt('images.specParseErr', '语法错误，表单暂停同步：') }}{{ parseError }}</p>
              <datalist id="py-versions"><option v-for="v in pythonVersions" :key="v" :value="v" /></datalist>
              <datalist id="fw-names"><option v-for="v in frameworkNames" :key="v" :value="v" /></datalist>
              <datalist id="pip-names"><option v-for="v in pipNames" :key="v" :value="v" /></datalist>
              <datalist id="env-keys"><option v-for="v in envKeys" :key="v" :value="v" /></datalist>
              <datalist id="licenses"><option v-for="v in licenseList" :key="v" :value="v" /></datalist>
              <datalist id="out-tags"><option v-for="v in outputTags" :key="v" :value="v" /></datalist>
              <datalist id="hc-timings"><option v-for="v in hcTimings" :key="v" :value="v" /></datalist>
              <datalist id="platform-presets"><option v-for="v in platformPresets" :key="v" :value="v" /></datalist>
              <datalist id="res-presets"><option v-for="v in resourcePresets" :key="v" :value="v" /></datalist>
              <datalist id="vendor-opts"><option v-for="v in vendorOptions" :key="v" :value="v" /></datalist>
              <datalist id="accel-opts"><option v-for="v in accelOptions" :key="v" :value="v" /></datalist>
              <FormSection :title="tt('images.specBasic', '基础')" :open="true">
                <template v-if="model">
                  <label class="gf" data-fk="metadata.name"><span>metadata.name</span><input v-model="model.metadata.name" class="control control--sm" @input="applyModel" /></label>
                  <label class="gf" data-fk="metadata.description"><span>metadata.description</span><input v-model="model.metadata.description" class="control control--sm" @input="applyModel" /></label>
                  <label class="gf"><span>{{ tt('images.pickBaseImage', '选择基础镜像') }}</span>
                    <select v-model="baseImagePick" class="control control--sm" @change="onPickBaseImage">
                      <option value="">—</option>
                      <option v-for="it in baseImageOptions" :key="it.ref" :value="it.ref">{{ it.kind }} · {{ it.name }} · {{ it.ref }}</option>
                    </select>
                  </label>
                  <label class="gf" data-fk="spec.baseImage"><span>spec.baseImage</span><input v-model="model.spec.baseImage" class="control control--sm" @input="applyModel" /></label>
                  <label class="gf" data-fk="spec.baseImageDigest"><span>spec.baseImageDigest</span><input v-model="model.spec.baseImageDigest" class="control control--sm" @input="applyModel" /></label>
                  <label class="gf" data-fk="spec.baseImageOrigin"><span>{{ tt('images.baseImageOrigin', '来源') }}</span>
                    <select v-model="model.spec.baseImageOrigin" class="control control--sm" @change="applyModel">
                      <option value="">{{ tt('images.originAuto', '自动推断') }}</option>
                      <option value="local">{{ tt('images.originLocal', '本地仓') }}</option>
                      <option value="public">{{ tt('images.originPublic', '公网') }}</option>
                    </select>
                  </label>
                  <label v-if="model.spec.baseImageOrigin === 'public'" class="gf" data-fk="spec.baseImageRegistry"><span>spec.baseImageRegistry</span><input v-model="model.spec.baseImageRegistry" class="control control--sm" @input="applyModel" /></label>
                  <label class="gf" data-fk="spec.platforms"><span>platforms</span><input v-model="platformsText" class="control control--sm" list="platform-presets" /></label>
                  <label class="gf" data-fk="spec.vendor"><span>vendor</span>
                    <select v-model="model.spec.vendor" class="control control--sm" @change="applyModel"><option value="">—</option><option>nvidia</option><option>amd</option><option>intel</option><option>cpu</option></select>
                  </label>
                  <label class="gf" data-fk="spec.accelerator"><span>accelerator</span>
                    <select v-model="model.spec.accelerator" class="control control--sm" @change="applyModel"><option value="">—</option><option>cuda</option><option>rocm</option><option>none</option></select>
                  </label>
                </template>
                <p v-else class="muted">{{ tt('images.specParseHint', '文本无法解析为对象时，请先校验') }}</p>
              </FormSection>

              <FormSection :title="tt('images.specRuntime', '运行环境')">
                <template v-if="model?.spec?.build">
                  <label class="gf" data-fk="spec.build.systemPackages"><span>systemPackages</span><input v-model="systemPackagesText" class="control control--sm" /></label>
                  <label class="gf" data-fk="python.version"><span>python.version</span><input v-model="model.spec.build.python.version" class="control control--sm" list="py-versions" @input="applyModel" /></label>
                  <label class="gf" data-fk="python.packageManager"><span>python.packageManager</span>
                    <select v-model="model.spec.build.python.packageManager" class="control control--sm" @change="applyModel"><option>pip</option><option>conda</option></select>
                  </label>
                  <label class="gf" data-fk="python.channels"><span>python.channels</span><input :value="csvGet(model.spec.build.python.channels)" class="control control--sm" @change="csvSet((a) => (model!.spec.build.python.channels = a), ($event.target as HTMLInputElement).value)" /></label>
                  <label class="gf" data-fk="python.indexUrl"><span>python.indexUrl</span><input v-model="model.spec.build.python.indexUrl" class="control control--sm" @input="applyModel" /></label>
                  <label class="gf" data-fk="python.requirements"><span>python.requirements</span><input :value="csvGet(model.spec.build.python.requirements)" class="control control--sm" @change="csvSet((a) => (model!.spec.build.python.requirements = a), ($event.target as HTMLInputElement).value)" /></label>
                  <label class="gf"><span>{{ tt('imageSpec.envLabel', 'env（KEY=VALUE 每行）') }}</span><textarea v-model="envText" class="control control--sm area" rows="2" /></label>
                  <label class="gf"><span>entrypoint</span><input :value="csvGet(model.spec.build.entrypoint)" class="control control--sm" @change="csvSet((a) => (model!.spec.build.entrypoint = a), ($event.target as HTMLInputElement).value)" /></label>
                  <label class="gf"><span>cmd</span><input :value="csvGet(model.spec.build.cmd)" class="control control--sm" @change="csvSet((a) => (model!.spec.build.cmd = a), ($event.target as HTMLInputElement).value)" /></label>
                </template>
              </FormSection>

              <FormSection :title="tt('images.specFrameworks', '框架与依赖')">
                <template v-if="model?.spec?.build">
                  <div class="gf gf--list" data-fk="frameworks">
                    <span>frameworks <button type="button" class="mini" @click="addFramework">+</button></span>
                    <div v-for="(fw, i) in model.spec.build.frameworks || []" :key="'fw' + i" class="card">
                      <input v-model="fw.name" class="control control--sm" list="fw-names" placeholder="torch" @input="applyModel" />
                      <input v-model="fw.version" class="control control--sm" placeholder="2.4.0+cpu" @input="applyModel" />
                      <input v-model="fw.source" class="control control--sm" :placeholder="tt('imageSpec.indexUrlPlaceholder', 'index-url（可选）')" @input="applyModel" />
                      <input v-model="fw.installOptions" class="control control--sm" :placeholder="tt('imageSpec.installOptionsPlaceholder', 'installOptions（可选）')" @input="applyModel" />
                      <div class="row2">
                        <select v-model="fw.method" class="control control--sm" @change="applyModel"><option value="">{{ tt('imageSpec.default', '默认') }}</option><option>pip</option><option>conda</option></select>
                        <button type="button" class="mini" @click="removeFramework(i)">×</button>
                      </div>
                    </div>
                  </div>
                  <div class="gf gf--list" data-fk="pip">
                    <span>pip <button type="button" class="mini" @click="addPip">+</button></span>
                    <div v-for="(p, i) in model.spec.build.pip || []" :key="'pip' + i" class="card">
                      <input v-model="p.name" class="control control--sm" list="pip-names" placeholder="requests" @input="applyModel" />
                      <input v-model="p.version" class="control control--sm" placeholder="2.32.0" @input="applyModel" />
                      <input :value="csvGet(p.hashes)" class="control control--sm" :placeholder="tt('imageSpec.hashesPlaceholder', 'sha256:...（逗号分隔）')" @change="csvSet((a) => (p.hashes = a), ($event.target as HTMLInputElement).value)" />
                      <button type="button" class="mini" @click="removePip(i)">×</button>
                    </div>
                  </div>
                </template>
              </FormSection>

              <FormSection :title="tt('images.specFiles', '文件')">
                <template v-if="model?.spec?.build">
                  <div class="gf gf--list" data-fk="files">
                    <span>files <button type="button" class="mini" @click="addFile">+</button></span>
                    <div v-for="(f, i) in model.spec.build.files || []" :key="'file' + i" class="card">
                      <input v-model="f.dest" class="control control--sm" :placeholder="tt('imageSpec.destPlaceholder', '/app/x（绝对路径）')" @input="applyModel" />
                      <input v-model="f.source" class="control control--sm" :placeholder="tt('imageSpec.sourcePlaceholder', 'source（构建上下文文件）')" @input="applyModel" />
                      <textarea v-model="f.content" class="control control--sm area" rows="2" :placeholder="tt('imageSpec.inlineContentPlaceholder', '或内联 content')" @input="applyModel" />
                      <div class="row2">
                        <input v-model="f.mode" class="control control--sm" placeholder="0644" @input="applyModel" />
                        <button type="button" class="mini" @click="removeFile(i)">×</button>
                      </div>
                    </div>
                  </div>
                </template>
              </FormSection>

              <FormSection :title="tt('images.specBuildMode', '构建方式')">
                <template v-if="model?.spec?.build">
                  <label class="gf" data-fk="spec.build.mode"><span>mode</span>
                    <select v-model="model.spec.build.mode" class="control control--sm" @change="applyModel"><option>structured</option><option>dockerfile</option></select>
                  </label>
                  <template v-if="model.spec.build.mode === 'dockerfile'">
                    <div class="gf" data-fk="dockerfile"><span>dockerfile
                      <button v-if="!model.spec.build.dockerfile" type="button" class="mini" @click="model.spec.build.dockerfile = { inline: '' }; applyModel()">+</button>
                      <button v-else type="button" class="mini" @click="delete model.spec.build.dockerfile; applyModel()">×</button>
                    </span></div>
                    <template v-if="model.spec.build.dockerfile">
                      <label class="gf" data-fk="dockerfile.inline"><span>dockerfile.inline</span><textarea v-model="model.spec.build.dockerfile.inline" class="control control--sm area" rows="4" @input="applyModel" /></label>
                      <label class="gf" data-fk="dockerfile.path"><span>dockerfile.path</span><input v-model="model.spec.build.dockerfile.path" class="control control--sm" @input="applyModel" /></label>
                    </template>
                  </template>
                  <label v-if="model.spec.build.mode === 'structured'" class="gf"><span>{{ tt('imageSpec.buildArgsLabel', 'buildArgs（KEY=VALUE 每行）') }}</span><textarea v-model="buildArgsText" class="control control--sm area" rows="2" /></label>
                </template>
              </FormSection>

              <FormSection :title="tt('images.specPostHealth', '构建后与健康')">
                <template v-if="model">
                  <div class="gf gf--list" data-fk="postBuild">
                    <span>postBuild <button type="button" class="mini" @click="addPostBuild">+</button></span>
                    <div v-for="(pb, i) in model.spec.postBuild || []" :key="'pb' + i" class="row">
                      <input v-model="pb.shell" class="control control--sm" :placeholder="tt('imageSpec.shellPlaceholder', 'shell 或 command(逗号)')" @input="applyModel" />
                      <button type="button" class="mini" @click="removePostBuild(i)">×</button>
                    </div>
                  </div>
                  <div class="gf" data-fk="healthcheck"><span>healthcheck <button v-if="!model.spec.healthcheck" type="button" class="mini" @click="model.spec.healthcheck = { test: ['CMD-SHELL', 'curl -f http://localhost:8080/health || exit 1'] }; applyModel()">+</button>
                    <button v-else type="button" class="mini" @click="delete model.spec.healthcheck; applyModel()">×</button></span></div>
                  <template v-if="model.spec.healthcheck">
                    <div class="gf" data-fk="healthcheck.test"><span>test</span>
                      <div class="row2">
                        <select :value="hcCmd()" class="control control--sm" @change="setHcCmd(($event.target as HTMLSelectElement).value)"><option>CMD</option><option>CMD-SHELL</option><option>NONE</option></select>
                        <input :value="hcRest()" class="control control--sm" :placeholder="tt('imageSpec.commandArgsPlaceholder', '命令参数')" @change="setHcRest(($event.target as HTMLInputElement).value)" />
                      </div>
                    </div>
                    <div class="row2">
                      <label class="gf" data-fk="healthcheck.interval"><span>interval</span><input v-model="model.spec.healthcheck.interval" class="control control--sm" list="hc-timings" @input="applyModel" /></label>
                      <label class="gf" data-fk="healthcheck.timeout"><span>timeout</span><input v-model="model.spec.healthcheck.timeout" class="control control--sm" list="hc-timings" @input="applyModel" /></label>
                      <label class="gf" data-fk="healthcheck.retries"><span>retries</span><input v-model.number="model.spec.healthcheck.retries" type="number" class="control control--sm" @input="applyModel" /></label>
                      <label class="gf" data-fk="healthcheck.startPeriod"><span>startPeriod</span><input v-model="model.spec.healthcheck.startPeriod" class="control control--sm" list="hc-timings" @input="applyModel" /></label>
                    </div>
                  </template>
                </template>
              </FormSection>

              <FormSection :title="tt('images.specOutput', '输出与安全')">
                <template v-if="model">
                  <div class="gf" data-fk="output"><span>output
                    <button v-if="!model.spec.output" type="button" class="mini" @click="model.spec.output = {}; applyModel()">+</button>
                    <button v-else type="button" class="mini" @click="delete model.spec.output; applyModel()">×</button>
                  </span></div>
                  <template v-if="model.spec.output">
                    <label class="gf" data-fk="output.namespace"><span>output.namespace</span><input v-model="model.spec.output.namespace" class="control control--sm" @input="applyModel" /></label>
                    <label class="gf" data-fk="output.repository"><span>output.repository</span><input v-model="model.spec.output.repository" class="control control--sm" @input="applyModel" /></label>
                    <label class="gf" data-fk="output.tag"><span>output.tag</span><input v-model="model.spec.output.tag" class="control control--sm" list="out-tags" @input="applyModel" /></label>
                  </template>
                  <div class="gf" data-fk="security"><span>security
                    <button v-if="!model.spec.security" type="button" class="mini" @click="model.spec.security = { rootless: true }; applyModel()">+</button>
                    <button v-else type="button" class="mini" @click="delete model.spec.security; applyModel()">×</button>
                  </span></div>
                  <template v-if="model.spec.security">
                    <label class="checkbox gf"><input v-model="model.spec.security.rootless" type="checkbox" @change="applyModel" /> security.rootless</label>
                    <label class="gf" data-fk="security.network"><span>security.network</span>
                      <select v-model="model.spec.security.network" class="control control--sm" @change="applyModel"><option value="">—</option><option>none</option><option>proxy</option><option>egress-list</option></select>
                    </label>
                    <label class="gf" data-fk="security.egressAllow"><span>security.egressAllow</span><input :value="csvGet(model.spec.security.egressAllow)" class="control control--sm" @change="csvSet((a) => (model!.spec.security.egressAllow = a), ($event.target as HTMLInputElement).value)" /></label>
                  </template>
                  <div class="gf" data-fk="resources"><span>resources
                    <button v-if="!model.spec.resources" type="button" class="mini" @click="model.spec.resources = {}; applyModel()">+</button>
                    <button v-else type="button" class="mini" @click="delete model.spec.resources; applyModel()">×</button>
                  </span></div>
                  <div v-if="model.spec.resources" class="row2">
                    <label class="gf" data-fk="resources.cpu"><span>resources.cpu</span><input v-model.number="model.spec.resources.cpu" type="number" step="0.5" class="control control--sm" list="res-presets" @input="applyModel" /></label>
                    <label class="gf" data-fk="resources.memoryMib"><span>memoryMib</span><input v-model.number="model.spec.resources.memoryMib" type="number" class="control control--sm" @input="applyModel" /></label>
                    <label class="gf" data-fk="resources.diskMib"><span>diskMib</span><input v-model.number="model.spec.resources.diskMib" type="number" class="control control--sm" @input="applyModel" /></label>
                    <label class="gf" data-fk="resources.timeoutSeconds"><span>timeoutSeconds</span><input v-model.number="model.spec.resources.timeoutSeconds" type="number" class="control control--sm" @input="applyModel" /></label>
                  </div>
                </template>
              </FormSection>

              <FormSection :title="tt('images.specMeta', '元数据')">
                <template v-if="model">
                  <label class="gf"><span>{{ tt('imageSpec.labelsLabel', 'metadata.labels（KEY=VALUE 每行）') }}</span><textarea v-model="labelsText" class="control control--sm area" rows="2" /></label>
                  <label class="gf" data-fk="tags"><span>tags</span><input v-model="tagsText" class="control control--sm" /></label>
                  <label class="gf" data-fk="license"><span>license</span><input v-model="model.spec.license" class="control control--sm" list="licenses" @input="applyModel" /></label>
                  <label class="gf" data-fk="source"><span>source</span>
                    <select v-model="model.spec.source" class="control control--sm" @change="applyModel"><option value="">—</option><option>mirror</option><option>rebuild</option><option>self-built</option></select>
                  </label>
                </template>
              </FormSection>
            </aside>
          </div>

          <div v-if="chatVisible" class="chat-drawer">
            <div class="chat-drawer__head">
              <span>{{ tt('images.specChat', '智伴对话') }} · {{ tt('images.specChatHint', '描述修改要求，生成后预览差异再应用') }}</span>
              <button class="mini" type="button" @click="chatVisible = false">×</button>
            </div>
            <div class="chat-msgs">
              <p v-if="!chatMsgs.length" class="muted">{{ tt('images.specChatEmpty', '例如：把基础镜像换成 ROCm 6.2，并把 torch 版本改成 2.4.0+rocm6.2') }}</p>
              <div v-for="(m, i) in chatMsgs" :key="i" class="chat-msg" :class="'chat-msg--' + m.role">
                {{ m.role === 'assistant' && extractJson(m.content) ? tt('images.specChatGot', '已生成规约（见差异预览）') : (m.content || (chatStreaming && i === chatMsgs.length - 1 ? '…' : '')) }}
              </div>
            </div>
            <div class="chat-input">
              <input v-model="chatInput" class="control control--sm" :placeholder="tt('images.specChatPlaceholder', '输入修改要求…')" @keydown.enter="sendChat" />
              <button class="btn btn--primary btn--sm" type="button" :disabled="chatStreaming || !chatInput.trim()" @click="sendChat">{{ chatStreaming ? '…' : tt('common.send', '发送') }}</button>
            </div>
          </div>

          <Teleport to="body">
            <div v-if="diffPreview" class="diff-overlay" @mousedown.self="diffPreview = null">
              <div class="diff-box">
                <h3 class="diff-title">{{ tt('images.specDiffPreview', '差异预览') }}</h3>
                <p v-if="!diffPreview.entries.length" class="muted">{{ tt('images.noDiff', '无差异') }}</p>
                <table v-else class="diff-tbl">
                  <thead><tr><th>path</th><th>{{ tt('images.oldValue', '旧') }}</th><th>{{ tt('images.newValue', '新') }}</th></tr></thead>
                  <tbody>
                    <tr v-for="(d, i) in diffPreview.entries" :key="i" :class="'d-' + d.kind">
                      <td class="mono">{{ d.path }}</td><td class="mono">{{ d.left ?? '—' }}</td><td class="mono">{{ d.right ?? '—' }}</td>
                    </tr>
                  </tbody>
                </table>
                <div class="diff-actions">
                  <button class="btn" type="button" @click="diffPreview = null">{{ tt('common.cancel', '取消') }}</button>
                  <button class="btn btn--primary" type="button" @click="applyDiff">{{ tt('images.apply', '应用') }}</button>
                </div>
              </div>
            </div>
          </Teleport>

          <div v-if="result" class="spec-result" :class="{ bad: !result.valid }">
            <span v-if="result.valid">✓ {{ tt('images.specValid', '校验通过') }}</span>
            <span v-for="(e, i) in result.errors" :key="'e' + i" class="err err--click" @click="jumpToError(e)">✕ {{ e }}</span>
            <span v-for="(w, i) in result.warnings" :key="'w' + i" class="warn">⚠ {{ w }}</span>
          </div>

          <footer class="spec-dialog__footer">
            <button class="btn btn--ghost" type="button" @click="requestClose">{{ tt('common.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" :disabled="saving" @click="onSave">{{ saving ? tt('common.loading', '保存中…') : tt('common.save', '保存') }}</button>
          </footer>
    </div>
  </FloatingPanel>

  <ConfirmDialog v-model:visible="dirtyConfirmVisible" :title="tt('images.specDiscard', '放弃修改')"
    :message="tt('images.specDiscardMsg', '存在未保存的修改，确定关闭？')" danger
    @confirm="confirmClose" @cancel="dirtyConfirmVisible = false" />
</template>

<style scoped>
.spec-body { flex: 1; min-height: 0; display: flex; flex-direction: column; }
.spec-toolbar { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); }
.style-bar { display: flex; align-items: center; gap: var(--space-2); flex-wrap: wrap; padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); font-size: var(--fs-small); }
.style-bar label { display: inline-flex; align-items: center; gap: 4px; color: var(--text-secondary); }
.style-bar .num { width: 56px; }
.find-bar { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-1) var(--space-3); border-bottom: 1px solid var(--border); }
.find-input { flex: 1; }
.spec-dock { position: fixed; right: 20px; bottom: 20px; z-index: 1199; padding: 6px 12px; border: 1px solid var(--color-primary); border-radius: 999px; background: var(--bg-surface); color: var(--color-primary); cursor: pointer; box-shadow: 0 6px 18px rgba(0,0,0,0.25); font-size: var(--fs-small); }
.seg { display: inline-flex; border: 1px solid var(--border); border-radius: var(--radius-md); overflow: hidden; }
.seg button { border: none; background: none; padding: 3px 10px; cursor: pointer; color: var(--text-secondary); font-size: var(--fs-small); }
.seg button.on { background: var(--color-primary); color: var(--color-text-inverse); }
.control { border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.control--sm { height: 28px; padding: 0 var(--space-2); font-size: var(--fs-small); }
.area { height: auto; padding: var(--space-1) var(--space-2); }
.btn--sm { height: 28px; padding: 0 var(--space-3); font-size: var(--fs-small); }
.dialog__close { border: none; background: none; cursor: pointer; color: var(--text-secondary); }
.assist-bar { display: flex; gap: var(--space-2); align-items: center; padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); }
.assist-input { flex: 1; }
.assist-note { padding: var(--space-2) var(--space-3); border-bottom: 1px solid var(--border); font-size: var(--fs-small); color: var(--text-secondary); white-space: pre-wrap; max-height: 140px; overflow: auto; }
.spec-dialog__body { flex: 1; min-height: 0; display: grid; grid-template-columns: 1fr 360px; }
.editor { position: relative; display: flex; min-height: 0; border-right: 1px solid var(--border); background: #0d1117; }
.gutter { flex: none; width: 44px; overflow: hidden; text-align: right; padding: 8px 6px; color: #6e7681; font: 13px/1.5 var(--font-mono, monospace); user-select: none; }
.code-wrap { position: relative; flex: 1; min-width: 0; }
.code-hl, .code-ta { position: absolute; inset: 0; margin: 0; padding: 8px; line-height: 1.5; font-family: var(--font-mono, monospace); font-size: 13px; white-space: pre; overflow: hidden; tab-size: 2; }
.code-ta { overflow: auto; }
:deep(.tk-key) { color: var(--tk-key, #79c0ff); }
:deep(.tk-str) { color: var(--tk-str, #a5d6ff); }
:deep(.tk-num) { color: var(--tk-num, #f2cc60); }
:deep(.tk-bool) { color: var(--tk-bool, #ff7b72); }
:deep(.tk-cmt) { color: var(--tk-cmt, #8b949e); }
:deep(.tk-punct) { color: var(--tk-punct, #8b949e); }
:deep(.tk-field) { color: var(--tk-field, #7ee787); }
:deep(.tk-enum) { color: var(--tk-enum, #d2a8ff); }
:deep(.tk-hash) { color: var(--tk-hash, #ffa657); }
.active-line { position: absolute; left: 0; right: 0; pointer-events: none; background: rgba(127,127,127,0.16); }
.flash { animation: fieldflash 1.2s ease; }
@keyframes fieldflash { 0% { background: rgba(255,200,0,0.35); } 100% { background: transparent; } }
.code-hl { color: #c9d1d9; pointer-events: none; }
.code-ta { background: transparent; color: transparent; caret-color: #c9d1d9; border: none; resize: none; outline: none; }
.guide { overflow: auto; padding: var(--space-2); background: var(--bg-surface); }
.gf { display: flex; flex-direction: column; gap: 2px; margin-bottom: var(--space-2); font-size: var(--fs-small); }
.gf > span { color: var(--text-secondary); display: flex; justify-content: space-between; }
.gf--list .row { display: grid; grid-template-columns: 1fr auto; gap: 4px; margin-top: 4px; }
.gf--list .card { display: flex; flex-direction: column; gap: 4px; margin-top: 4px; padding: 6px; border: 1px dashed var(--border); border-radius: var(--radius-sm); }
.row2 { display: grid; grid-template-columns: 1fr 1fr; gap: 4px; align-items: end; }
.checkbox.gf { flex-direction: row; align-items: center; gap: 6px; }
.mini { border: 1px solid var(--border); background: none; border-radius: var(--radius-sm); cursor: pointer; color: var(--text-secondary); width: 22px; }
.muted { color: var(--text-secondary); font-size: var(--fs-small); }
.parse-err { margin: 0 0 var(--space-2); padding: 4px 8px; border: 1px solid var(--color-danger); border-radius: var(--radius-sm); color: var(--color-danger); font-size: var(--fs-small); }
.chat-drawer { border-top: 1px solid var(--border); display: flex; flex-direction: column; max-height: 260px; }
.chat-drawer__head { display: flex; justify-content: space-between; align-items: center; padding: var(--space-1) var(--space-3); color: var(--text-secondary); font-size: var(--fs-small); border-bottom: 1px solid var(--border); }
.chat-msgs { flex: 1; overflow: auto; padding: var(--space-2) var(--space-3); display: flex; flex-direction: column; gap: 4px; }
.chat-msg { font-size: var(--fs-small); padding: 4px 8px; border-radius: var(--radius-md); max-width: 80%; white-space: pre-wrap; }
.chat-msg--user { align-self: flex-end; background: var(--color-primary); color: var(--color-text-inverse); }
.chat-msg--assistant { align-self: flex-start; background: var(--bg-subtle, var(--border)); }
.chat-input { display: flex; gap: var(--space-2); padding: var(--space-2) var(--space-3); border-top: 1px solid var(--border); }
.chat-input .control { flex: 1; }
.diff-overlay { position: fixed; inset: 0; z-index: 1100; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.diff-box { width: min(880px, 92vw); max-height: 80vh; overflow: auto; background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); }
.diff-title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); }
.diff-tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.diff-tbl th, .diff-tbl td { text-align: left; padding: 4px var(--space-2); border-bottom: 1px solid var(--border); font-family: var(--font-mono, monospace); }
.diff-tbl tr.d-added td { background: rgba(46,160,67,0.12); }
.diff-tbl tr.d-removed td { background: rgba(248,81,73,0.10); }
.diff-tbl tr.d-changed td { background: rgba(210,153,34,0.10); }
.diff-actions { display: flex; justify-content: flex-end; gap: var(--space-2); margin-top: var(--space-3); }
.spec-result { max-height: 120px; overflow: auto; padding: var(--space-2) var(--space-3); border-top: 1px solid var(--border); font-size: var(--fs-small); display: flex; flex-direction: column; gap: 2px; }
.spec-result .err { color: var(--color-danger); }
.err--click { cursor: pointer; text-decoration: underline dotted; } .spec-result .warn { color: var(--color-warning, #d97706); }
.spec-dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-3); padding: var(--space-3); border-top: 1px solid var(--border); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
</style>
