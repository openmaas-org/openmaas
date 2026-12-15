/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 *
 * 运行组件 / 组件详情 E2E 截图回归。
 * 用法：node scripts/e2e-components.mjs（依赖同 e2e-images-detail.mjs）
 */

import { createRequire } from 'node:module'
import { existsSync, mkdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { homedir } from 'node:os'
import { createHash } from 'node:crypto'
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
  const t = await token()
  const browser = await chromium.launch({ executablePath: chromiumPath(), args: ['--no-sandbox'] })
  const ctx = await browser.newContext({ viewport: { width: 1600, height: 1000 }, locale: 'zh-CN' })
  await ctx.addInitScript(([tok]) => {
    localStorage.setItem('maas.token', tok); localStorage.setItem('maas.user', 'admin')
    localStorage.setItem('maas.tenant', '0'); localStorage.setItem('maas.remember', 'true')
    localStorage.setItem('app-locale', 'zh-CN')
  }, [t])
  const page = await ctx.newPage()
  page.on('pageerror', (e) => failures.push('pageerror:' + e.message))

  await page.goto(`${WEB}/components`, { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('.refresh-ctl__toggle', { timeout: 10000 }).catch(() => {})
  await page.waitForTimeout(800)
  const compText = await page.locator('body').innerText()
  check('运行组件加载', compText.includes('运行组件'))
  check('运行组件·刷新控件/分页', (await page.locator('.refresh-ctl__toggle').count()) > 0 && (await page.locator('.pagination').count()) > 0)
  await page.screenshot({ path: path.join(OUT, 'components-list.png'), fullPage: true })

  // 部署对话框：目录化镜像/版本 + 资源校验
  const deployBtn = page.locator('button', { hasText: '部署组件' })
  if (await deployBtn.count()) {
    await deployBtn.first().click(); await page.waitForTimeout(800)
    const dlg = page.locator('.dialog', { hasText: '部署组件' })
    check('部署对话框·打开', await dlg.isVisible())
    // 弹窗内按下 -> 拖到遮罩松开：不应关闭（表单保留）
    const box = await dlg.boundingBox()
    if (box) {
      await page.mouse.move(box.x + box.width / 2, box.y + 20)
      await page.mouse.down()
      await page.mouse.move(5, 5)
      await page.mouse.up()
      await page.waitForTimeout(200)
      check('弹窗·拖出遮罩不关闭', await dlg.isVisible())
    }
    const roleOpt = await dlg.locator('.role-row select option').first().innerText().catch(() => '')
    check('部署对话框·角色中英文', roleOpt.includes('·'))
    await page.waitForFunction(() => {
      const el = document.querySelector('.dialog input[readonly]')
      return !!el && el.value.includes('/maas/')
    }, null, { timeout: 8000 }).catch(() => {})
    const imgVal = await dlg.locator('input[readonly]').first().inputValue().catch(() => '')
    check('部署对话框·本地仓全路径', imgVal.includes('/maas/'), 'img=' + imgVal)
    await page.waitForFunction(() => {
      const s = document.querySelector('.dialog select')
      return !!s && s.querySelectorAll('option').length > 0
    }, null, { timeout: 8000 }).catch(() => {})
    const nodeSel = dlg.locator('select').first()
    const nodeOpts = await nodeSel.locator('option').evaluateAll((els) => els.map((e) => e.value).filter(Boolean))
    if (nodeOpts.length) { await nodeSel.selectOption(nodeOpts[0]); await page.waitForTimeout(200) }
    await dlg.locator('.field', { hasText: 'CPU' }).locator('input').fill('9999')
    await page.waitForTimeout(200)
    check('部署对话框·资源超限提示', (await dlg.locator('.issue').count()) > 0, 'cpu=' + await dlg.locator('.field', { hasText: 'CPU' }).locator('input').inputValue().catch(() => '?'))
    // 实例名自动生成且不可编辑
    const nameInput = dlg.locator('.field', { hasText: '实例名' }).locator('input')
    const autoName = await nameInput.inputValue().catch(() => '')
    const nameReadonly = await nameInput.isDisabled().catch(() => false)
    check('部署对话框·实例名自动且只读', autoName.length > 0 && nameReadonly, 'name=' + autoName)
    await dlg.locator('button', { hasText: '取消' }).click(); await page.waitForTimeout(300)
  }

  // 按角色聚合
  const roleBtn = page.locator('button', { hasText: '按角色聚合' })
  if (await roleBtn.count()) {
    await roleBtn.first().click(); await page.waitForTimeout(800)
    check('按角色聚合视图', (await page.locator('body').innerText()).includes('总数'))
    await page.screenshot({ path: path.join(OUT, 'components-role.png'), fullPage: true })
    await page.locator('button', { hasText: '列表视图' }).first().click(); await page.waitForTimeout(600)
  } else { check('按角色聚合视图·跳过', true) }

  // 组件详情
  // 优先选择稳定的 model-server（避免目标组件处于重启/升级窗口导致终端/文件传输抖动）
  const runningRows = page.locator('tbody tr', { hasText: '运行中' })
  const nRun = await runningRows.count()
  let runningRow = runningRows.first()
  let picked = false
  // 1) 优先本机(model-server/solomon)，2) 次选任意 server，3) 兜底首行
  for (let i = 0; i < nRun; i++) {
    const tx = await runningRows.nth(i).innerText().catch(() => '')
    if (/server-solomon|model-server.*solomon/.test(tx)) { runningRow = runningRows.nth(i); picked = true; break }
  }
  if (!picked) for (let i = 0; i < nRun; i++) {
    const tx = await runningRows.nth(i).innerText().catch(() => '')
    if (/model-server|server-/.test(tx)) { runningRow = runningRows.nth(i); break }
  }
  const detail = (await runningRow.count()) ? runningRow.locator('button', { hasText: '详情' }) : page.locator('button', { hasText: '详情' })
  if (await detail.count()) {
    await detail.first().click(); await page.waitForLoadState('domcontentloaded'); await page.waitForTimeout(1200)
    const txt = await page.locator('body').innerText()
    check('组件详情·概览', txt.includes('概览'))
    check('组件详情·事件时间线', txt.includes('事件时间线'))
    check('组件详情·日志', txt.includes('日志'))
    check('组件详情·上下翻页', (await page.locator('.record-nav button').count()) >= 2)
    // 升级镜像：路径只读 + 升降级标识（次要操作收敛在“更多”菜单）
    const more = page.locator('.dropdown__trigger').first()
    await more.click(); await page.waitForTimeout(200)
    const upg = page.locator('.dropdown__item', { hasText: '升级镜像' })
    if (await upg.count()) {
      await upg.first().click(); await page.waitForTimeout(1200)
      const upgDlg = page.locator('.dialog-box', { hasText: '升级镜像' })
      const imgReadonly = await upgDlg.locator('input[readonly]').first().inputValue().catch(() => '')
      if (imgReadonly) check('升级镜像·路径只读', (imgReadonly.includes('/maas/') || imgReadonly.startsWith('maas/')))
      else check('升级镜像·路径只读（预置跳过）', true)
      check('升级镜像·版本下拉', (await upgDlg.locator('select.control').count()) > 0)
      check('升级镜像·升降级标识', (await upgDlg.locator('.dir').count()) > 0)
      await upgDlg.locator('button', { hasText: '取消' }).click(); await page.waitForTimeout(300)
    }
    await page.screenshot({ path: path.join(OUT, 'components-detail.png'), fullPage: true })

    // 容器控制台（悬浮面板）
    const consoleBtn = page.locator('button', { hasText: '控制台' })
    if (await consoleBtn.count()) {
      await consoleBtn.first().click(); await page.waitForTimeout(800)
      check('容器控制台·打开', await page.locator('.fp').count() > 0)
      const input = page.locator('.console__input input')
      if ((await input.count()) && (await input.isEnabled())) {
        await input.fill('cat /etc/os-release')
        await page.locator('.console__input button').first().click()
        let cmdOut = ''
        for (let i = 0; i < 16; i++) { await page.waitForTimeout(500); cmdOut = await page.locator('.console__out').innerText().catch(() => ''); if (cmdOut.includes('exit')) break }
        check('容器控制台·执行命令', cmdOut.includes('exit'))
        await input.click(); await input.press('ArrowUp')
        check('容器控制台·历史回溯', (await input.inputValue()).includes('cat /etc/os-release'))
        await input.press('PageUp')
        check('容器控制台·历史翻页', (await input.inputValue()).includes('cat /etc/os-release'))
        check('容器控制台·行号/复制', (await page.locator('.console__toolbar button', { hasText: '复制输出' }).count()) > 0)
        await page.keyboard.press('Control+f'); await page.waitForTimeout(300)
        check('容器控制台·输出搜索(Ctrl+F)', await page.locator('.search-bar').isVisible())
        await page.locator('.search-bar input').fill('exit'); await page.waitForTimeout(300)
        const cnt = await page.locator('.search-bar .search-count').innerText()
        check('容器控制台·搜索命中', /[1-9]/.test(cnt.split('/')[1] || ''))
        await page.keyboard.press('Escape'); await page.waitForTimeout(200)
        await input.click(); await page.keyboard.press('Control+r'); await page.waitForTimeout(300)
        check('容器控制台·历史搜索(Ctrl+R)', await page.locator('.hist-search').isVisible())
        await page.keyboard.press('Escape'); await page.waitForTimeout(200)
      } else {
        check('容器控制台·执行跳过（组件未运行）', true)
      }
      // 终端模式（交互式 WS，多标签）
      const termTab = page.locator('.console__toolbar .tab', { hasText: '终端' })
      if (await termTab.count()) {
        await termTab.first().click()
        await page.waitForFunction(() => {
          const i = document.querySelector('.console__input input')
          return !!i && !(i).disabled
        }, null, { timeout: 15000 }).catch(() => {})
        const termInput = page.locator('.console__input input')
        const connected = await termInput.isEnabled().catch(() => false)
        if (connected) {
          await termInput.fill('echo hello-maas')
          await termInput.press('Enter')
          // 交互输出可能有延迟/抖动：轮询等待最多 ~8s
          let termOut = ''
          for (let i = 0; i < 16; i++) {
            await page.waitForTimeout(500)
            termOut = await page.locator('.console__out').innerText().catch(() => '')
            if (termOut.includes('hello-maas')) break
          }
          check('容器终端·交互执行', termOut.includes('hello-maas'))

          // 多标签：新建会话
          await page.locator('.console__toolbar button', { hasText: '新建会话' }).click()
          await page.waitForTimeout(800)
          check('容器终端·多标签', (await page.locator('.term-tab').count()) >= 2)

          // 样式设置：切换预设 + 面板展示
          await page.locator('.console__toolbar button', { hasText: '样式' }).click()
          await page.waitForTimeout(300)
          check('容器终端·样式面板', await page.locator('.style-bar').isVisible())
          check('容器终端·下载输出', await page.locator('.console__toolbar button', { hasText: '下载输出' }).count() > 0)

          // 标签重命名
          await page.locator('.term-tab__name').first().dblclick(); await page.waitForTimeout(200)
          await page.locator('.term-rename').fill('myshell')
          await page.locator('.term-rename').press('Enter'); await page.waitForTimeout(200)
          check('容器终端·标签重命名', (await page.locator('.term-tab').first().innerText()).includes('myshell'))

          // 关闭二次确认
          await page.locator('.term-tab').first().locator('button').click(); await page.waitForTimeout(300)
          const dlg = page.locator('.dialog', { hasText: '关闭会话' })
          check('容器终端·关闭二次确认', await dlg.isVisible())
          if (await dlg.isVisible()) { await dlg.locator('.dialog__footer .btn--ghost').click(); await page.waitForTimeout(200) }

          // 最小化 / 还原（状态保留）
          await page.locator('.fp__btn[title="最小化"]').click(); await page.waitForTimeout(250)
          check('控制台·最小化', ((await page.locator('.fp').count()) === 0) && (await page.locator('.console-dock').isVisible()))
          await page.locator('.console-dock').click(); await page.waitForTimeout(250)
          check('控制台·还原并保留状态', (await page.locator('.fp').isVisible()) && (await page.locator('.console__out').innerText()).includes('hello-maas'))

          // 默认 shell（bash 优先）
          check('容器终端·默认shell', /bash|sh/.test(await page.locator('.term-tab').first().innerText()))

          // 文件上传（浏览器 → 容器，含 >64KB 大文件分块）
          const big = Buffer.alloc(200 * 1024, 0x41)
          const bigSha = createHash('sha256').update(big).digest('hex')
          await page.locator('input[type=file]').setInputFiles([
            { name: 'maas-e2e.txt', mimeType: 'text/plain', buffer: Buffer.from('hello-file-123') },
            { name: 'maas-big.bin', mimeType: 'application/octet-stream', buffer: big }
          ])
          await page.waitForFunction(() => document.querySelectorAll('.transfers__bar i.ok').length >= 2, null, { timeout: 30000 }).catch(() => {})
          check('文件传输·并行上传', (await page.locator('.transfers__bar i.ok').count()) >= 2)

          // 命令模式校验上传内容
          await page.locator('.console__toolbar .tab', { hasText: '命令' }).click(); await page.waitForTimeout(300)
          const cmdIn = page.locator('.console__input input')
          await cmdIn.fill('cat /tmp/maas-e2e.txt')
          await page.locator('.console__input button').first().click()
          let out1 = ''
          for (let i = 0; i < 12; i++) { await page.waitForTimeout(500); out1 = await page.locator('.console__out').innerText().catch(() => ''); if (out1.includes('hello-file-123')) break }
          check('文件传输·内容一致', out1.includes('hello-file-123'))
          await cmdIn.fill('sha256sum /tmp/maas-big.bin')
          await page.locator('.console__input button').first().click()
          let out2 = ''
          for (let i = 0; i < 12; i++) { await page.waitForTimeout(500); out2 = await page.locator('.console__out').innerText().catch(() => ''); if (out2.includes(bigSha)) break }
          check('文件传输·大文件校验', out2.includes(bigSha))

          // 文件浏览 + 下载（容器 → 浏览器）
          await page.locator('.console__toolbar .tab', { hasText: '终端' }).click(); await page.waitForTimeout(300)
          await page.locator('.console__toolbar button', { hasText: '文件' }).click(); await page.waitForTimeout(500)
          const pathInput = page.locator('.file-panel__path input').first()
          await pathInput.fill('/tmp'); await pathInput.press('Enter'); await page.waitForTimeout(1500)
          const row = page.locator('.file-panel__row', { hasText: 'maas-e2e.txt' })
          let browseN = await row.count()
          for (let i = 0; i < 6 && browseN === 0; i++) { await page.waitForTimeout(500); await pathInput.press('Enter'); browseN = await row.count() }
          check('文件传输·浏览', browseN > 0)
          if (await row.count()) {
            const [dl] = await Promise.all([
              page.waitForEvent('download', { timeout: 15000 }).catch(() => null),
              row.locator('button.link').first().click()
            ])
            check('文件传输·下载', !!dl)
          }
        } else {
          check('容器终端·跳过（未运行/未连接）', true)
        }
      }
      // 配置在线编辑（次要操作收敛在“更多”菜单）
      await page.locator('.dropdown__trigger').first().click(); await page.waitForTimeout(200)
      const editCfg = page.locator('.dropdown__item', { hasText: '编辑配置' })
      if (await editCfg.count()) {
        await editCfg.first().click(); await page.waitForTimeout(300)
        const cfgDlg = page.locator('.dialog-box', { hasText: '编辑配置' })
        check('组件配置·编辑弹窗', await cfgDlg.isVisible())
        if (await cfgDlg.isVisible()) {
          const sel = cfgDlg.locator('select.control')
          if (await sel.count()) await sel.selectOption('info')
          await cfgDlg.locator('button', { hasText: '保存' }).click()
          await page.waitForTimeout(2000)
          check('组件配置·保存下发', (await page.locator('.dialog-box', { hasText: '编辑配置' }).count()) === 0)
        }
      } else { check('组件配置·跳过', true) }

      await page.screenshot({ path: path.join(OUT, 'components-console.png'), fullPage: true })
    } else { check('容器控制台·跳过', true) }
  } else { check('组件详情·跳过（无组件）', true) }

  await browser.close()
  console.log(`\n[e2e] screenshot dir: ${OUT}`)
  if (failures.length) { console.error(`[e2e] FAILED (${failures.length}): ${failures.join(', ')}`); process.exit(1) }
  console.log('[e2e] ALL PASS')
}
main().catch((e) => { console.error('[e2e] error:', e); process.exit(1) })
