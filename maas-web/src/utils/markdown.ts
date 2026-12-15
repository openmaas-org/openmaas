/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 极简 Markdown 渲染（智伴消息用，自研、零依赖、防 XSS）。
 *
 * 支持：围栏代码块、行内代码、粗体、链接、无序/有序列表、简单表格、段落与换行。
 * 先转义 HTML，再做结构化渲染。
 */

/** 转义 HTML 特殊字符。 */
function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

/** 行内标记（作用于已转义文本）。 */
function inline(text: string): string {
  return text
    .replace(/`([^`]+)`/g, '<code class="md-inline">$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g,
      '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>')
}

/** 判断是否简单表格起始行。 */
function isTableStart(lines: string[], i: number): boolean {
  return i + 1 < lines.length
    && lines[i].includes('|')
    && /^\s*\|?[\s:|-]+\|?\s*$/.test(lines[i + 1])
}

/** 渲染表格。 */
function renderTable(lines: string[], start: number): { html: string; next: number } {
  const cells = (line: string): string[] =>
    line.trim().replace(/^\||\|$/g, '').split('|').map((c) => inline(escapeHtml(c.trim())))
  const head = cells(lines[start])
  let i = start + 2
  const rows: string[] = []
  while (i < lines.length && lines[i].includes('|') && lines[i].trim() !== '') {
    const tds = cells(lines[i]).map((c) => `<td>${c}</td>`).join('')
    rows.push(`<tr>${tds}</tr>`)
    i++
  }
  const headHtml = head.map((c) => `<th>${c}</th>`).join('')
  return { html: `<table class="md-table"><thead><tr>${headHtml}</tr></thead><tbody>${rows.join('')}</tbody></table>`, next: i }
}

/**
 * 渲染 Markdown 为 HTML。
 *
 * @param source 原文
 * @return 安全 HTML
 */
export function renderMarkdown(source: string): string {
  if (!source) return ''
  const lines = source.replace(/\r\n/g, '\n').split('\n')
  const html: string[] = []
  let i = 0
  while (i < lines.length) {
    const line = lines[i]
    if (line.trimStart().startsWith('```')) {
      const lang = line.trim().slice(3).trim()
      const code: string[] = []
      i++
      while (i < lines.length && !lines[i].trimStart().startsWith('```')) {
        code.push(lines[i])
        i++
      }
      i++
      html.push(`<pre class="md-code"><code data-lang="${escapeHtml(lang)}">${escapeHtml(code.join('\n'))}</code></pre>`)
    } else if (isTableStart(lines, i)) {
      const table = renderTable(lines, i)
      html.push(table.html)
      i = table.next
    } else if (/^\s*[-*]\s+/.test(line)) {
      const items: string[] = []
      while (i < lines.length && /^\s*[-*]\s+/.test(lines[i])) {
        items.push(`<li>${inline(escapeHtml(lines[i].replace(/^\s*[-*]\s+/, '')))}</li>`)
        i++
      }
      html.push(`<ul>${items.join('')}</ul>`)
    } else if (/^\s*\d+\.\s+/.test(line)) {
      const items: string[] = []
      while (i < lines.length && /^\s*\d+\.\s+/.test(lines[i])) {
        items.push(`<li>${inline(escapeHtml(lines[i].replace(/^\s*\d+\.\s+/, '')))}</li>`)
        i++
      }
      html.push(`<ol>${items.join('')}</ol>`)
    } else if (line.trim() === '') {
      i++
    } else {
      const para: string[] = []
      while (i < lines.length && lines[i].trim() !== ''
        && !/^\s*[-*]\s+/.test(lines[i]) && !/^\s*\d+\.\s+/.test(lines[i])
        && !lines[i].trimStart().startsWith('```') && !isTableStart(lines, i)) {
        para.push(inline(escapeHtml(lines[i])))
        i++
      }
      html.push(`<p>${para.join('<br>')}</p>`)
    }
  }
  return html.join('')
}
