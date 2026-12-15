/*
 * 翻译债审计：报告非英文语种中与 en-US 完全相同的键值（白名单除外）。
 * 用法：node scripts/i18n-debt.mjs
 */
import { readFileSync, readdirSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const dir = join(dirname(fileURLToPath(import.meta.url)), '../src/i18n/locales')
const allow = new Set([
  'gpu', 'os', 'cpu', 'lora alpha', 'lora dropout', 'dpo', 'qlora', 'dry-run', 's3 uri', 'tokenize',
  'grad norm', 'backend', 'checkpoint', 'epoch', 'status', 'dispatch', 'budget', 'start', 'no', 'dataset',
  'auto', 'page', 'actions', 'source', 'description', 'detail', 'edit', 'items', 'loss', 'pause',
  'checkpoints', 'epochs', 'hyperparameters', 'nodes',
  // 产品名/技术缩写/单位：各语种普遍保留原文
  'docker', 'kubernetes', 'k8s', 'huggingface', 'modelscope', 'clamav', 'qwen', 'deepseek', 'vllm',
  'llama.cpp', 'tgi', 'ollama', 'pytorch', 'transformers', 'rocm', 'cuda', 'cann', 'sbom', 'api',
  'api key', 'api base url', 'jwt', 's3', 'json', 'csv', 'http', 'https', 'url', 'sse', 'pid', 'tty',
  'vram', 'ram', 'oss', 'hf token', 'modelscope token', 'gguf', 'gptq', 'awq', 'p50', 'p95',
  'ttft', 'top p', 'beta', 'ga', 'assistant_calls', 'assistant_tokens', 'ml-platform@example.com',
  'lora', 'python', 'linux', 'windows', 'buildkit', 'storage uri', 'tokens', 'pid', 'worker',
  'model card', 'pipeline tag', 'system prompt', 'negative prompt', 'webhook', 'llm judge', 'scheduler'
])

/** 技术同形词/技术串：不计入翻译债。 */
function isTechnical(value) {
  if (typeof value !== 'string') return true
  const s = value.trim()
  if (!s) return true
  if (allow.has(s.toLowerCase())) return true
  if (/https?:\/\/|www\.|@.+\.[a-z]/i.test(s)) return true
  if (/^[A-Z0-9][A-Z0-9 ._/+#&()@%:-]*$/.test(s)) return true
  if (!s.includes(' ') && /[/:{}_<>]/.test(s)) return true
  if (!/[A-Za-z]{3,}/.test(s.replace(/\{[^}]+\}/g, ''))) return true
  return false
}
// 默认仅审计训练相关命名空间（--all 审计全部）
const namespaces = process.argv.includes('--all')
  ? null
  : ['training.', 'trainingDetail.', 'hint.', 'trainingEventReason.', 'common.']
const flat = (o, p = '') => {
  const out = {}
  for (const [k, v] of Object.entries(o)) {
    if (v && typeof v === 'object') Object.assign(out, flat(v, `${p}${k}.`))
    else out[`${p}${k}`] = v
  }
  return out
}
const en = flat(JSON.parse(readFileSync(join(dir, 'en-US.json'), 'utf8')))
let debt = 0
for (const f of readdirSync(dir)) {
  if (!f.endsWith('.json') || f === 'en-US.json') continue
  const loc = f.replace('.json', '')
  const cur = flat(JSON.parse(readFileSync(join(dir, f), 'utf8')))
  const same = Object.keys(en).filter((k) => cur[k] === en[k] && !isTechnical(cur[k])
    && (!namespaces || namespaces.some((ns) => k.startsWith(ns))))
  if (same.length) {
    console.log(`${loc}: ${same.length} untranslated -> ${same.slice(0, 10).join(', ')}`)
    debt += same.length
  }
}
console.log(debt === 0 ? 'i18n debt: 0' : `i18n debt total: ${debt}`)
process.exitCode = debt === 0 ? 0 : 1
