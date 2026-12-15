/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * E2E 共享 harness：浏览器启动、鉴权令牌、环境地址与公共工具。
 *
 * <p>环境变量：WEB_URL（默认 http://localhost:5173）、API_URL（默认 http://localhost:18080）、
 * CHROME_PATH 或 PLAYWRIGHT_BROWSERS_PATH（chromium 可执行文件）、MAAS_USER/MAAS_PASS（默认 admin/admin）。</p>
 */
import { createRequire } from 'node:module'
import { existsSync } from 'node:fs'
import { homedir } from 'node:os'
import path from 'node:path'

let pw
try {
  pw = createRequire(import.meta.url)('playwright-core')
} catch {
  console.error('[e2e] 缺少依赖：请先在 e2e/ 目录执行 `npm install`')
  process.exit(2)
}

export const chromium = pw.chromium
export const WEB = process.env.WEB_URL || 'http://localhost:5173'
export const API = process.env.API_URL || 'http://localhost:18080'
export const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

function chromePath() {
  if (process.env.CHROME_PATH) return process.env.CHROME_PATH
  const base = process.env.PLAYWRIGHT_BROWSERS_PATH || path.join(homedir(), '.cache/ms-playwright')
  for (const d of ['chromium-1169', 'chromium_headless_shell-1169', 'chromium-1160', 'chromium-1148']) {
    const p = path.join(base, d, 'chrome-linux/chrome')
    if (existsSync(p)) return p
  }
  return undefined
}

/** 启动 chromium（headless，--no-sandbox）。 */
export async function launch() {
  return chromium.launch({ executablePath: chromePath(), args: ['--no-sandbox'] })
}

/** 获取管理员令牌（网关 /api/v1/auth/token）。 */
export async function token() {
  const r = await fetch(`${API}/api/v1/auth/token`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: process.env.MAAS_USER || 'admin', password: process.env.MAAS_PASS || 'admin' })
  })
  const d = await r.json()
  return d.token
}

/** 断言收集器：返回 { check, fails }。 */
export function checker() {
  const fails = []
  const check = (name, ok, detail = '') => {
    console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' :: ' + detail : ''}`)
    if (!ok) fails.push(name)
  }
  return { check, fails }
}

/**
 * 选择“可用”基座模型（有已拉取存储 URI），避免选到 registered/未拉取模型导致创建 400。
 * 优先按已知可用名称匹配，否则回退首个选项。
 * @param {import('playwright-core').Page} page
 * @param {number} selectIndex 模型下拉的 select 序号（默认 4）
 */
export async function pickUsableModel(page, selectIndex = 4,
  names = ['Qwen/Qwen3-0.6B', 'tiny-gpt2-e2e', 'Qwen/Qwen2.5-0.5B', 'google-t5/t5-small']) {
  const sel = page.locator('select').nth(selectIndex)
  const opts = sel.locator('option')
  const n = await opts.count()
  for (const name of names) {
    for (let i = 0; i < n; i++) {
      const text = await opts.nth(i).innerText().catch(() => '')
      if (text.includes(name)) { await sel.selectOption({ index: i }); return name }
    }
  }
  await sel.selectOption({ index: 1 })
  return 'index:1'
}


/**
 * 选择一个文本数据集（默认 e2e-kd-mini），避免选中 video/3d 数据集导致配方模态校验失败。
 * @param {import('playwright-core').Locator} select 数据集 select
 * @param {string} name 数据集名称片段
 */
export async function pickDataset(select, name = 'e2e-kd-mini') {
  const opts = await select.locator('option').allInnerTexts()
  let idx = opts.findIndex((t) => t.includes(name))
  if (idx <= 0) idx = 1
  await select.selectOption({ index: idx })
  return opts[idx] || ''
}
