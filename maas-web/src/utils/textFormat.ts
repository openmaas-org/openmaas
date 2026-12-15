/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 文本预览格式化工具（零第三方依赖，输出均已 HTML 转义，安全可 v-html）。
 *
 * 支持：JSON/JSONL、XML/HTML（缩进）、CSV/TSV（对齐）、Markdown（安全渲染）、
 * 代码高亮（js/ts/py/java/go/rust/c/sh/sql/yaml/toml/ini 等）。
 */

export type TextKind = 'json' | 'jsonl' | 'xml' | 'html' | 'csv' | 'tsv' | 'markdown' | 'diff' | 'log' | 'code' | 'text'

export interface DetectedFormat {
  kind: TextKind
  /** 代码高亮语言（kind=code 时） */
  lang?: string
}

const CODE_LANG: Record<string, string> = {
  js: 'js', mjs: 'js', cjs: 'js', jsx: 'js', ts: 'ts', tsx: 'ts',
  py: 'py', java: 'java', go: 'go', rs: 'rust',
  c: 'c', h: 'c', cpp: 'c', cc: 'c', hpp: 'c', cs: 'c',
  sh: 'sh', bash: 'sh', zsh: 'sh', sql: 'sql',
  php: 'php', rb: 'ruby', kt: 'kotlin', kts: 'kotlin', scala: 'scala', swift: 'swift',
  lua: 'lua', pl: 'perl', r: 'r', dart: 'dart', vue: 'html', groovy: 'java', gradle: 'java',
  yml: 'yaml', yaml: 'yaml', toml: 'toml', ini: 'ini', properties: 'ini', conf: 'ini',
  dockerfile: 'sh', mk: 'sh'
}

/** 按文件名/内容识别格式。 */
/** 媒体类别（图像/矢量/音频/视频/PDF）。 */
export type MediaKind = 'image' | 'svg' | 'audio' | 'video' | 'pdf' | null

const IMAGE_EXT = new Set(['png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp', 'ico', 'avif', 'tif', 'tiff'])
const AUDIO_EXT = new Set(['mp3', 'wav', 'ogg', 'oga', 'opus', 'flac', 'm4a', 'aac'])
const VIDEO_EXT = new Set(['mp4', 'webm', 'ogv', 'mov', 'mkv', 'm4v'])

/** 按文件名判定媒体类别（非媒体返回 null）。 */
export function mediaKind(name?: string): MediaKind {
  if (!name) return null
  const ext = name.includes('.') ? name.split('.').pop()!.toLowerCase() : ''
  if (!ext) return null
  if (IMAGE_EXT.has(ext)) return 'image'
  if (ext === 'svg') return 'svg'
  if (AUDIO_EXT.has(ext)) return 'audio'
  if (VIDEO_EXT.has(ext)) return 'video'
  if (ext === 'pdf') return 'pdf'
  return null
}

