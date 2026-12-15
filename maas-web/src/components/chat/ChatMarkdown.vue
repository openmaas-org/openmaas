<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 对话 Markdown：自研解析 + 代码高亮/复制 + KaTeX + Mermaid 懒渲染。 */
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import katex from 'katex'
import 'katex/dist/katex.min.css'
import { highlight, renderMarkdown } from '@/utils/textFormat'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{
  content: string
  streaming?: boolean
  tone?: 'assistant' | 'user'
}>(), {
  streaming: false,
  tone: 'assistant'
})

const root = ref<HTMLElement | null>(null)
const rendered = computed(() => {
  const blocks: string[] = []
  const source = extractBlockMath(props.content, blocks)
  return { html: renderMarkdown(source, { allowHtml: false }), blocks }
})
const html = computed(() => rendered.value.html)
let renderSeq = 0
let unmounted = false
let mermaidReady = false

watch([html, () => props.streaming], () => {
  void decorate()
}, { immediate: true, flush: 'post' })

onBeforeUnmount(() => {
  unmounted = true
  renderSeq += 1
})

async function decorate(): Promise<void> {
  const seq = ++renderSeq
  await nextTick()
  const element = root.value
  if (!element || seq !== renderSeq || unmounted) return
  secureLinks(element)
  wrapTables(element)
  if (props.streaming) return
  renderMath(element, rendered.value.blocks)
  await renderMermaids(element, seq)
  if (seq !== renderSeq || unmounted) return
  enhanceCodeBlocks(element)
}

