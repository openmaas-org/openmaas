/**
 * i18n 语言包审计。
 *
 * 规则（en-US 作为回退基准）：
 * 1. zh-CN 与 en-US 必须完全一致（缺 key / 多 key / 空值均失败）；
 * 2. 其他语种只能覆盖 en-US 的子集（允许缺 key，缺失时回退英文），
 *    但不得出现 en-US 之外的多余 key（拼写错误/废弃 key 视为失败）；
 * 3. 逐语种打印覆盖率，便于后续补齐翻译。
 *
 * 用法：npm run i18n:audit
 * 退出码非 0 表示存在阻断问题（可用于 CI）。
 */
import { readFileSync, readdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join } from 'node:path'

const dir = join(dirname(fileURLToPath(import.meta.url)), '..', 'src', 'i18n', 'locales')
const BASE = 'zh-CN.json'
const REFERENCE = 'en-US.json'

/** 展平嵌套 JSON 为点号分隔的 key → value。 */
function flatten(obj, prefix = '', out = {}) {
  for (const [k, v] of Object.entries(obj)) {
    const key = prefix ? `${prefix}.${k}` : k
    if (v && typeof v === 'object' && !Array.isArray(v)) flatten(v, key, out)
    else out[key] = v
  }
  return out
}

const base = flatten(JSON.parse(readFileSync(join(dir, BASE), 'utf8')))
const reference = flatten(JSON.parse(readFileSync(join(dir, REFERENCE), 'utf8')))
const baseKeys = new Set(Object.keys(base))
const refKeys = new Set(Object.keys(reference))

let failed = false
const fmt = (arr) => (arr.length ? arr.slice(0, 20).join(', ') : '-')

// 1) zh-CN 与 en-US 必须完全一致。
const baseMissing = [...refKeys].filter((k) => !baseKeys.has(k))
const baseExtra = [...baseKeys].filter((k) => !refKeys.has(k))
const baseEmpty = Object.keys(base).filter((k) => !base[k])
console.log(
  `${baseMissing.length || baseExtra.length || baseEmpty.length ? 'FAIL' : 'ok  '} ${BASE} <-> ${REFERENCE} keys=${baseKeys.size} missing=${baseMissing.length} extra=${baseExtra.length} empty=${baseEmpty.length} (base)`
)
if (baseMissing.length) console.log('   zh missing:', fmt(baseMissing))
if (baseExtra.length) console.log('   zh extra:', fmt(baseExtra))
if (baseEmpty.length) console.log('   zh empty:', fmt(baseEmpty))
if (baseMissing.length || baseExtra.length || baseEmpty.length) failed = true

// 2) 其他语种：子集校验 + 覆盖率。
const files = readdirSync(dir).filter((f) => f.endsWith('.json')).sort()
for (const file of files) {
  if (file === BASE || file === REFERENCE) continue
  const cur = flatten(JSON.parse(readFileSync(join(dir, file), 'utf8')))
  const curKeys = new Set(Object.keys(cur))
  const missing = [...refKeys].filter((k) => !curKeys.has(k))
  const extra = [...curKeys].filter((k) => !refKeys.has(k))
  const covered = refKeys.size - missing.length
  const pct = refKeys.size ? Math.round((100 * covered) / refKeys.size) : 100
  const status = extra.length ? 'FAIL' : 'ok  '
  console.log(
    `${status} ${file.padEnd(14)} keys=${curKeys.size} missing=${missing.length} extra=${extra.length} coverage=${pct}%`
  )
  if (extra.length) console.log('   extra:', fmt(extra))
  if (extra.length) failed = true
}

console.log(`\n${files.length} locales checked; base=${BASE} reference=${REFERENCE}`)
process.exit(failed ? 1 : 0)
