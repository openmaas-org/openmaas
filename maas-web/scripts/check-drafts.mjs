/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 *
 * 检查 useDraft*（表单草稿）是否按“绑定实体门控”使用：
 * - 绑定实体（props 含 model/spec/task/row/entity/editing/isEdit）的对话框必须传第 3 个参数
 *   （enabled/draftEnabled），或草稿 key 含实体 id（动态 key）；
 * - 纯新建对话框可不传（保留草稿）；
 * - 特殊放行：文件内含 `draft-ok` 注释。
 *
 * 规则见 docs/coding-guideline.md 第六章。
 * 用法：node scripts/check-drafts.mjs（非 0 退出表示存在需门控的草稿用法）
 */
import { readdirSync, readFileSync, statSync } from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'src')
const ENTITY_PROP = /\b(model|spec|task|row|entity|editing|isEdit)\b/

/** 是否绑定实体：props 声明含实体名，或使用 props.model/spec/...，或存在 isEdit。 */
function entityBound(src) {
  if (/\bisEdit\b/.test(src)) return true
  if (/props\.(model|spec|task|row|entity|editing|isEdit)\b/.test(src)) return true
  const idx = src.indexOf('defineProps<{')
  if (idx >= 0) {
    const end = src.indexOf('}>', idx)
    const block = src.slice(idx, end < 0 ? idx + 400 : end)
    return ENTITY_PROP.test(block)
  }
  return false
}
const CALL = /useDraft(?:Fields|Form)\s*\(/g

function walk(dir) {
  const out = []
  for (const name of readdirSync(dir)) {
    const full = path.join(dir, name)
    const st = statSync(full)
    if (st.isDirectory()) out.push(...walk(full))
    else if (/\.(vue|ts)$/.test(name)) out.push(full)
  }
  return out
}

/** 取 `(` 起平衡括号内的参数文本，返回 { text, end }。 */
function argsText(src, openIdx) {
  let depth = 0
  let quote = ''
  for (let i = openIdx; i < src.length; i += 1) {
    const ch = src[i]
    if (quote) {
      if (ch === quote && src[i - 1] !== '\\') quote = ''
      continue
    }
    if (ch === '"' || ch === "'" || ch === '`') { quote = ch; continue }
    if (ch === '(') depth += 1
    else if (ch === ')') {
      depth -= 1
      if (depth === 0) return { text: src.slice(openIdx + 1, i), end: i }
    }
  }
  return { text: '', end: openIdx }
}

/** 顶层逗号计数 → 参数个数。 */
function argCount(text) {
  if (!text.trim()) return 0
  let depth = 0
  let quote = ''
  let count = 1
  for (let i = 0; i < text.length; i += 1) {
    const ch = text[i]
    if (quote) { if (ch === quote && text[i - 1] !== '\\') quote = ''; continue }
    if (ch === '"' || ch === "'" || ch === '`') { quote = ch; continue }
    if (ch === '(' || ch === '[' || ch === '{') depth += 1
    else if (ch === ')' || ch === ']' || ch === '}') depth -= 1
    else if (ch === ',' && depth === 0) count += 1
  }
  return count
}

const offenders = []
for (const file of walk(ROOT)) {
  const src = readFileSync(file, 'utf8')
  if (src.includes('draft-ok')) continue
  const hasEntity = entityBound(src)
  CALL.lastIndex = 0
  let m
  while ((m = CALL.exec(src)) !== null) {
    const openIdx = m.index + m[0].length - 1
    const { text } = argsText(src, openIdx)
    const n = argCount(text)
    const keyArg = text.split(',')[0] || ''
    const dynamicKey = keyArg.includes('+') || keyArg.includes('${')
    const line = src.slice(0, m.index).split('\n').length
    if (n < 3 && !dynamicKey && hasEntity) {
      offenders.push(`${path.relative(path.join(ROOT, '..'), file)}:${line}`)
    }
  }
}

if (offenders.length) {
  console.error('[check-drafts] 以下 useDraft* 用法绑定实体但未按实体门控（需传 enabled/draftEnabled 或动态 key，或加 draft-ok）：')
  for (const o of offenders) console.error('  - ' + o)
  console.error('规则见 docs/coding-guideline.md 第六章。')
  process.exit(1)
}
console.log('[check-drafts] OK')
