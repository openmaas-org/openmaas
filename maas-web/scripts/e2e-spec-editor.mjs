/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 *
 * 镜像规约编辑器冒烟：创建/编辑弹窗能打开且引导表单渲染（防空字段渲染回归）。
 * 依赖：playwright-core + chromium（PW_CHROMIUM 可覆盖）；无需后端（API 失败被忽略）。
 * 用法：MAAS_WEB_URL=http://localhost:4173 node scripts/e2e-spec-editor.mjs
 */

import { createRequire } from 'node:module'
import { fileURLToPath } from 'node:url'
import { existsSync, mkdirSync } from 'node:fs'
import { homedir } from 'node:os'
import path from 'node:path'

const require = createRequire(import.meta.url)

function loadPlaywright() {
  const here = path.dirname(fileURLToPath(import.meta.url))
  const candidates = [
    'playwright-core',
    path.join(here, '../../tmp/opencode/shots/node_modules/playwright-core'),
    path.join(homedir(), 'tmp/opencode/shots/node_modules/playwright-core'),
    path.join(here, '../node_modules/playwright-core')
  ]
  for (const c of candidates) {
    try { return require(c) } catch { /* continue */ }
  }
  console.error('[e2e] playwright-core 未找到；请先安装（CI: npm i -D --no-save playwright）')
  process.exit(2)
}

const { chromium } = loadPlaywright()
const WEB = process.env.MAAS_WEB_URL || 'http://localhost:5173'
const OUT = path.join(process.cwd(), 'tmp/e2e')
mkdirSync(OUT, { recursive: true })