/** 链接与图片安全属性。 */
function secureLinks(element: HTMLElement): void {
  element.querySelectorAll<HTMLAnchorElement>('a[href]').forEach((link) => {
    const href = link.getAttribute('href') ?? ''
    if (!/^(https?:|mailto:|#)/i.test(href)) {
      link.removeAttribute('href')
      return
    }
    if (/^https?:|^mailto:/i.test(href)) {
      link.setAttribute('target', '_blank')
      link.setAttribute('rel', 'noopener noreferrer nofollow')
    }
  })
  element.querySelectorAll<HTMLImageElement>('img').forEach((image) => {
    const src = image.getAttribute('src') ?? ''
    if (!/^https?:/i.test(src)) {
      image.removeAttribute('src')
      return
    }
    image.setAttribute('loading', 'lazy')
    image.setAttribute('decoding', 'async')
    image.setAttribute('referrerpolicy', 'no-referrer')
  })
}

/** 表格包一层横向滚动容器。 */
function wrapTables(element: HTMLElement): void {
  element.querySelectorAll<HTMLTableElement>('table.md-table').forEach((table) => {
    if (table.parentElement?.classList.contains('md-table-wrap')) return
    const wrap = document.createElement('div')
    wrap.className = 'md-table-wrap'
    table.replaceWith(wrap)
    wrap.appendChild(table)
  })
}

/** 提取行级 $$ 块，避免跨行公式被拆成多个段落。 */
function extractBlockMath(source: string, blocks: string[]): string {
  const lines = source.split('\n')
  const output: string[] = []
  let inCode = false
  for (let i = 0; i < lines.length; i += 1) {
    const line = lines[i]
    if (/^\s*```/.test(line)) {
      inCode = !inCode
      output.push(line)
      continue
    }
    if (!inCode && /^\s*\$\$\s*$/.test(line)) {
      const formula: string[] = []
      let j = i + 1
      while (j < lines.length && !/^\s*\$\$\s*$/.test(lines[j])) {
        formula.push(lines[j])
        j += 1
      }
      if (j < lines.length) {
        const token = `CHAT_MATH_BLOCK_${blocks.length}_END`
        blocks.push(formula.join('\n'))
        output.push(token)
        i = j
        continue
      }
    }
    const single = !inCode && /^\s*\$\$([\s\S]+?)\$\$\s*$/.exec(line)
    if (single) {
      const token = `CHAT_MATH_BLOCK_${blocks.length}_END`
      blocks.push(single[1])
      output.push(token)
      continue
    }
    output.push(line)
  }
  return output.join('\n')
}

/** 渲染 KaTeX 行内/块级公式。 */
function renderMath(element: HTMLElement, blocks: string[]): void {
  if (blocks.length) {
    const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT)
    const targets: Text[] = []
    while (walker.nextNode()) {
      const node = walker.currentNode as Text
      if (/CHAT_MATH_BLOCK_\d+_END/.test(node.nodeValue ?? '')) targets.push(node)
    }
    for (const node of targets) {
      const value = node.nodeValue ?? ''
      const match = /CHAT_MATH_BLOCK_(\d+)_END/.exec(value)
      if (!match || !node.parentNode) continue
      const formula = blocks[Number(match[1])] ?? ''
      const wrapper = document.createElement('span')
      wrapper.className = 'md-math md-math--block'
      try {
        wrapper.innerHTML = katex.renderToString(formula, {
          displayMode: true,
          throwOnError: false,
          strict: 'ignore',
          trust: false
        })
      } catch {
        wrapper.textContent = formula
      }
      const before = value.slice(0, match.index)
      const after = value.slice(match.index + match[0].length)
      const fragment = document.createDocumentFragment()
      if (before) fragment.appendChild(document.createTextNode(before))
      fragment.appendChild(wrapper)
      if (after) fragment.appendChild(document.createTextNode(after))
      node.replaceWith(fragment)
    }
  }
  const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT, {
    acceptNode(node) {
      const parent = node.parentElement
      if (!parent || parent.closest('pre, code, script, style, .katex')) {
        return NodeFilter.FILTER_REJECT
      }
      return /\$\$[\s\S]+?\$\$|\$[^$\n]+?\$/.test(node.nodeValue ?? '')
        ? NodeFilter.FILTER_ACCEPT
        : NodeFilter.FILTER_REJECT
    }
  })
  const nodes: Text[] = []
  while (walker.nextNode()) nodes.push(walker.currentNode as Text)
  for (const node of nodes) {
    if (!node.parentNode) continue
    const fragment = document.createDocumentFragment()
    const pattern = /(\$\$[\s\S]+?\$\$|\$[^$\n]+?\$)/g
    let last = 0
    let match: RegExpExecArray | null
    while ((match = pattern.exec(node.nodeValue ?? '')) !== null) {
      if (match.index > last) {
        fragment.appendChild(document.createTextNode((node.nodeValue ?? '').slice(last, match.index)))
      }
      const raw = match[0]
      const display = raw.startsWith('$$')
      const formula = display ? raw.slice(2, -2) : raw.slice(1, -1)
      const span = document.createElement(display ? 'div' : 'span')
      span.className = display ? 'md-math md-math--block' : 'md-math'
      try {
        span.innerHTML = katex.renderToString(formula, {
          displayMode: display,
          throwOnError: false,
          strict: 'ignore',
          trust: false
        })
      } catch {
        span.textContent = raw
      }
      fragment.appendChild(span)
      last = pattern.lastIndex
    }
    if (last < (node.nodeValue ?? '').length) {
      fragment.appendChild(document.createTextNode((node.nodeValue ?? '').slice(last)))
    }
    node.replaceWith(fragment)
  }
}

/** 懒加载 Mermaid 并渲染完整消息中的图表。 */
async function renderMermaids(element: HTMLElement, seq: number): Promise<void> {
  const blocks = Array.from(element.querySelectorAll<HTMLElement>('pre.md-pre'))
    .filter((pre) => pre.querySelector('code')?.dataset.lang === 'mermaid')
  if (!blocks.length) return
  let mermaid: typeof import('mermaid').default
  try {
    mermaid = (await import('mermaid')).default
    if (!mermaidReady) {
      mermaid.initialize({
        startOnLoad: false,
        securityLevel: 'strict',
        theme: 'neutral',
        fontFamily: 'inherit',
        htmlLabels: false,
        flowchart: { htmlLabels: false },
        sequence: { useMaxWidth: true }
      })
      mermaidReady = true
    }
  } catch {
    blocks.forEach(mermaidError)
    return
  }
  for (let index = 0; index < blocks.length; index += 1) {
    if (seq !== renderSeq || unmounted) return
    const pre = blocks[index]
    if (!pre.isConnected) continue
    const source = pre.querySelector('code')?.textContent ?? ''
    const id = `chat-mermaid-${Date.now()}-${index}-${Math.floor(Math.random() * 10000)}`
    try {
      const { svg } = await mermaid.render(id, source)
      if (seq !== renderSeq || unmounted) return
      const safe = sanitizeSvg(svg)
      if (!safe) {
        mermaidError(pre)
        continue
      }
      const wrap = document.createElement('div')
      wrap.className = 'md-mermaid'
      wrap.dataset.rendered = 'true'
      wrap.innerHTML = safe
      pre.replaceWith(wrap)
    } catch {
      mermaidError(pre)
    }
  }
}

/** Mermaid 渲染失败时保留源码并提示。 */
function mermaidError(pre: HTMLElement): void {
  if (pre.dataset.error === 'true') return
  pre.dataset.error = 'true'
  const note = document.createElement('div')
  note.className = 'md-mermaid-error'
  note.textContent = tt('chatMarkdown.mermaidFailed', 'Mermaid 图表渲染失败')
  pre.prepend(note)
}

/** 保守清洗 Mermaid SVG：移除脚本、事件、外部引用和危险样式。 */
function sanitizeSvg(svg: string): string {
  const doc = new DOMParser().parseFromString(svg, 'image/svg+xml')
  if (doc.querySelector('parsererror') || !doc.documentElement) return ''
  const forbidden = new Set(['script', 'foreignobject', 'iframe', 'object', 'embed'])
  const walk = (element: Element): void => {
    if (forbidden.has(element.tagName.toLowerCase())) {
      element.remove()
      return
    }
    for (const attr of Array.from(element.attributes)) {
      const name = attr.name.toLowerCase()
      if (name.startsWith('on')) {
        element.removeAttribute(attr.name)
      } else if ((name === 'href' || name === 'xlink:href')
        && !attr.value.trim().startsWith('#')) {
        element.removeAttribute(attr.name)
      } else if (name === 'style' && unsafeCss(attr.value)) {
        element.removeAttribute(attr.name)
      }
    }
    if (element.tagName.toLowerCase() === 'style' && unsafeCss(element.textContent ?? '')) {
      element.remove()
      return
    }
    Array.from(element.children).forEach(walk)
  }
  walk(doc.documentElement)
  return new XMLSerializer().serializeToString(doc.documentElement)
}

/** 仅拦截外部 CSS 引用，保留 Mermaid 内部 url(#id) 渐变/滤镜。 */
function unsafeCss(css: string): boolean {
  return /@import|url\s*\(\s*['"]?(?!#)/i.test(css)
}

/** 代码块高亮、语言标识、复制按钮。 */
function enhanceCodeBlocks(element: HTMLElement): void {
  element.querySelectorAll<HTMLElement>('pre.md-pre').forEach((pre) => {
    if (pre.closest('.md-code-block')) return
    const code = pre.querySelector('code')
    if (!code) return
    const lang = code.dataset.lang ?? ''
    if (lang === 'mermaid') return
    const raw = code.textContent ?? ''
    code.innerHTML = highlight(raw, lang)
    code.classList.add('hljs')
    const wrap = document.createElement('div')
    wrap.className = 'md-code-block'
    const head = document.createElement('div')
    head.className = 'md-code-head'
    const label = document.createElement('span')
    label.className = 'md-code-lang'
    label.textContent = lang || tt('chatMarkdown.code', '代码')
    const copy = document.createElement('button')
    copy.type = 'button'
    copy.className = 'md-code-copy'
    copy.textContent = tt('chatMarkdown.copy', '复制')
    copy.setAttribute('aria-label', tt('chatMarkdown.copyCode', '复制代码'))
    copy.dataset.copyCode = 'true'
    head.append(label, copy)
    pre.replaceWith(wrap)
    wrap.append(head, pre)
  })
}

/** 代码复制（事件委托）。 */
async function onClick(event: MouseEvent): Promise<void> {
  const target = event.target as HTMLElement | null
  const button = target?.closest<HTMLButtonElement>('[data-copy-code]')
  if (!button) return
  const code = button.closest('.md-code-block')?.querySelector('code')?.textContent ?? ''
  try {
    await copyText(code)
    button.textContent = tt('chatMarkdown.copied', '已复制')
    window.setTimeout(() => { button.textContent = tt('chatMarkdown.copy', '复制') }, 1200)
  } catch {
    button.textContent = tt('chatMarkdown.copyFailed', '复制失败')
    window.setTimeout(() => { button.textContent = tt('chatMarkdown.copy', '复制') }, 1200)
  }
}

/** 复制文本，兼容非安全上下文。 */
async function copyText(text: string): Promise<void> {
  if (window.isSecureContext && navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(text)
    return
  }
  const area = document.createElement('textarea')
  area.value = text
  area.style.position = 'fixed'
  area.style.opacity = '0'
  document.body.appendChild(area)
  area.select()
  const ok = document.execCommand('copy')
  area.remove()
  if (!ok) throw new Error(tt('chatMarkdown.copyFailed', '复制失败'))
}
</script>

<template>
  <div ref="root" class="md" :class="`md--${tone}`" @click="onClick" v-html="html" />
</template>

<style scoped>
.md {
  line-height: var(--lh-body);
  overflow-wrap: anywhere;
  min-width: 0;
}
.md :deep(p) { margin: 0 0 8px; }
.md :deep(p:last-child) { margin-bottom: 0; }
.md :deep(h1),
.md :deep(h2),
.md :deep(h3),
.md :deep(h4),
.md :deep(h5),
.md :deep(h6) {
  margin: 14px 0 8px;
  line-height: 1.35;
  font-weight: var(--fw-semibold);
}
.md :deep(h1) { font-size: 1.35em; }
.md :deep(h2) { font-size: 1.22em; }
.md :deep(h3) { font-size: 1.12em; }
.md :deep(h4),
.md :deep(h5),
.md :deep(h6) { font-size: 1em; }
.md :deep(h1:first-child),
.md :deep(h2:first-child),
.md :deep(h3:first-child) { margin-top: 0; }
.md :deep(ul),
.md :deep(ol) { margin: 6px 0; padding-left: 22px; }
.md :deep(li) { margin: 2px 0; }
.md :deep(li > p) { margin: 0; }
.md :deep(blockquote) {
  margin: 8px 0;
  padding: 4px 10px;
  border-left: 3px solid var(--border);
  color: var(--text-secondary);
}
.md--user :deep(blockquote) {
  border-left-color: rgba(255, 255, 255, 0.55);
  color: rgba(255, 255, 255, 0.86);
}
.md :deep(hr) { margin: 12px 0; border: 0; border-top: 1px solid var(--border); }
.md :deep(a) { color: var(--color-primary); text-decoration: underline; text-underline-offset: 2px; }
.md--user :deep(a) { color: inherit; }
.md :deep(code) {
  padding: 1px 5px;
  border-radius: var(--radius-sm);
  background: var(--bg-hover);
  font-family: var(--font-mono, ui-monospace, SFMono-Regular, Menlo, monospace);
  font-size: 0.92em;
}
.md--user :deep(code) { background: rgba(0, 0, 0, 0.2); }
.md :deep(pre.md-pre) {
  margin: 8px 0;
  padding: 10px 12px;
  overflow-x: auto;
  border-radius: var(--radius-md);
  background: var(--bg-page);
  font-family: var(--font-mono, ui-monospace, SFMono-Regular, Menlo, monospace);
  font-size: 12px;
  line-height: 1.55;
  tab-size: 4;
}
.md--user :deep(pre.md-pre) { background: rgba(0, 0, 0, 0.18); }
.md :deep(pre.md-pre code) { padding: 0; background: transparent; white-space: pre; }
.md :deep(.md-code-block) {
  margin: 8px 0;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  overflow: hidden;
  background: var(--bg-page);
}
.md :deep(.md-code-head) {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 4px 8px;
  border-bottom: 1px solid var(--border);
  color: var(--text-tertiary);
  font-size: 11px;
  background: var(--bg-muted);
}
.md :deep(.md-code-lang) { font-family: var(--font-mono, ui-monospace, monospace); }
.md :deep(.md-code-copy) {
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  padding: 1px 6px;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font: inherit;
  font-size: 11px;
  cursor: pointer;
}
.md :deep(.md-code-block pre) {
  margin: 0;
  padding: 10px 12px;
  overflow-x: auto;
  font-family: var(--font-mono, ui-monospace, SFMono-Regular, Menlo, monospace);
  font-size: 12px;
  line-height: 1.55;
  tab-size: 4;
}
.md :deep(.md-code-block code) {
  padding: 0;
  background: transparent;
  font-size: inherit;
  white-space: pre;
}
.md--user :deep(.md-code-block) {
  border-color: rgba(255, 255, 255, 0.25);
  background: rgba(0, 0, 0, 0.18);
}
.md--user :deep(.md-code-head) {
  border-bottom-color: rgba(255, 255, 255, 0.2);
  background: rgba(0, 0, 0, 0.16);
  color: rgba(255, 255, 255, 0.8);
}
.md--user :deep(.md-code-copy) {
  border-color: rgba(255, 255, 255, 0.35);
  background: transparent;
  color: #fff;
}
.md :deep(.tk-com) { color: #6a737d; }
.md :deep(.tk-str) { color: #22863a; }
.md :deep(.tk-num) { color: #005cc5; }
.md :deep(.tk-kw) { color: #d73a49; }
.md.md--user :deep(.tk-com) { color: rgba(255, 255, 255, 0.62); }
.md.md--user :deep(.tk-str) { color: #b9f6ca; }
.md.md--user :deep(.tk-num) { color: #bbdefb; }
.md.md--user :deep(.tk-kw) { color: #fff59d; }
.md :deep(.md-table-wrap) {
  max-width: 100%;
  margin: 8px 0;
  overflow-x: auto;
}
.md :deep(.md-table) {
  border-collapse: collapse;
  min-width: 100%;
  font-size: 0.94em;
}
.md :deep(.md-table th),
.md :deep(.md-table td) {
  padding: 5px 9px;
  border: 1px solid var(--border);
  text-align: left;
  vertical-align: top;
}
.md :deep(.md-table th) { background: var(--bg-muted); font-weight: var(--fw-semibold); }
.md--user :deep(.md-table th),
.md--user :deep(.md-table td) { border-color: rgba(255, 255, 255, 0.28); }
.md--user :deep(.md-table th) { background: rgba(0, 0, 0, 0.16); }
.md :deep(.md-task) { list-style: none; margin-left: -18px; }
.md :deep(.md-img) {
  display: block;
  max-width: 100%;
  height: auto;
  margin: 8px 0;
  border-radius: var(--radius-md);
}
.md :deep(.md-math) { white-space: nowrap; }
.md :deep(.md-math--block) {
  margin: 8px 0;
  overflow-x: auto;
  overflow-y: hidden;
  white-space: normal;
}
.md :deep(.md-math--block .katex-display) { margin: 0; }
.md :deep(.md-mermaid) {
  margin: 8px 0;
  padding: 8px;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  overflow-x: auto;
  text-align: center;
}
.md :deep(.md-mermaid svg) { max-width: 100%; height: auto; }
.md :deep(.md-mermaid-error) {
  margin-bottom: 4px;
  color: var(--color-danger);
  font-size: var(--fs-small);
}
</style>