export function detectFormat(name?: string, head = ''): DetectedFormat {
  const lower = (name || '').toLowerCase()
  const ext = lower.includes('.') ? lower.split('.').pop() as string : lower
  if (ext === 'json') return { kind: 'json' }
  if (ext === 'jsonl' || ext === 'ndjson') return { kind: 'jsonl' }
  if (ext === 'xml') return { kind: 'xml' }
  if (ext === 'html' || ext === 'htm') return { kind: 'html' }
  if (ext === 'md' || ext === 'markdown') return { kind: 'markdown' }
  if (ext === 'csv') return { kind: 'csv' }
  if (ext === 'tsv') return { kind: 'tsv' }
  if (ext === 'diff' || ext === 'patch') return { kind: 'diff' }
  if (ext === 'log' || ext === 'out') return { kind: 'log' }
  if (CODE_LANG[ext]) return { kind: 'code', lang: CODE_LANG[ext] }
  // 内容探测兜底
  const trimmed = head.trimStart()
  if (/^[\[{]/.test(trimmed)) {
    try { JSON.parse(head); return { kind: 'json' } } catch { /* not json */ }
  }
  if (/^<\?xml/i.test(trimmed) || /^<[a-z][\s\S]*>/i.test(trimmed)) return { kind: 'xml' }
  if (/^\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2}/m.test(head)
      && /\b(INFO|WARN|ERROR|DEBUG|TRACE)\b/.test(head)) return { kind: 'log' }
  return { kind: 'text' }
}

/** HTML 转义。 */
export function escapeHtml(s: string): string {
  return s
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

/** 结构化美化（返回文本）；不适用/失败返回 null。 */
export function prettyPrint(text: string, fmt: DetectedFormat): string | null {
  switch (fmt.kind) {
    case 'json':
      return prettyJson(text)
    case 'jsonl':
      return prettyJsonl(text)
    case 'xml':
    case 'html':
      return prettyXml(text, fmt.kind)
    case 'csv':
      return alignTable(text, ',')
    case 'tsv':
      return alignTable(text, '\t')
    default:
      return null
  }
}

function prettyJson(text: string): string | null {
  try {
    return JSON.stringify(JSON.parse(text), null, 2)
  } catch {
    return null
  }
}

function prettyJsonl(text: string): string | null {
  const lines = text.split(/\r?\n/)
  const out: string[] = []
  for (const line of lines) {
    if (!line.trim()) { out.push(''); continue }
    try {
      out.push(JSON.stringify(JSON.parse(line)))
    } catch {
      return null
    }
  }
  return out.join('\n')
}

/** XML/HTML 简易缩进（DOMParser 解析；非法回退 null）。 */
function prettyXml(text: string, kind: 'xml' | 'html'): string | null {
  if (typeof DOMParser === 'undefined') return null
  try {
    const type = kind === 'html' ? 'text/html' : 'application/xml'
    const doc = new DOMParser().parseFromString(text, type)
    if (doc.getElementsByTagName('parsererror').length) return null
    const root = kind === 'html' ? doc.documentElement : doc.documentElement
    if (!root) return null
    const lines: string[] = []
    const walk = (node: Node, depth: number): void => {
      if (node.nodeType === 3) {
        const val = (node.nodeValue || '').trim()
        if (val) lines.push('  '.repeat(depth) + val)
        return
      }
      if (node.nodeType !== 1) return
      const el = node as Element
      const attrs = Array.from(el.attributes).map((a) => ` ${a.name}="${a.value}"`).join('')
      const children = Array.from(el.childNodes)
      const hasElement = children.some((c) => c.nodeType === 1)
      if (!hasElement) {
        lines.push('  '.repeat(depth) + `<${el.tagName.toLowerCase()}${attrs}>${(el.textContent || '').trim()}</${el.tagName.toLowerCase()}>`)
        return
      }
      lines.push('  '.repeat(depth) + `<${el.tagName.toLowerCase()}${attrs}>`)
      for (const child of children) walk(child, depth + 1)
      lines.push('  '.repeat(depth) + `</${el.tagName.toLowerCase()}>`)
    }
    walk(root, 0)
    return lines.join('\n')
  } catch {
    return null
  }
}

/** CSV/TSV 列对齐（简单引号处理；行数/列数超限返回 null）。 */
function alignTable(text: string, delimiter: string): string | null {
  const lines = text.split(/\r?\n/).filter((l) => l.length > 0)
  if (lines.length > 5000) return null
  if (lines.length === 0) return null
  const rows = lines.map((line) => splitRow(line, delimiter))
  const cols = Math.max(1, ...rows.map((r) => r.length))
  if (cols > 50) return null
  const widths = new Array(cols).fill(0)
  for (const row of rows) {
    for (let i = 0; i < cols; i += 1) widths[i] = Math.max(widths[i], (row[i] || '').length)
  }
  return rows
    .map((row) => row.map((cell, i) => (cell || '').padEnd(widths[i])).join('  ').trimEnd())
    .join('\n')
}

function splitRow(line: string, delimiter: string): string[] {
  if (delimiter === '\t') return line.split('\t')
  const cells: string[] = []
  let cur = ''
  let quoted = false
  for (let i = 0; i < line.length; i += 1) {
    const ch = line[i]
    if (quoted) {
      if (ch === '"' && line[i + 1] === '"') { cur += '"'; i += 1 }
      else if (ch === '"') quoted = false
      else cur += ch
    } else if (ch === '"') quoted = true
    else if (ch === delimiter) { cells.push(cur); cur = '' }
    else cur += ch
  }
  cells.push(cur)
  return cells
}

/** Markdown 渲染选项。 */
export interface MarkdownRenderOptions {
  /** 是否允许白名单内嵌 HTML；聊天场景应关闭。 */
  allowHtml?: boolean
}

/** Markdown → 安全 HTML（先转义，再最小子集解析）。
 *
 * 支持：标题、有序/无序（含嵌套）列表、任务列表、引用、代码块、表格（对齐）、
 * 图片、删除线、分割线、脚注（定义+引用）、行内代码/粗斜体/链接。
 */
export function renderMarkdown(text: string, options: MarkdownRenderOptions = {}): string {
  const allowHtml = options.allowHtml !== false
  const all = text.split(/\r?\n/)
  // 预抽取脚注定义
  const footnotes = new Map<string, string>()
  const lines: string[] = []
  for (const line of all) {
    const fn = /^\[\^([^\]]+)\]:\s?(.*)$/.exec(line)
    if (fn) { footnotes.set(fn[1], fn[2]); continue }
    lines.push(line)
  }
  const fnOrder: string[] = []
  const fnIndex = (id: string): number => {
    let i = fnOrder.indexOf(id)
    if (i < 0) { fnOrder.push(id); i = fnOrder.length - 1 }
    return i + 1
  }

  const html: string[] = []
  const usedIds = new Set<string>()
  let i = 0
  let inCode = false
  let codeLang = ''
  const stack: Array<{ type: 'ul' | 'ol'; indent: number }> = []
  const slug = (s: string): string => {
    const base = s.trim().toLowerCase().replace(/[^\w\u4e00-\u9fa5- ]+/g, '').replace(/\s+/g, '-') || 'section'
    let id = base
    let n = 2
    while (usedIds.has(id)) { id = `${base}-${n}`; n += 1 }
    usedIds.add(id)
    return id
  }
  const closeList = (): void => {
    while (stack.length) {
      const s = stack.pop()!
      html.push(s.type === 'ul' ? '</ul>' : '</ol>')
      html.push('</li>')
    }
  }

  const isSep = (s: string): boolean =>
    /^\s*\|?\s*:?-{3,}:?(\s*\|\s*:?-{3,}:?)*\s*\|?\s*$/.test(s) && s.includes('-')
  const splitCells = (s: string): string[] =>
    s.trim().replace(/^\|/, '').replace(/\|$/, '').split('|').map((c) => c.trim())

  while (i < lines.length) {
    const line = lines[i]
    if (/^\s*```/.test(line)) {
      closeList()
      if (inCode) {
        html.push('</code></pre>')
        inCode = false
        codeLang = ''
      } else {
        codeLang = line.trim().slice(3).trim().split(/\s+/)[0] || ''
        html.push(`<pre class="md-pre"><code data-lang="${escapeHtml(codeLang)}">`)
        inCode = true
      }
      i += 1; continue
    }
    if (inCode) { html.push(escapeHtml(line)); i += 1; continue }
    if (/^\s*$/.test(line)) { closeList(); html.push(''); i += 1; continue }
    if (/^\s*([-*_])(\s*\1){2,}\s*$/.test(line)) { closeList(); html.push('<hr/>'); i += 1; continue }
    const h = /^(#{1,6})\s+(.*)$/.exec(line)
    if (h) {
      closeList()
      const n = h[1].length
      const id = slug(h[2])
      html.push(`<h${n} id="${id}">${inlineMd(h[2], fnIndex, allowHtml)}</h${n}>`)
      i += 1; continue
    }
    // 列表项（含嵌套与有序）
    const lm = /^(\s*)([-*+]|\d+\.)\s+(.*)$/.exec(line)
    if (lm) {
      const indent = lm[1].replace(/\t/g, '  ').length
      const type: 'ul' | 'ol' = lm[2].endsWith('.') ? 'ol' : 'ul'
      const top = stack[stack.length - 1]
      if (!top) {
        html.push(type === 'ul' ? '<ul>' : '<ol>')
        stack.push({ type, indent })
      } else if (indent > top.indent) {
        html.push(type === 'ul' ? '<ul>' : '<ol>')
        stack.push({ type, indent })
      } else {
        while (stack.length && indent < stack[stack.length - 1].indent) {
          const s = stack.pop()!
          html.push(s.type === 'ul' ? '</ul>' : '</ol>', '</li>')
        }
        const now = stack[stack.length - 1]
        if (now && now.type !== type && indent === now.indent) {
          stack.pop()
          html.push(now.type === 'ul' ? '</ul>' : '</ol>', '</li>')
          html.push(type === 'ul' ? '<ul>' : '<ol>')
          stack.push({ type, indent })
        } else {
          html.push('</li>')
          if (!now) { html.push(type === 'ul' ? '<ul>' : '<ol>'); stack.push({ type, indent }) }
        }
      }
      const task = /^\[([ xX])\]\s*(.*)$/.exec(lm[3])
      if (task) {
        html.push(`<li class="md-task"><input type="checkbox" disabled ${task[1].toLowerCase() === 'x' ? 'checked' : ''}/> ${inlineMd(task[2], fnIndex, allowHtml)}`)
      } else {
        html.push(`<li>${inlineMd(lm[3], fnIndex, allowHtml)}`)
      }
      i += 1; continue
    }
    // 表格
    if (line.includes('|') && i + 1 < lines.length && isSep(lines[i + 1])) {
      closeList()
      const head = splitCells(line)
      const aligns = splitCells(lines[i + 1]).map((c) => (
        c.startsWith(':') && c.endsWith(':') ? 'center' : c.endsWith(':') ? 'right' : c.startsWith(':') ? 'left' : ''
      ))
      let j = i + 2
      const body: string[][] = []
      while (j < lines.length && lines[j].includes('|') && lines[j].trim() !== '') {
        body.push(splitCells(lines[j])); j += 1
      }
      const cell = (tag: string, val: string, idx: number) =>
        `<${tag}${aligns[idx] ? ` style="text-align:${aligns[idx]}"` : ''}>${inlineMd(val, fnIndex, allowHtml)}</${tag}>`
      html.push('<table class="md-table"><thead><tr>' + head.map((c, k) => cell('th', c, k)).join('') + '</tr></thead><tbody>')
      for (const row of body) html.push('<tr>' + head.map((_, k) => cell('td', row[k] ?? '', k)).join('') + '</tr>')
      html.push('</tbody></table>')
      i = j; continue
    }
    const bq = /^>\s?(.*)$/.exec(line)
    if (bq) { closeList(); html.push(`<blockquote>${inlineMd(bq[1], fnIndex, allowHtml)}</blockquote>`); i += 1; continue }
    closeList()
    html.push(`<p>${inlineMd(line, fnIndex, allowHtml)}</p>`)
    i += 1
  }
  closeList()
  if (inCode) html.push('</code></pre>')
  if (fnOrder.length) {
    html.push('<hr class="md-fn-sep"/><ol class="md-footnotes">')
    for (const id of fnOrder) {
      html.push(`<li id="fn-${escapeHtml(id)}">${inlineMd(footnotes.get(id) || '', fnIndex, allowHtml)} <a href="#fnref-${escapeHtml(id)}">↩</a></li>`)
    }
    html.push('</ol>')
  }
  return html.join('\n')
}

/** Markdown → 纯文本（朗读/复制预览用，去除标记与公式定界符）。 */
export function markdownToPlain(text: string): string {
  const holder = document.createElement('div')
  holder.innerHTML = renderMarkdown(text, { allowHtml: false })
  holder.querySelectorAll('img').forEach((image) => {
    image.replaceWith(document.createTextNode(image.getAttribute('alt') ?? ''))
  })
  return (holder.textContent ?? '')
    .replace(/\${1,2}([^$]+)\${1,2}/g, '$1')
    .replace(/\s+/g, ' ')
    .trim()
}

const DEFAULT_HTML_TAGS = [
  'b', 'i', 'em', 'strong', 'code', 'br', 'hr', 'p', 'ul', 'ol', 'li', 'blockquote',
  'a', 'img', 'del', 'sup', 'sub', 'span', 'table', 'thead', 'tbody', 'tr', 'th', 'td',
  'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'pre', 'kbd', 'mark'
]
const DEFAULT_HTML_ATTRS = ['href', 'src', 'alt', 'title', 'align', 'width', 'height']

let htmlTags = new Set(DEFAULT_HTML_TAGS)
let htmlAttrs = new Set(DEFAULT_HTML_ATTRS)

/** 读取可配置白名单（localStorage: maas.markdown.htmlWhitelist = {tags:[],attrs:[]}）。 */
function loadWhitelist(): void {
  try {
    const raw = localStorage.getItem('maas.markdown.htmlWhitelist')
    if (!raw) return
    const cfg = JSON.parse(raw)
    if (Array.isArray(cfg.tags)) htmlTags = new Set(cfg.tags.map((x: string) => String(x).toLowerCase()))
    if (Array.isArray(cfg.attrs)) htmlAttrs = new Set(cfg.attrs.map((x: string) => String(x).toLowerCase()))
  } catch { /* ignore */ }
}
loadWhitelist()

/** 运行时配置 HTML 白名单（tags/attrs）。 */
export function setMarkdownHtmlWhitelist(cfg: { tags?: string[]; attrs?: string[] }): void {
  if (cfg.tags) htmlTags = new Set(cfg.tags.map((x) => x.toLowerCase()))
  if (cfg.attrs) htmlAttrs = new Set(cfg.attrs.map((x) => x.toLowerCase()))
  try { localStorage.setItem('maas.markdown.htmlWhitelist', JSON.stringify({ tags: [...htmlTags], attrs: [...htmlAttrs] })) } catch { /* ignore */ }
}

function escapeAttr(v: string): string {
  return v.replace(/&/g, '&amp;').replace(/"/g, '&quot;')
}

/** 内嵌 HTML 白名单清洗：允许的标签/属性放行，其余转义。 */
function sanitizeTag(raw: string): string | null {
  const m = /^<\s*(\/?)\s*([a-zA-Z0-9]+)([^>]*?)(\/?)>$/.exec(raw)
  if (!m) return null
  const close = m[1] === '/'
  const name = m[2].toLowerCase()
  if (!htmlTags.has(name)) return null
  if (close) return `</${name}>`
  const attrs: string[] = []
  const re = /([a-zA-Z-]+)\s*=\s*("([^"]*)"|'([^']*)')/g
  let a: RegExpExecArray | null
  while ((a = re.exec(m[3])) !== null) {
    const key = a[1].toLowerCase()
    if (!htmlAttrs.has(key)) continue
    const val = a[3] ?? a[4] ?? ''
    if ((key === 'href' || key === 'src') && !/^(https?:|mailto:|#|\/)/i.test(val)) continue
    attrs.push(`${key}="${escapeAttr(val)}"`)
  }
  if (name === 'a') attrs.push('target="_blank"', 'rel="noopener"')
  const selfClose = m[4] === '/' ? ' /' : ''
  return `<${name}${attrs.length ? ' ' + attrs.join(' ') : ''}${selfClose}>`
}

/** 行内文本：转义 + Markdown 行内语法 + 自动链接。 */
function inlineText(raw: string, fnIndex?: (id: string) => number): string {
  let out = escapeHtml(raw)
  out = out.replace(/`([^`]+)`/g, '<code>$1</code>')
  out = out.replace(/!\[([^\]]*)\]\((https?:[^)\s]+)\)/g,
    '<img alt="$1" loading="lazy" decoding="async" referrerpolicy="no-referrer" src="$2" class="md-img"/>')
  out = out.replace(/\[([^\]]+)\]\((https?:[^)\s]+)\)/g,
    '<a href="$2" target="_blank" rel="noopener noreferrer nofollow">$1</a>')
  out = out.replace(/\[\^([^\]]+)\]/g, (_m, id: string) => {
    const n = fnIndex ? fnIndex(id) : 1
    return `<sup class="md-fnref"><a id="fnref-${id}" href="#fn-${id}">[${n}]</a></sup>`
  })
  out = out.replace(/~~([^~]+)~~/g, '<del>$1</del>')
  out = out.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
  out = out.replace(/(^|[^*])\*([^*]+)\*/g, '$1<em>$2</em>')
  // 自动链接（跳过已生成的 href/src 内）
  out = out.replace(/(?<!["'=>])(https?:\/\/[^\s<)]+)/g, '<a href="$1" target="_blank" rel="noopener noreferrer nofollow">$1</a>')
  return out
}

/** 行内渲染：先按 HTML 标签切分（白名单清洗），文本段转义并处理 Markdown 行内。 */
function inlineMd(s: string, fnIndex?: (id: string) => number, allowHtml = true): string {
  const re = /<[^>]+>/g
  let out = ''
  let last = 0
  let m: RegExpExecArray | null
  while ((m = re.exec(s)) !== null) {
    out += inlineText(s.slice(last, m.index), fnIndex)
    out += (allowHtml ? sanitizeTag(m[0]) : null) ?? escapeHtml(m[0])
    last = m.index + m[0].length
  }
  out += inlineText(s.slice(last), fnIndex)
  return out
}

const KEYWORDS: Record<string, string[]> = {
  js: ['const', 'let', 'var', 'function', 'return', 'if', 'else', 'for', 'while', 'import', 'from', 'export', 'class', 'new', 'await', 'async', 'try', 'catch', 'throw', 'typeof', 'instanceof', 'this', 'null', 'undefined', 'true', 'false'],
  ts: ['const', 'let', 'var', 'function', 'return', 'if', 'else', 'for', 'while', 'import', 'from', 'export', 'class', 'interface', 'type', 'enum', 'new', 'await', 'async', 'public', 'private', 'readonly', 'as', 'null', 'undefined', 'true', 'false'],
  py: ['def', 'class', 'return', 'if', 'elif', 'else', 'for', 'while', 'import', 'from', 'as', 'with', 'try', 'except', 'finally', 'raise', 'lambda', 'None', 'True', 'False', 'and', 'or', 'not', 'in', 'is', 'async', 'await'],
  java: ['public', 'private', 'protected', 'class', 'interface', 'enum', 'record', 'extends', 'implements', 'return', 'if', 'else', 'for', 'while', 'new', 'import', 'package', 'static', 'final', 'void', 'null', 'true', 'false', 'try', 'catch', 'finally', 'throw', 'throws'],
  go: ['func', 'package', 'import', 'return', 'if', 'else', 'for', 'range', 'var', 'const', 'type', 'struct', 'interface', 'go', 'defer', 'nil', 'true', 'false'],
  rust: ['fn', 'let', 'mut', 'pub', 'use', 'struct', 'enum', 'impl', 'trait', 'return', 'if', 'else', 'for', 'while', 'match', 'Some', 'None', 'Ok', 'Err', 'true', 'false'],
  c: ['int', 'long', 'short', 'char', 'float', 'double', 'void', 'struct', 'union', 'enum', 'typedef', 'return', 'if', 'else', 'for', 'while', 'switch', 'case', 'break', 'continue', 'const', 'static', 'unsigned', 'signed', 'sizeof', 'NULL'],
  sh: ['if', 'then', 'else', 'elif', 'fi', 'for', 'while', 'do', 'done', 'case', 'esac', 'function', 'return', 'export', 'local', 'echo'],
  php: ['function', 'class', 'return', 'if', 'else', 'elseif', 'foreach', 'while', 'for', 'new', 'public', 'private', 'protected', 'static', 'echo', 'use', 'namespace', 'try', 'catch', 'finally', 'null', 'true', 'false'],
  ruby: ['def', 'class', 'module', 'return', 'if', 'elsif', 'else', 'unless', 'while', 'until', 'for', 'do', 'end', 'begin', 'rescue', 'ensure', 'true', 'false', 'nil', 'and', 'or', 'not'],
  kotlin: ['fun', 'val', 'var', 'class', 'object', 'interface', 'return', 'if', 'else', 'for', 'while', 'when', 'null', 'true', 'false', 'import', 'package', 'private', 'public', 'internal', 'override', 'suspend'],
  scala: ['def', 'val', 'var', 'class', 'object', 'trait', 'return', 'if', 'else', 'for', 'while', 'match', 'case', 'import', 'package', 'null', 'true', 'false', 'extends', 'with', 'implicit', 'lazy'],
  swift: ['func', 'let', 'var', 'class', 'struct', 'enum', 'protocol', 'return', 'if', 'else', 'for', 'while', 'guard', 'nil', 'true', 'false', 'import', 'public', 'private', 'internal', 'extension'],
  lua: ['function', 'local', 'return', 'if', 'then', 'else', 'elseif', 'end', 'for', 'while', 'do', 'repeat', 'until', 'nil', 'true', 'false', 'and', 'or', 'not'],
  perl: ['sub', 'my', 'our', 'return', 'if', 'else', 'elsif', 'unless', 'while', 'for', 'foreach', 'use', 'package', 'undef', 'true', 'false'],
  r: ['function', 'return', 'if', 'else', 'for', 'while', 'repeat', 'TRUE', 'FALSE', 'NULL', 'NA'],
  dart: ['class', 'return', 'if', 'else', 'for', 'while', 'final', 'var', 'const', 'null', 'true', 'false', 'import', 'void', 'async', 'await'],
  sql: ['SELECT', 'FROM', 'WHERE', 'INSERT', 'INTO', 'VALUES', 'UPDATE', 'SET', 'DELETE', 'JOIN', 'LEFT', 'RIGHT', 'INNER', 'OUTER', 'ON', 'GROUP', 'BY', 'ORDER', 'LIMIT', 'CREATE', 'TABLE', 'ALTER', 'DROP', 'INDEX', 'AND', 'OR', 'NOT', 'NULL', 'AS', 'DISTINCT', 'COUNT', 'SUM'],
  yaml: ['true', 'false', 'null'],
  toml: ['true', 'false'],
  ini: []
}

const COMMENT: Record<string, string> = {
  js: '//', ts: '//', java: '//', go: '//', rust: '//', c: '//',
  py: '#', sh: '#', yaml: '#', toml: '#', ini: '#', sql: '--', ruby: '#', perl: '#', r: '#',
  php: '//', kotlin: '//', scala: '//', swift: '//', lua: '--', dart: '//', vue: '//'
}

/** 代码高亮 → 安全 HTML（按语言 tokenizer；未知语言走通用）。 */
export function highlight(text: string, lang = ''): string {
  if (lang === 'json') return highlightJson(text)
  if (lang === 'xml' || lang === 'html') return highlightXml(text)
  const keywords = new Set(KEYWORDS[lang] || [])
  const comment = COMMENT[lang] || '//'
  let out = ''
  let i = 0
  const n = text.length
  const isIdent = (c: string) => /[A-Za-z0-9_$]/.test(c)
  while (i < n) {
    const ch = text[i]
    // 注释（行注释 + C 系块注释）
    if (comment === '//' && text.startsWith('/*', i)) {
      const end = text.indexOf('*/', i)
      const seg = end < 0 ? text.slice(i) : text.slice(i, end + 2)
      out += `<span class="tk-com">${escapeHtml(seg)}</span>`
      i += seg.length
      continue
    }
    if (text.startsWith(comment, i)) {
      const end = text.indexOf('\n', i)
      const seg = end < 0 ? text.slice(i) : text.slice(i, end)
      out += `<span class="tk-com">${escapeHtml(seg)}</span>`
      i += seg.length
      continue
    }
    // 字符串
    if (ch === '"' || ch === "'" || ch === '`') {
      let j = i + 1
      while (j < n && text[j] !== ch) { if (text[j] === '\\') j += 1; j += 1 }
      const seg = text.slice(i, Math.min(j + 1, n))
      out += `<span class="tk-str">${escapeHtml(seg)}</span>`
      i += seg.length
      continue
    }
    // 数字
    if (/[0-9]/.test(ch) && (i === 0 || !isIdent(text[i - 1]))) {
      let j = i
      while (j < n && /[0-9a-fA-FxX._]/.test(text[j])) j += 1
      out += `<span class="tk-num">${escapeHtml(text.slice(i, j))}</span>`
      i = j
      continue
    }
    // 标识符/关键字
    if (isIdent(ch)) {
      let j = i
      while (j < n && isIdent(text[j])) j += 1
      const word = text.slice(i, j)
      const hit = keywords.has(word) || keywords.has(word.toUpperCase())
      out += hit ? `<span class="tk-kw">${escapeHtml(word)}</span>` : escapeHtml(word)
      i = j
      continue
    }
    out += escapeHtml(ch)
    i += 1
  }
  return out
}

/** JSON 高亮：键/字符串/数字/字面量。 */
function highlightJson(text: string): string {
  let out = ''
  let i = 0
  const n = text.length
  while (i < n) {
    const ch = text[i]
    if (ch === '"') {
      let j = i + 1
      while (j < n && text[j] !== '"') { if (text[j] === '\\') j += 1; j += 1 }
      const seg = text.slice(i, Math.min(j + 1, n))
      let k = j + 1
      while (k < n && /\s/.test(text[k])) k += 1
      const isKey = text[k] === ':'
      out += `<span class="${isKey ? 'tk-key' : 'tk-str'}">${escapeHtml(seg)}</span>`
      i = seg.length + i
      continue
    }
    if (/\d/.test(ch) && (i === 0 || !/[A-Za-z0-9_]/.test(text[i - 1]))) {
      let j = i
      while (j < n && /[0-9eE+.\-]/.test(text[j])) j += 1
      out += `<span class="tk-num">${escapeHtml(text.slice(i, j))}</span>`
      i = j
      continue
    }
    const lit = /^(true|false|null)/.exec(text.slice(i))
    if (lit) { out += `<span class="tk-kw">${lit[0]}</span>`; i += lit[0].length; continue }
    out += escapeHtml(ch)
    i += 1
  }
  return out
}

/** XML/HTML 高亮：注释/标签名/属性名/字符串。 */
function highlightXml(text: string): string {
  let out = ''
  let i = 0
  const n = text.length
  while (i < n) {
    if (text.startsWith('<!--', i)) {
      const end = text.indexOf('-->', i)
      const seg = end < 0 ? text.slice(i) : text.slice(i, end + 3)
      out += `<span class="tk-com">${escapeHtml(seg)}</span>`
      i += seg.length
      continue
    }
    if (text[i] === '<') {
      const end = text.indexOf('>', i)
      const seg = end < 0 ? text.slice(i) : text.slice(i, end + 1)
      out += seg.replace(/[^<>]+/g, (chunk) => {
        return chunk
          .replace(/^(\/?)([A-Za-z0-9:_-]+)/, '<span class="tk-kw">$1$2</span>')
          .replace(/([A-Za-z0-9:_-]+)=("[^"]*"|'[^']*')/g, '<span class="tk-key">$1</span>=<span class="tk-str">$2</span>')
          .replace(/(?<!<span class="tk-key">)\\b([a-zA-Z-]+)(?==)/g, '<span class="tk-key">$1</span>')
      })
      i += seg.length
      continue
    }
    const next = text.indexOf('<', i)
    const seg = next < 0 ? text.slice(i) : text.slice(i, next)
    out += escapeHtml(seg)
    i += seg.length
  }
  return out
}

const ANSI_COLORS = ['#111827', '#dc2626', '#16a34a', '#d97706', '#2563eb', '#a21caf', '#0891b2', '#6b7280']
const ANSI_BRIGHT = ['#6b7280', '#ef4444', '#22c55e', '#f59e0b', '#3b82f6', '#d946ef', '#06b6d4', '#9ca3af']

/** 256 色号 → 颜色。 */
function color256(n: number): string {
  if (n < 8) return ANSI_COLORS[n]
  if (n < 16) return ANSI_BRIGHT[n - 8]
  if (n >= 232) { const v = 8 + (n - 232) * 10; return `rgb(${v},${v},${v})` }
  const c = n - 16
  const r = Math.floor(c / 36)
  const g = Math.floor((c % 36) / 6)
  const b = c % 6
  const lv = (x: number) => (x === 0 ? 0 : 55 + x * 40)
  return `rgb(${lv(r)},${lv(g)},${lv(b)})`
}

/** 是否含 ANSI 颜色码。 */
export function hasAnsi(s: string): boolean {
  return /\x1b\[[0-9;]*m/.test(s)
}

/** ANSI SGR → 安全 HTML（前景/背景、16/256/TrueColor、加粗）。 */
export function ansiToHtml(s: string): string {
  let out = ''
  let color = ''
  let bg = ''
  let bold = false
  let last = 0
  const re = /\x1b\[([0-9;]*)m/g
  const push = (txt: string): void => {
    if (!txt) return
    const style = (color ? `color:${color};` : '') + (bg ? `background:${bg};` : '') + (bold ? 'font-weight:600;' : '')
    out += style ? `<span style="${style}">${escapeHtml(txt)}</span>` : escapeHtml(txt)
  }
  let m: RegExpExecArray | null
  while ((m = re.exec(s)) !== null) {
    push(s.slice(last, m.index))
    const codes = m[1].split(';').map((x) => Number(x || '0'))
    for (let i = 0; i < codes.length; i += 1) {
      const code = codes[i]
      const isFg = code === 38
      const isBg = code === 48
      if (code === 0) { color = ''; bg = ''; bold = false }
      else if (code === 1) bold = true
      else if (code === 22) bold = false
      else if (code === 39) color = ''
      else if (code === 49) bg = ''
      else if (code >= 30 && code <= 37) color = ANSI_COLORS[code - 30]
      else if (code >= 90 && code <= 97) color = ANSI_BRIGHT[code - 90]
      else if (code >= 40 && code <= 47) bg = ANSI_COLORS[code - 40]
      else if (code >= 100 && code <= 107) bg = ANSI_BRIGHT[code - 100]
      else if ((isFg || isBg) && codes[i + 1] === 5) {
        const c = color256(codes[i + 2] || 0)
        if (isFg) color = c; else bg = c
        i += 2
      } else if ((isFg || isBg) && codes[i + 1] === 2) {
        const c = `rgb(${codes[i + 2] || 0},${codes[i + 3] || 0},${codes[i + 4] || 0})`
        if (isFg) color = c; else bg = c
        i += 4
      }
    }
    last = m.index + m[0].length
  }
  push(s.slice(last))
  return out
}

/** CSV/TSV → 行列数据（供交互式表格）。超限返回 null。 */
export function parseTableRows(text: string, delimiter: string): { head: string[]; rows: string[][] } | null {
  const lines = text.split(/\r?\n/).filter((l) => l.length > 0)
  if (lines.length === 0 || lines.length > 5000) return null
  const rows = lines.map((line) => splitRow(line, delimiter))
  const cols = Math.max(1, ...rows.map((r) => r.length))
  if (cols > 50) return null
  return { head: rows[0], rows: rows.slice(1) }
}

/** CSV/TSV → HTML 表格（表头强调 + 冻结）。超限返回 null。 */
export function renderTable(text: string, delimiter: string): string | null {
  const lines = text.split(/\r?\n/).filter((l) => l.length > 0)
  if (lines.length > 5000) return null
  if (lines.length === 0) return null
  const rows = lines.map((line) => splitRow(line, delimiter))
  const cols = Math.max(1, ...rows.map((r) => r.length))
  if (cols > 50) return null
  const head = rows[0]
  const body = rows.slice(1)
  const cell = (tag: string, v: string) => `<${tag}>${escapeHtml(v)}</${tag}>`
  let html = '<table class="csv-table"><thead><tr>' + head.map((c) => cell('th', c)).join('') + '</tr></thead><tbody>'
  for (const row of body) {
    html += '<tr>' + Array.from({ length: cols }, (_, i) => cell('td', row[i] ?? '')).join('') + '</tr>'
  }
  return html + '</tbody></table>'
}
