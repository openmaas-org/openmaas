/**
 * 内联 i18n key 覆盖检查。
 *
 * 扫描源码中静态的 tt()/t()/$t()/L() 取词调用，校验其 key 是否已存在于
 * zh-CN 与 en-US 语言包。动态模板 key（反引号 `${...}`）无法静态解析，跳过。
 *
 * 目的：防止出现「代码里写了 tt('key','中文回退')，但 key 从未入库」导致
 * 非中文语种永远显示中文回退的隐性缺口。
 *
 * 用法：npm run i18n:inline
 * 退出码非 0 表示存在未入库的内联 key（可用于 CI）。
 */
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { dirname, join, relative } from 'node:path'

const here = dirname(fileURLToPath(import.meta.url))
const srcDir = join(here, '..', 'src')
const localeDir = join(srcDir, 'i18n', 'locales')

/** 展平嵌套 JSON 为 key 集合。 */
function flattenKeys(obj, prefix = '', out = new Set()) {
  for (const [k, v] of Object.entries(obj)) {
    const key = prefix ? `${prefix}.${k}` : k
    if (v && typeof v === 'object' && !Array.isArray(v)) flattenKeys(v, key, out)
    else out.add(key)
  }
  return out
}

const zhKeys = flattenKeys(JSON.parse(readFileSync(join(localeDir, 'zh-CN.json'), 'utf8')))
const enKeys = flattenKeys(JSON.parse(readFileSync(join(localeDir, 'en-US.json'), 'utf8')))

/** 递归收集源码文件。 */
function collect(dir, out = []) {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name)
    const st = statSync(p)
    if (st.isDirectory()) collect(p, out)
    else if (name.endsWith('.vue') || name.endsWith('.ts')) out.push(p)
  }
  return out
}

/** 去除注释，避免把注释里的示例调用误判为真实调用。 */
function stripComments(text, isVue) {
  let s = text
  if (isVue) s = s.replace(/<!--[\s\S]*?-->/g, '')
  s = s.replace(/\/\*[\s\S]*?\*\//g, '')
  s = s.replace(/(^|[^:'"])\/\/[^\n]*/g, '$1')
  return s
}

// 静态 key：tt('k', '回退') / t('k') / $t('k') / L('k', '回退')
const callRe = /\b(tt|t|\$t|L)\(\s*(['"])([^'"]+)\2/g
const missing = new Map()

for (const file of collect(srcDir)) {
  const raw = readFileSync(file, 'utf8')
  const text = stripComments(raw, file.endsWith('.vue'))
  let m
  while ((m = callRe.exec(text)) !== null) {
    let key = m[3]
    if (m[1] === 'L') key = `baseModel.asset.${key}`
    // 仅接受形如 a.b 的静态 key；过滤动态拼接遗留（如 images.reason.）。
    if (!/^[A-Za-z0-9_-]+(\.[A-Za-z0-9_-]+)+$/.test(key)) continue
    if (zhKeys.has(key) && enKeys.has(key)) continue
    if (!missing.has(key)) missing.set(key, new Set())
    missing.get(key).add(relative(srcDir, file))
  }
}

// 数据驱动的 key：titleKey 与「tt(xxx.key)」文件里的 key: 'a.b' 字面量。
// 这类 key 在运行时才拼接，静态 tt('literal') 扫描覆盖不到。
for (const file of collect(srcDir)) {
  const raw = readFileSync(file, 'utf8')
  const text = stripComments(raw, file.endsWith('.vue'))
  const addDynamic = (key) => {
    if (zhKeys.has(key) && enKeys.has(key)) return
    if (!missing.has(key)) missing.set(key, new Set())
    missing.get(key).add(relative(srcDir, file))
  }
  for (const m of text.matchAll(/titleKey:\s*'([^']+)'/g)) addDynamic(m[1])
  if (text.includes('tt(') && text.includes('.key')) {
    for (const m of text.matchAll(/key:\s*'([A-Za-z][\w.-]*\.[\w.-]+)'/g)) addDynamic(m[1])
  }
}

if (missing.size === 0) {
  console.log(`i18n inline keys: ok (${zhKeys.size} keys)`)
} else {
  console.log(`i18n inline keys: ${missing.size} missing (not in zh-CN/en-US)`)
  const groups = new Map()
  for (const [key, files] of missing) {
    const ns = key.split('.')[0]
    if (!groups.has(ns)) groups.set(ns, [])
    groups.get(ns).push({ key, files: [...files] })
  }
  for (const [ns, items] of [...groups.entries()].sort((a, b) => b[1].length - a[1].length)) {
    console.log(`  [${ns}] ${items.length} keys, e.g. ${items.slice(0, 8).map((i) => i.key).join(', ')}`)
  }
}
process.exit(missing.size === 0 ? 0 : 1)
