/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 *
 * 镜像「构建任务列表」E2E 冒烟：列集合、构建ID热点、来源徽标、构建器双行气泡、日志预览/操作区。
 * 依赖：playwright-core + 本机 chromium（PW_CHROMIUM 可覆盖）。
 * 用法：node scripts/e2e-build-list.mjs
 * 环境：MAAS_WEB_URL（默认 http://localhost:5173）、MAAS_TOKEN（可选，否则 admin/admin 登录）。
 */

import { createRequire } from 'node:module'
import { fileURLToPath } from 'node:url'
import { existsSync, mkdirSync } from 'node:fs'
import { homedir } from 'node:os'
import path from 'node:path'

const require = createRequire(import.meta.url)

/** 解析 playwright-core（仓库内或全局）。 */
function loadPlaywright() {
  const here = path.dirname(fileURLToPath(import.meta.url))
  const candidates = [
    'playwright-core',
    path.join(here, '../../e2e/node_modules/playwright-core'),
    path.join(here, '../node_modules/playwright-core'),
    path.join(homedir(), '.cache/ms-playwright/node_modules/playwright-core')
  ]
  for (const c of candidates) {
    try { return require(c) } catch { /* continue */ }
  }
  console.error('[e2e] playwright-core 未找到')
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

async function token() {
  if (process.env.MAAS_TOKEN) return process.env.MAAS_TOKEN
  const res = await fetch(`${WEB}/api/v1/auth/token`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: 'admin' })
  })
  const body = await res.json()
  if (!body.token) throw new Error('登录失败: ' + JSON.stringify(body).slice(0, 120))
  return body.token
}

function chromiumPath() {
  if (process.env.PW_CHROMIUM) return process.env.PW_CHROMIUM
  const base = path.join(homedir(), '.cache/ms-playwright')
  for (const dir of ['chromium-1169', 'chromium_headless_shell-1169']) {
    const p = path.join(base, dir, 'chrome-linux/chrome')
    if (existsSync(p)) return p
  }
  return undefined
}

async function main() {
  const t = await token()
  const browser = await chromium.launch({ executablePath: chromiumPath(), args: ['--no-sandbox'] })
  const ctx = await browser.newContext({ viewport: { width: 1600, height: 1000 }, locale: 'zh-CN' })
  await ctx.addInitScript(([tok]) => {
    localStorage.setItem('maas.token', tok)
    localStorage.setItem('maas.user', 'admin')
    localStorage.setItem('maas.tenant', '0')
    localStorage.setItem('maas.remember', 'true')
    localStorage.setItem('app-locale', 'zh-CN')
  }, [t])
  const page = await ctx.newPage()
  page.on('pageerror', (e) => failures.push('pageerror:' + e.message))

  await page.goto(`${WEB}/images`, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(1500)
  await page.locator('.tabs__item', { hasText: '构建任务' }).first().click()
  await page.waitForTimeout(1200)

  // 1) 列集合
  const headers = (await page.locator('thead th').allInnerTexts()).map((s) => s.trim())
  for (const h of ['规约', '基础镜像', '构建器', '状态', '进度', '操作']) {
    check(`列·${h}`, headers.includes(h), headers.join(','))
  }

  const rows = page.locator('tbody tr')
  const n = await rows.count()
  if (n === 0) {
    check('构建列表·空态', (await page.locator('body').innerText()).includes('暂无构建任务'))
    await page.screenshot({ path: path.join(OUT, 'build-list.png'), fullPage: true })
    await browser.close()
    if (failures.length) { console.error(`[e2e] FAILED (${failures.length}): ${failures.join(', ')}`); process.exit(1) }
    console.log('[e2e] ALL PASS (no rows; 列集合已校验)')
    return
  }
  const first = rows.first()

  // 2) 规约列：规约名或“临时规约”；构建 ID 热点
  const firstText = await first.innerText()
  check('规约列·含规约名或临时规约', /临时规约/.test(firstText) || (await first.locator('button.link').count()) > 0)
  const idHot = first.locator('button.link', { hasText: '#' })
  check('规约列·构建ID热点', (await idHot.count()) > 0, firstText.split('\n').slice(0, 3).join(' | '))
  if (await idHot.count()) {
    const href = await idHot.first().getAttribute('title')
    check('构建ID热点·语义(可点)', href !== null)
  }

  // 3) 基础镜像列：来源徽标（本地仓/公网）
  const origin = page.locator('tbody tr .origin-badge')
  check('基础镜像·来源徽标存在', (await origin.count()) > 0)
  if (await origin.count()) {
    const label = (await origin.first().innerText()).trim()
    check('基础镜像·来源徽标取值', ['本地仓', '公网'].includes(label), label)
  }

  // 4) 构建器列：双行气泡（构建器/节点）
  const chips = first.locator('.build-chip')
  check('构建器·双行气泡', (await chips.count()) >= 1, String(await chips.count()))

  // 5) 操作区：日志预览 + 详情 + ⋯
  const actions = first.locator('.row-actions')
  check('操作·日志预览', (await actions.locator('button.link', { hasText: '日志预览' }).count()) > 0)
  check('操作·详情', (await actions.locator('button.link', { hasText: '详情' }).count()) > 0)
  const more = actions.locator('.dropdown__trigger')
  check('操作·更多(⋯)', (await more.count()) > 0)
  if (await more.count()) {
    await more.first().click()
    await page.waitForTimeout(300)
    const menu = page.locator('.dropdown__panel')
    check('更多菜单·含复制构建 ID', (await menu.innerText()).includes('复制构建 ID'))
    await page.keyboard.press('Escape')
    await page.waitForTimeout(200)
  }

  // 6) 日志预览打开对话框并可关闭
  await actions.locator('button.link', { hasText: '日志预览' }).first().click()
  await page.waitForTimeout(1000)
  const dialog = page.locator('.dialog')
  check('日志预览·对话框', (await dialog.count()) > 0)
  if (await dialog.count()) {
    check('日志预览·含关闭按钮', (await dialog.locator('button', { hasText: '关闭' }).count()) > 0)
    check('日志预览·含复制按钮', (await dialog.locator('.dialog__icon-btn').count()) > 0)
    await dialog.locator('button', { hasText: '关闭' }).first().click()
    await page.waitForTimeout(300)
  }

  await page.screenshot({ path: path.join(OUT, 'build-list.png'), fullPage: true })
  await browser.close()
  console.log(`\n[e2e] screenshot dir: ${OUT}`)
  if (failures.length) {
    console.error(`[e2e] FAILED (${failures.length}): ${failures.join(', ')}`)
    process.exit(1)
  }
  console.log('[e2e] ALL PASS')
}

main().catch((e) => { console.error('[e2e] error:', e); process.exit(1) })
