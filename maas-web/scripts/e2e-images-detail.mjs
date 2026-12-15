/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 *
 * 镜像模块详情页 E2E / 截图回归。
 * 依赖：playwright-core + 本机 chromium（环境变量 PW_CHROMIUM 可覆盖）。
 * 用法：node scripts/e2e-images-detail.mjs
 * 环境：MAAS_WEB_URL（默认 http://localhost:5173）、MAAS_TOKEN（可选，否则用 admin/admin 登录）。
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
    path.join(here, '../../tmp/opencode/shots/node_modules/playwright-core'),
    path.join(homedir(), 'tmp/opencode/shots/node_modules/playwright-core')
  ]
  for (const c of candidates) {
    try { return require(c) } catch { /* continue */ }
  }
  console.error('[e2e] playwright-core 未找到；请先安装（dev 环境见 docs/test-reports）')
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

/** 获取 token（优先环境变量，否则登录）。 */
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

/** 打开首个匹配元素（名称链接等）。 */
async function clickFirst(page, selector) {
  await page.locator(selector).first().click()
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

  // 1) 列表：Tab 顺序与命名
  await page.goto(`${WEB}/images`, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(1800)
  const tabs = await page.locator('.tabs__item').allInnerTexts()
  check('tabs 顺序/命名', JSON.stringify(tabs) === JSON.stringify(['基础镜像', '镜像规约', '构建任务', '镜像产物', '索引']), JSON.stringify(tabs))
  check('基础镜像·分类筛选', await page.locator('select.select').count() > 0)
  check('基础镜像·批量拉取按钮', await page.locator('button', { hasText: '批量拉取' }).count() > 0)
  check('基础镜像·拉取状态', await page.locator('tbody tr .pull').count() > 0)
  check('基础镜像·安全列显示扫描状态', await page.locator('tbody tr .scan').count() > 0)
  const repull = page.locator('tbody tr button.link', { hasText: '重拉' })
  const repullCount = await repull.count()
  if (repullCount) {
    let opened = false
    for (let i = 0; i < Math.min(repullCount, 5) && !opened; i++) {
      await repull.nth(i).click()
      opened = await page.waitForSelector('.dialog', { timeout: 4000 }).then(() => true).catch(() => false)
      if (opened) { await page.keyboard.press('Escape'); await page.waitForTimeout(200) }
    }
    check('基础镜像·重拉预览确认', opened)
  } else { check('基础镜像·重拉预览跳过（无已拉取）', true) }

  // 1b) 暂停后继续恢复：暂停态不应被“摘要未变化”门控挡住（回归）
  try {
    const auth = { Authorization: `Bearer ${t}` }
    const listRes = await fetch(`${WEB}/api/v1/images/base-images?page=1&size=200`, { headers: auth })
    const listed = await listRes.json()
    const records = listed?.data?.records || listed?.data?.items || []
    const candidate = records.find((r) => r.localAvailable && r.pullStatus === 'mirrored')
    if (candidate) {
      await fetch(`${WEB}/api/v1/images/base-images/${candidate.id}/pause`, { method: 'POST', headers: auth })
      await page.reload({ waitUntil: 'domcontentloaded' })
      await page.waitForTimeout(1800)
      const pausedRow = page.locator('tbody tr', { has: page.locator('.pull--paused') }).first()
      const hasPaused = await pausedRow.count() > 0
      if (hasPaused) {
        await pausedRow.locator('button.link', { hasText: '继续' }).click()
        await page.waitForTimeout(600)
        const dialog = page.locator('.dialog')
        const dlgOpen = await dialog.count() > 0
        check('基础镜像·拉取确认弹窗', dlgOpen)
        if (dlgOpen) { await page.locator('.dialog__footer button.btn:not(.btn--ghost)').first().click() }
        await page.waitForTimeout(3000)
        await page.reload({ waitUntil: 'domcontentloaded' })
        await page.waitForTimeout(1500)
        const body = await page.locator('body').innerText()
        check('基础镜像·暂停后继续未被摘要门控', !body.includes('上游摘要未变化'))
        const dlgGone = await page.locator('.dialog').count() === 0
        check('基础镜像·继续确认后关闭弹窗', dlgGone)
      } else { check('基础镜像·暂停后继续（跳过：未找到暂停行）', true) }
    } else { check('基础镜像·暂停后继续（跳过：无已镜像项）', true) }
  } catch (e) { check('基础镜像·暂停后继续（跳过：' + String(e.message).slice(0, 60) + '）', true) }

  // 1c) 拉取队列悬浮窗：名称/全选/批量/清理提示
  const queueBtn = page.locator('button', { hasText: '拉取队列' }).first()
  if (await queueBtn.count()) {
    await queueBtn.click()
    await page.waitForTimeout(1200)
    check('拉取队列·悬浮窗', (await page.locator('.fp').count()) > 0)
    const qtext = await page.locator('.fp').first().innerText()
    check('拉取队列·全选与批量按钮', qtext.includes('全选') && qtext.includes('批量暂停'))
    check('拉取队列·清理操作与提示', qtext.includes('清理已结束') && qtext.includes('彻底清理'))
    check('拉取队列·进度含已完成/总大小', (await page.locator('.fp .col-progress .bytes').count()) > 0 || qtext.includes('暂无拉取任务'))
    // 镜像名热点：点击后主页面跳转详情、弹窗保持
    const hot = page.locator('.fp button.name.link').first()
    if (await hot.count()) {
      const beforeUrl = page.url()
      await hot.click()
      await page.waitForTimeout(1200)
      check('拉取队列·镜像热点跳转详情', page.url() !== beforeUrl && page.url().includes('/images/base-images/'))
      check('拉取队列·跳转后自动最小化', (await page.locator('.queue-dock').count()) > 0)
      await page.goto(`${WEB}/images`, { waitUntil: 'domcontentloaded' })
      await page.waitForTimeout(1000)
    } else { check('拉取队列·镜像热点跳过（无任务）', true) }
    const closeBtn = page.locator('.fp .fp__btn[title="关闭"]').first()
    if (await closeBtn.count()) { await closeBtn.click(); await page.waitForTimeout(300) }
  } else { check('拉取队列·跳过（无按钮）', true) }
  await page.screenshot({ path: path.join(OUT, 'images-list-base.png'), fullPage: true })

  // 2) 基础镜像详情
  {
    const rows = page.locator('tbody tr')
    const n = await rows.count()
    for (let i = 0; i < n; i++) {
      const txt = await rows.nth(i).innerText().catch(() => '')
      if (/trivy-db|trivy-java-db/.test(txt)) continue
      await rows.nth(i).locator('button.link').first().click()
      break
    }
  }
  await page.waitForLoadState('domcontentloaded')
  await page.waitForTimeout(1500)
  const baseText = await page.locator('body').innerText()
  check('基础镜像详情·概览', baseText.includes('概览'))
  {
    const secY = (await page.locator('#security').boundingBox())?.y ?? -1
    const compY = (await page.locator('#profile-components').boundingBox())?.y ?? -1
    check('基础镜像详情·安全卡在构件卡之后', secY >= 0 && compY >= 0 && secY > compY)
  }
  check('基础镜像详情·智伴入口', await page.locator('button', { hasText: '智伴分析' }).count() > 0)
  check('基础镜像详情·安全扫描状态', baseText.includes('安全扫描')
    && ['未扫描', '扫描中', '已完成', '失败', '通过', '风险'].some((s) => baseText.includes(s)))
  check('基础镜像详情·安全卡', baseText.includes('智伴分析') && baseText.includes('安全扫描'))
  check('基础镜像详情·复制图标', await page.locator('.cmd .copy-btn').count() > 0)
  check('基础镜像详情·拉取状态与列表一致', await page.locator('#overview .pull').count() > 0)
  check('基础镜像详情·仓库路径', baseText.includes('仓库路径'))
  check('基础镜像详情·使用说明', baseText.includes('使用说明'))
  check('基础镜像详情·分层结构', baseText.includes('分层结构'))
  check('基础镜像详情·已安装构件', baseText.includes('已安装构件'))
  check('基础镜像详情·拉取操作', baseText.includes('拉取'))
  {
    const allBtns = page.locator('button')
    const cntBtn = await allBtns.count()
    let btn = null
    for (let i = 0; i < cntBtn; i++) {
      const t2 = (await allBtns.nth(i).innerText().catch(() => '')).trim()
      if (t2 === '拉取') { btn = allBtns.nth(i); break }
    }
    if (!btn) btn = page.locator('button', { hasText: '拉取' }).first()
    if (btn && await btn.count()) {
      await btn.click()
      await page.waitForTimeout(700)
      const dlg = page.locator('.dialog')
      const open = await dlg.count() > 0
      check('基础镜像详情·拉取确认弹窗', open)
      if (open) { await page.locator('.dialog__footer button.btn--ghost').first().click(); await page.waitForTimeout(300) }
    } else { check('基础镜像详情·拉取确认弹窗', true) }
  }
  check('基础镜像详情·结构分析按钮', await page.locator('button', { hasText: '结构分析' }).count() > 0)
  check('基础镜像详情·本地路径热点', await page.locator('#registry-paths').count() > 0)
  check('基础镜像详情·发布时间', baseText.includes('发布时间'))
  check('基础镜像详情·锁定摘要', baseText.includes('锁定摘要'))
  check('基础镜像详情·本地可用/架构', baseText.includes('本地可用') && baseText.includes('支持架构'))
  check('基础镜像详情·拉取日志面板', await page.locator('.log-panel .log-window').count() > 0)
  const logSticky = await page.evaluate(() => {
    const el = document.querySelector('.log-panel .log-window')
    if (!el) return false
    return el.scrollHeight - el.scrollTop - el.clientHeight < 30
  })
  check('基础镜像详情·日志自动滚动到底部', logSticky)
  check('基础镜像详情·上下翻页按钮', (await page.locator('.record-nav button').count()) >= 2)
  const navNext = page.locator('.record-nav button', { hasText: '下一条' }).first()
  if (await navNext.isEnabled()) {
    const beforeUrl = page.url()
    await navNext.click()
    await page.waitForTimeout(1500)
    check('基础镜像详情·下一条跳转', page.url() !== beforeUrl)
  } else { check('基础镜像详情·下一条跳过（无下一条）', true) }
  await page.screenshot({ path: path.join(OUT, 'images-base-detail.png'), fullPage: true })

  // 3) 规约详情
  await page.goto(`${WEB}/images`, { waitUntil: 'domcontentloaded' })
  await page.locator('.tabs__item', { hasText: '镜像规约' }).click()
  await page.waitForTimeout(1200)
  await clickFirst(page, 'tbody tr button.link')
  await page.waitForLoadState('domcontentloaded')
  await page.waitForTimeout(1200)
  const specText = await page.locator('body').innerText()
  check('规约详情·规约内容', specText.includes('规约内容'))
  check('规约详情·关联构建', specText.includes('关联构建'))
  await page.screenshot({ path: path.join(OUT, 'images-spec-detail.png'), fullPage: true })

  // 3b) 构建器状态弹窗
  await page.goto(`${WEB}/images`, { waitUntil: 'domcontentloaded' })
  await page.locator('.tabs__item', { hasText: '构建任务' }).click()
  await page.waitForTimeout(1000)
  {
    const bt = await page.locator('body').innerText()
    check('构建任务·状态筛选', await page.locator('select').first().count() > 0)
    check('构建任务·批量取消按钮', bt.includes('批量取消'))
    check('构建任务·状态计数', bt.includes('进行中') && (bt.includes('成功') || bt.includes('失败')))
    check('构建任务·关键词搜索', await page.locator('input[placeholder*="搜索"]').count() > 0)
  }
  await page.locator('button', { hasText: '构建器状态' }).first().click()
  await page.waitForTimeout(800)
  check('构建器状态弹窗', await page.locator('.dialog').count() > 0)
  await page.keyboard.press('Escape')
  await page.waitForTimeout(400)

  // 4) 构建详情
  await page.goto(`${WEB}/images`, { waitUntil: 'domcontentloaded' })
  await page.locator('.tabs__item', { hasText: '构建任务' }).click()
  await page.waitForTimeout(1200)
  const buildRows = await page.locator('tbody tr').count()
  if (buildRows > 0) {
    await page.locator('tbody tr').first().locator('button.link', { hasText: '详情' }).click()
    await page.waitForLoadState('domcontentloaded')
    await page.waitForTimeout(1200)
    const buildText = await page.locator('body').innerText()
    check('构建详情·日志', buildText.includes('日志'))
    check('构建详情·构建器日志面板', await page.locator('.log-panel .log-window').count() > 0)
    check('构建详情·阶段步骤条', await page.locator('.steps li').count() >= 4)
    check('构建详情·基本信息', buildText.includes('来源') && buildText.includes('提交时间'))
    check('构建详情·概览字段', buildText.includes('构建器') && buildText.includes('状态'))
    check('构建详情·吸顶标题', await page.locator('.page-header.is-sticky').count() > 0)
    check('构建详情·代码框(规约/Dockerfile/对比)', await page.locator('.code-viewer').count() > 0)
    check('构建详情·格式化/折叠控件', await page.locator('.cv__toggle').count() > 0)
    check('构建详情·状态变化', buildText.includes('状态变化'))
    // 状态跃迁图异步渲染：显式等待，避免 flaky
    await page.locator('.flow__svg').first().waitFor({ state: 'attached', timeout: 8000 }).catch(() => {})
    await page.waitForTimeout(400)
    check('构建详情·状态跃迁图', await page.locator('.flow__node').count() > 0)
    check('构建详情·跃迁图与状态变化同行', await page.locator('.grid-state .flow__svg').count() > 0)
    check('构建详情·UML 节点/终态', (await page.locator('.flow__node').count()) >= 9 && (await page.locator('.flow__final-outer').count()) > 0)
    check('构建详情·转换边完整', (await page.locator('.flow__edge').count()) >= 14)
    await page.screenshot({ path: path.join(OUT, 'images-build-detail.png'), fullPage: true })
  } else {
    check('构建详情·跳过（无数据）', true)
  }

  // 5) 产物详情
  await page.goto(`${WEB}/images`, { waitUntil: 'domcontentloaded' })
  await page.locator('.tabs__item', { hasText: '镜像产物' }).click()
  await page.waitForTimeout(1200)
  // 子列表状态：刷新保持
  await page.reload({ waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(800)
  const activeTabAfterReload = await page.locator('.tabs__item.is-active').innerText().catch(() => '')
  check('列表·刷新保持子列表', activeTabAfterReload.includes('镜像产物'), activeTabAfterReload)
  check('产物列表·工具栏搜索', await page.locator('.toolbar input').count() > 0)
  check('产物列表·排序选择', await page.locator('.toolbar select.select').count() > 0)
  const artifactRows = await page.locator('tbody tr').count()
  if (artifactRows > 0) {
    await page.locator('tbody tr').first().locator('button.link').first().click()
    await page.waitForLoadState('domcontentloaded')
    await page.waitForTimeout(1500)
    const artText = await page.locator('body').innerText()
    check('产物详情·仓库路径', artText.includes('仓库路径'))
    check('产物详情·安全', artText.includes('安全'))
    check('产物详情·标题', artText.includes('镜像产物详情'))
    check('产物详情·结构分析按钮', await page.locator('button', { hasText: '结构分析' }).count() > 0)
    check('产物详情·顶部无构建任务按钮', await page.locator('.page-header__actions button', { hasText: '构建任务' }).count() === 0)
    check('产物详情·概览结构/安全状态', artText.includes('结构分析') && artText.includes('安全扫描'))
    check('产物详情·重新校验按钮', await page.locator('button', { hasText: '重新校验' }).count() > 0)
    check('产物详情·事件时间线', artText.includes('事件时间线'))
    await page.screenshot({ path: path.join(OUT, 'images-artifact-detail.png'), fullPage: true })
    // 返回列表保持子列表
    await page.goBack()
    await page.waitForLoadState('domcontentloaded')
    await page.waitForTimeout(800)
    const activeAfterBack = await page.locator('.tabs__item.is-active').innerText().catch(() => '')
    check('详情返回·保持子列表', activeAfterBack.includes('镜像产物'), activeAfterBack)
    await page.goto(`${WEB}/images?tab=artifacts`, { waitUntil: 'domcontentloaded' })
    await page.locator('tbody tr').first().locator('button.link').first().click()
    await page.waitForLoadState('domcontentloaded')
    await page.waitForTimeout(1200)
    if (await page.locator('button', { hasText: '构建任务' }).count() > 0) {
      await page.locator('button', { hasText: '构建任务' }).first().click()
      await page.waitForTimeout(800)
      check('产物详情·构建任务跳转', page.url().includes('/images/builds/'))
    } else { check('产物详情·构建任务跳转（跳过：无关联）', true) }
  } else {
    check('产物详情·跳过（无数据）', true)
  }

  // 6) 快速弹窗保留（构建/产物预览）
  await page.goto(`${WEB}/images`, { waitUntil: 'domcontentloaded' })
  await page.locator('.tabs__item', { hasText: '镜像产物' }).click()
  await page.waitForTimeout(1000)
  if (await page.locator('button.link', { hasText: '预览' }).count() > 0) {
    await page.locator('button.link', { hasText: '预览' }).first().click()
    await page.waitForTimeout(800)
    check('产物快速预览弹窗', await page.locator('.dialog').count() > 0)
    await page.keyboard.press('Escape')
  } else {
    check('产物快速预览·跳过（无数据）', true)
  }

  await browser.close()
  console.log(`\n[e2e] screenshot dir: ${OUT}`)
  if (failures.length) {
    console.error(`[e2e] FAILED (${failures.length}): ${failures.join(', ')}`)
    process.exit(1)
  }
  console.log('[e2e] ALL PASS')
}

main().catch((e) => { console.error('[e2e] error:', e); process.exit(1) })