const failures = []
function check(name, ok, detail = '') {
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' :: ' + detail : ''}`)
  if (!ok) failures.push(name)
}

function chromiumPath() {
  if (process.env.PW_CHROMIUM) return process.env.PW_CHROMIUM
  const base = path.join(homedir(), '.cache/ms-playwright')
  for (const d of ['chromium-1169', 'chromium_headless_shell-1169']) {
    const p = path.join(base, d, 'chrome-linux/chrome')
    if (existsSync(p)) return p
  }
  return undefined
}

async function acquireToken() {
  if (process.env.MAAS_TOKEN) return process.env.MAAS_TOKEN
  try {
    const res = await fetch(`${WEB}/api/v1/auth/token`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: 'admin', password: 'admin' }),
      signal: AbortSignal.timeout(4000)
    })
    const body = await res.json()
    if (body && body.token) return String(body.token)
  } catch { /* 无后端时回退 dummy */ }
  return 'smoke-token'
}

async function main() {
  const token = await acquireToken()
  const browser = await chromium.launch({ executablePath: chromiumPath(), args: ['--no-sandbox'] })
  const ctx = await browser.newContext({ viewport: { width: 1600, height: 1000 }, locale: 'zh-CN' })
  await ctx.addInitScript((tok) => {
    localStorage.setItem('maas.token', tok)
    localStorage.setItem('maas.user', 'admin')
    localStorage.setItem('maas.tenant', '0')
    localStorage.setItem('app-locale', 'zh-CN')
  }, token)
  const page = await ctx.newPage()
  const pageErrors = []
  page.on('pageerror', (e) => pageErrors.push(e.message))

  await page.goto(`${WEB}/images`, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(1200)

  const specTab = page.locator('.tabs__item', { hasText: '镜像规约' })
  if (await specTab.count()) { await specTab.first().click(); await page.waitForTimeout(800) }

  // 创建规约（默认 SAMPLE 缺少 python 等字段，正是回归场景）
  const createBtn = page.locator('button', { hasText: '创建规约' })
  check('规约·创建按钮存在', (await createBtn.count()) > 0)
  if (await createBtn.count()) {
    await createBtn.first().click(); await page.waitForTimeout(1200)
    check('规约编辑器·创建打开', (await page.locator('.spec-body').count()) > 0)
    const guideText = await page.locator('.guide').innerText().catch(() => '')
    const guideInputs = await page.locator('.guide input, .guide select, .guide textarea').count()
    check('规约编辑器·引导表单渲染', guideText.includes('baseImage') && guideInputs > 5, 'inputs=' + guideInputs)
    // 高亮角色 + 候选项 + 表单->文本联动
    check('编辑器·高亮角色', (await page.locator('.code-hl .tk-field').count()) > 0 && (await page.locator('.code-hl .tk-punct').count()) > 0)
    const tkColor = await page.locator('.code-hl .tk-field').first().evaluate((el) => getComputedStyle(el).color).catch(() => '')
    check('编辑器·高亮颜色生效', tkColor !== '' && tkColor !== 'rgb(201, 209, 217)', 'color=' + tkColor)
    // 光标行 -> 引导区定位（best-effort）
    await page.locator('.code-ta').click()
    await page.keyboard.press('Control+Home')
    for (let i = 0; i < 6; i++) await page.keyboard.press('ArrowDown')
    await page.waitForTimeout(200)
    check('编辑器·光标行→表单定位', (await page.locator('.guide .flash').count()) > 0)
    check('引导·候选项', (await page.locator('#py-versions option').count()) > 0)
    // 选择基础镜像（引用目录）
    const picker = page.locator('.guide select').filter({ has: page.locator('option[value^="public/"]') }).first()
    if (await picker.count()) {
      const opts = await picker.locator('option').evaluateAll((els) => els.map((e) => e.value).filter((v) => v.startsWith('public/')))
      if (opts.length) {
        await picker.selectOption(opts[0]); await page.waitForTimeout(300)
        check('编辑器·选择基础镜像', (await page.locator('.code-ta').inputValue()).includes(opts[0]))
      } else { check('编辑器·选择基础镜像跳过（无目录）', true) }
    } else { check('编辑器·选择基础镜像跳过（无目录）', true) }
    const nameField = page.locator('.guide input').first()
    await nameField.fill('smoke-spec'); await page.waitForTimeout(400)
    check('编辑器·表单->文本联动', (await page.locator('.code-ta').inputValue()).includes('smoke-spec'))
    // 样式面板
    const styleBtn = page.locator('.spec-toolbar button', { hasText: '样式' })
    if (await styleBtn.count()) { await styleBtn.first().click(); await page.waitForTimeout(200) }
    check('规约编辑器·样式面板', await page.locator('.style-bar').isVisible())
    // 最小化 -> 悬浮条 -> 还原
    const minBtn = page.locator('.fp__btn[title="最小化"]')
    if (await minBtn.count()) {
      await minBtn.first().click(); await page.waitForTimeout(250)
      check('规约编辑器·最小化悬浮条', await page.locator('.spec-dock').isVisible())
      await page.locator('.spec-dock').click(); await page.waitForTimeout(250)
      check('规约编辑器·还原', await page.locator('.spec-body').count() > 0)
    }
    await page.screenshot({ path: path.join(OUT, 'spec-editor-create.png'), fullPage: true })
    await page.keyboard.press('Escape'); await page.waitForTimeout(300)
    // 有未保存修改时弹出确认，放弃并关闭
    if (await page.locator('.dialog .btn--danger').count()) { await page.locator('.dialog .btn--danger').first().click({ force: true }); await page.waitForTimeout(300) }
  }

  // 编辑首条（有数据时）
  const editBtn = page.locator('tbody tr button.link', { hasText: '编辑' }).first()
  if (await editBtn.count()) {
    await editBtn.click(); await page.waitForTimeout(1200)
    check('规约编辑器·编辑打开', (await page.locator('.spec-body').count()) > 0)
    await page.keyboard.press('Escape')
  } else {
    check('规约编辑器·编辑跳过（无数据）', true)
  }

  check('规约编辑器·无页面错误', pageErrors.length === 0, pageErrors.slice(0, 2).join(' | '))
  await browser.close()
  console.log(`\n[e2e] screenshot dir: ${OUT}`)
  if (failures.length) { console.error(`[e2e] FAILED (${failures.length}): ${failures.join(', ')}`); process.exit(1) }
  console.log('[e2e] ALL PASS')
}

main().catch((e) => { console.error('[e2e] error:', e); process.exit(1) })
