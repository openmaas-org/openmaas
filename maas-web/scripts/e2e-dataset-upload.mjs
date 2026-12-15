/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 *
 * 数据集本地上传（多文件/目录 + 预签名分片直传）E2E。
 * 用法：node scripts/e2e-dataset-upload.mjs（依赖 e2e-images-detail.mjs 同款 playwright-core）
 */

import { createRequire } from 'node:module'
import { existsSync, mkdirSync, writeFileSync, rmSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { homedir, tmpdir } from 'node:os'
import path from 'node:path'

const require = createRequire(import.meta.url)
function loadPlaywright() {
  const here = path.dirname(fileURLToPath(import.meta.url))
  for (const c of ['playwright-core', path.join(here, '../../tmp/opencode/shots/node_modules/playwright-core'),
    path.join(homedir(), 'tmp/opencode/shots/node_modules/playwright-core')]) {
    try { return require(c) } catch { /* next */ }
  }
  console.error('[e2e] playwright-core 未找到'); process.exit(2)
}
const { chromium } = loadPlaywright()
const WEB = process.env.MAAS_WEB_URL || 'http://localhost:5173'
const OUT = path.join(process.cwd(), 'tmp/e2e')
mkdirSync(OUT, { recursive: true })
const failures = []
const check = (n, ok, d = '') => { console.log(`${ok ? 'PASS' : 'FAIL'} ${n}${d ? ' :: ' + d : ''}`); if (!ok) failures.push(n) }

async function token() {
  if (process.env.MAAS_TOKEN) return process.env.MAAS_TOKEN
  const res = await fetch(`${WEB}/api/v1/auth/token`, { method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: 'admin' }) })
  return (await res.json()).token
}

function chromiumPath() {
  if (process.env.PW_CHROMIUM) return process.env.PW_CHROMIUM
  const base = path.join(homedir(), '.cache/ms-playwright')
  for (const d of ['chromium-1169', 'chromium_headless_shell-1169']) {
    const p = path.join(base, d, 'chrome-linux/chrome')
    if (existsSync(p)) return p
  }
}

async function main() {
  const tok = await token()
  const workdir = path.join(tmpdir(), `maas-e2e-ds-${Date.now()}`)
  const root = path.join(workdir, 'dsroot')
  mkdirSync(path.join(root, 'sub'), { recursive: true })
  writeFileSync(path.join(root, 'a.jsonl'), '{"a":1}\n{"a":2}\n')
  writeFileSync(path.join(root, 'sub', 'b.jsonl'), '{"b":1}\n')
  const extra = path.join(workdir, 'c.jsonl')
  writeFileSync(extra, '{"c":1}\n')

  const name = `e2e-ds-${Date.now()}`
  const browser = await chromium.launch({ executablePath: chromiumPath(), args: ['--no-sandbox'] })
  const ctx = await browser.newContext({ viewport: { width: 1600, height: 1000 }, locale: 'zh-CN' })
  await ctx.addInitScript(([t]) => {
    localStorage.setItem('maas.token', t); localStorage.setItem('maas.user', 'admin')
    localStorage.setItem('maas.tenant', '0'); localStorage.setItem('maas.remember', 'true')
    localStorage.setItem('app-locale', 'zh-CN')
  }, [tok])
  const page = await ctx.newPage()
  page.on('pageerror', (e) => failures.push('pageerror:' + e.message))

  await page.goto(`${WEB}/datasets`, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(600)
  const reg = page.locator('button', { hasText: '登记数据集' })
  check('数据集列表加载', (await page.locator('body').innerText()).includes('数据集'))
  await reg.first().click()
  await page.waitForTimeout(500)

  const dlg = page.locator('.dialog', { hasText: '登记数据集' })
  check('登记对话框打开', await dlg.isVisible())
  await dlg.locator('input').first().fill(name)
  // 来源：本地上传（定位“来源”字段的 select，避免误选数据类型/任务类型）
  const sourceSel = dlg.locator('.field', { hasText: '来源' }).locator('select').first()
  await sourceSel.selectOption('local').catch(() => {})
  await page.waitForTimeout(300)
  // 选择文件夹（webkitdirectory）：应剥离顶层文件夹名
  await dlg.locator('input[webkitdirectory]').first().setInputFiles(root)
  await page.waitForTimeout(300)
  check('已选择文件计数', (await dlg.innerText()).includes('2'))
  check('预览剥离顶层文件夹', (await dlg.innerText()).includes('sub/b.jsonl') && !(await dlg.innerText()).includes('dsroot/'))

  await dlg.locator('button', { hasText: '确认' }).first().click()
  // 等待上传完成：对话框关闭或出现进度
  await page.waitForTimeout(1500)
  await page.screenshot({ path: path.join(OUT, 'dataset-upload.png'), fullPage: true })
  await page.waitForTimeout(6000)

  // API 校验：数据集可用 + 文件清单
  const auth = { Authorization: `Bearer ${tok}` }
  const listRes = await fetch(`${WEB}/api/v1/datasets?keyword=${encodeURIComponent(name)}&page=1&size=20`, { headers: auth })
  const listBody = await listRes.json()
  const rows = listBody?.data?.items || listBody?.data?.records || []
  const row = rows.find((r) => r.name === name)
  check('数据集已登记', !!row, 'name=' + name)
  if (row) {
    const detail = await (await fetch(`${WEB}/api/v1/datasets/${row.id}`, { headers: auth })).json()
    check('数据集状态 available', detail?.data?.status === 'available', 'status=' + detail?.data?.status)
    const filesRes = await (await fetch(`${WEB}/api/v1/datasets/${row.id}/files`, { headers: auth })).json()
    const files = (filesRes?.data || []).filter((f) => f.path !== '_manifest.json')
    check('文件清单 ≥2', files.length >= 2, 'count=' + files.length)
    const paths = files.map((f) => f.path)
    check('已剥离顶层文件夹', !paths.some((p) => p.startsWith('dsroot/')),
      'paths=' + paths.join(','))
    check('保留内部子目录', paths.includes('sub/b.jsonl') && paths.includes('a.jsonl'),
      'paths=' + paths.join(','))

    // 追加文件：列表入口 → 追加 c.jsonl → 清单增加
    await page.goto(`${WEB}/datasets`, { waitUntil: 'domcontentloaded' })
    await page.waitForTimeout(500)
    const rowLoc = page.locator('tbody tr', { hasText: name }).first()
    await rowLoc.locator('button', { hasText: '追加文件' }).first().click()
    await page.waitForTimeout(500)
    const adlg = page.locator('.dialog', { hasText: '追加文件' })
    check('追加对话框打开', await adlg.isVisible())
    await adlg.locator('.dropzone input[type=file]').first().setInputFiles(extra)
    await page.waitForTimeout(200)
    await adlg.locator('button', { hasText: '确认' }).first().click()
    await page.waitForTimeout(4000)
    const after = ((await (await fetch(`${WEB}/api/v1/datasets/${row.id}/files`, { headers: auth })).json())?.data || []).filter((f) => f.path !== '_manifest.json')
    check('追加后清单增加', after.length === files.length + 1 && after.some((f) => f.path === 'c.jsonl'),
      'after=' + after.map((f) => f.path).join(','))
  }
  await browser.close()
  rmSync(workdir, { recursive: true, force: true })

  if (failures.length) { console.error('FAILURES:', failures.join('; ')); process.exit(1) }
  console.log('ALL PASS')
}

main().catch((e) => { console.error(e); process.exit(1) })
