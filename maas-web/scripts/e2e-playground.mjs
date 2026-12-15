/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 *
 * 模型体验 Phase 1 E2E：入口、服务详情、ChatClient、MediaGen 入口、额度、审计。
 * 用法：MAAS_PASS=<password> node scripts/e2e-playground.mjs
 */
import { createRequire } from 'node:module'
import { execFileSync } from 'node:child_process'
import { existsSync, mkdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { homedir } from 'node:os'
import path from 'node:path'

const require = createRequire(import.meta.url)
function loadPlaywright() {
  const here = path.dirname(fileURLToPath(import.meta.url))
  for (const c of ['playwright-core', path.join(here, '../../tmp/opencode/shots/node_modules/playwright-core'),
    path.join(homedir(), 'tmp/opencode/shots/node_modules/playwright-core')]) {
    try { return require(c) } catch { /* next */ }
  }
  console.error('[e2e] playwright-core 未找到')
  process.exit(2)
}
const { chromium } = loadPlaywright()
const WEB = process.env.MAAS_WEB_URL || 'http://localhost:5173'
const API = process.env.MAAS_API_URL || 'http://localhost:18080'
const OUT = path.join(process.cwd(), 'tmp/e2e')
mkdirSync(OUT, { recursive: true })
const failures = []
const check = (name, ok, detail = '') => {
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ' :: ' + detail : ''}`)
  if (!ok) failures.push(name)
}

async function token() {
  if (process.env.MAAS_TOKEN) return process.env.MAAS_TOKEN
  const res = await fetch(`${API}/api/v1/auth/token`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      username: process.env.MAAS_USER || 'admin',
      password: process.env.MAAS_PASS || 'admin'
    })
  })
  const body = await res.json()
  if (!body.token) throw new Error(body.message || '登录失败')
  return body.token
}

function chromiumPath() {
  if (process.env.PW_CHROMIUM) return process.env.PW_CHROMIUM
  const base = path.join(homedir(), '.cache/ms-playwright')
  for (const d of ['chromium-1169', 'chromium_headless_shell-1169']) {
    const p = path.join(base, d, 'chrome-linux/chrome')
    if (existsSync(p)) return p
  }
}

function redisAvailable() {
  try {
    execFileSync('docker', ['exec', 'maas-redis', 'redis-cli', 'PING'], { stdio: 'ignore' })
    return true
  } catch {
    return false
  }
}

function localDate() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

async function main() {
  const t = await token()
  const browser = await chromium.launch({ executablePath: chromiumPath(), args: ['--no-sandbox'] })
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 1000 }, locale: 'zh-CN', permissions: ['clipboard-read', 'clipboard-write'] })
  await ctx.addInitScript(([tok]) => {
    localStorage.setItem('maas.token', tok)
    localStorage.setItem('maas.user', 'admin')
    localStorage.setItem('maas.tenant', '0')
    localStorage.setItem('maas.remember', 'true')
    localStorage.setItem('app-locale', 'zh-CN')
    localStorage.setItem('theme-mode', 'light')
  }, [t])
  const page = await ctx.newPage()
  const pageErrors = []
  page.on('pageerror', (e) => pageErrors.push(e.message))

  // 统一入口
  await page.goto(`${WEB}/playground`, { waitUntil: 'networkidle', timeout: 30000 })
  await page.waitForTimeout(500)
  check('Playground 打开', (await page.locator('.service-card').count()) > 0)
  check('卡片调试入口', (await page.locator('.debug-btn').count()) > 0)
  check('默认筛选可用', (await page.locator('.filter-dropdown__trigger').nth(1).innerText()).includes('可用'))
  await page.screenshot({ path: path.join(OUT, 'playground.png'), fullPage: true })

  // 切换全部，验证服务目录
  await page.locator('.filter-dropdown__trigger').nth(1).click()
  await page.locator('.filter-dropdown__option', { hasText: '全部' }).click()
  await page.waitForTimeout(400)
  const allCards = await page.locator('.service-card').count()
  check('服务目录全部视图', allCards > 1, 'cards=' + allCards)

  // 服务详情 + API 示例
  const imagegenCard = page.locator('.service-card', { hasText: '图像生成' }).first()
  await imagegenCard.locator('.service-title-link').click()
  await page.waitForTimeout(500)
  check('服务详情打开', page.url().includes('/playground/service/'))
  check('API 示例展示', (await page.locator('text=API 示例').count()) > 0)
  check('curl 示例展示', (await page.locator('.code').innerText()).includes('/api/v1/imagegen/generations'))
  await page.locator('button', { hasText: 'API 调试' }).first().click()
  await page.waitForTimeout(500)
  check('API 调试台打开', page.url().includes('/playground/debug/'))
  check('API 调试请求参数', (await page.locator('text=请求参数').count()) > 0)
  check('API 调试示例', (await page.locator('text=完整可运行示例').count()) > 0)
  await page.locator('button', { hasText: '详细模式' }).click()
  await page.waitForTimeout(200)
  check('网络详细模式', (await page.locator('text=网络').count()) > 0 && (await page.locator('text=暂无请求记录').count()) > 0)
  const widthValue = await page.locator('.param-grid .field', { hasText: 'width' }).locator('input').inputValue().catch(() => '')
  const stepsValue = await page.locator('.param-grid .field', { hasText: 'steps' }).locator('input').inputValue().catch(() => '')
  check('调试图像默认 512', widthValue === '512', 'width=' + widthValue)
  check('调试图像步数 4/8', ['4', '8'].includes(stepsValue), 'steps=' + stepsValue)
  check('调试变体可选', (await page.locator('select').nth(1).locator('option').count()) > 0)
  check('下载按钮图标', (await page.locator('button[title="下载脚本"] svg').count()) > 0)
  const imageScript = await page.locator('.code').innerText()
  check('示例含 MAAS_URL', imageScript.includes('export MAAS_URL'))
  check('示例含 Token 获取', imageScript.includes('MAAS_TOKEN') && imageScript.includes('/auth/token'))
  check('示例无 uuidgen 依赖', imageScript.includes('IDEMPOTENCY_KEY') && !imageScript.includes('uuidgen'))
  await page.locator('.segmented button', { hasText: '容器内' }).click()
  await page.waitForTimeout(200)
  check('容器内地址切换', (await page.locator('.code').innerText()).includes('http://maas-gateway:8080'))
  await page.locator('.segmented button', { hasText: 'Python' }).click()
  await page.waitForTimeout(200)
  check('Python 示例切换', (await page.locator('.code').innerText()).includes('requests.post'))
  await page.locator('button[title="复制写入 /tmp 命令"]').click()
  await page.waitForTimeout(200)
  const writeCommand = await page.evaluate(() => navigator.clipboard.readText())
  check('写入 /tmp 命令', writeCommand.includes('cat > /tmp/api_debug.py') && writeCommand.includes('python3 /tmp/api_debug.py'))
  const downloadPromise = page.waitForEvent('download', { timeout: 5000 }).catch(() => null)
  await page.locator('button[title="下载脚本"]').click()
  check('脚本下载', !!(await downloadPromise))

  // MediaGenClient
  await page.goto(`${WEB}/playground/media-gen/imagegen`, { waitUntil: 'networkidle', timeout: 30000 })
  await page.waitForTimeout(400)
  check('MediaGenClient 打开', (await page.locator('.imagegen-page').count()) > 0)
  check('MediaGen 返回入口', (await page.locator('button', { hasText: '返回模型体验' }).count()) > 0)
  check('任务范围三档', (await page.locator('.task-scope__item').count()) === 3)
  check('卡片/列表切换', (await page.locator('.view-toggle__item').count()) === 2)
  check('过程快照开关', (await page.locator('.snapshot-option input[type="checkbox"]').count()) === 1)
  await page.locator('.snapshot-option input[type="checkbox"]').check()
  check('快照间隔与上限输入', (await page.locator('.snapshot-option__interval input').count()) === 2)
  check('快照预计张数', (await page.locator('.snapshot-option .field__hint').last().innerText()).includes('预计'))
  await page.locator('.snapshot-option input[type="checkbox"]').uncheck()
  await page.locator('.task-scope__item', { hasText: '全部历史' }).click()
  await page.waitForTimeout(300)
  await page.locator('.view-toggle__item').nth(1).click()
  await page.waitForTimeout(200)
  check('列表模式展示', (await page.locator('.task-table').count()) > 0)
  const listText = await page.locator('.task-table').innerText().catch(() => '')
  check('列表含任务字段', listText.includes('任务') && listText.includes('进度 / 耗时') && listText.includes('操作'))
  await page.locator('.view-toggle__item').nth(0).click()
  await page.waitForTimeout(200)
  const firstTask = page.locator('.task-card').first()
  const taskModel = await firstTask.locator('.task-card__model').innerText().catch(() => '')
  check('任务卡模型名称', taskModel.length > 0 && taskModel !== '—', 'model=' + taskModel)
  await firstTask.locator('.task-card__media').click()
  await page.waitForTimeout(300)
  check('任务预览可打开', (await page.locator('.preview-dialog').count()) > 0)
  const previewStart = await page.locator('.preview__counter').innerText().catch(() => '')
  for (let i = 0; i < 12; i++) {
    const next = page.locator('.preview__nav--next')
    if (await next.isDisabled().catch(() => true)) break
    await next.click()
    await page.waitForTimeout(80)
  }
  const previewAfter = await page.locator('.preview__counter').innerText().catch(() => '')
  check('任务预览可跨分页', previewStart !== previewAfter, `${previewStart} -> ${previewAfter}`)
  await page.locator('.preview-dialog__controls button').last().click().catch(() => {})
  await page.waitForTimeout(200)

  // ChatClient：取任意 chat 服务，验证平台会话 UI
  const services = await (await fetch(`${API}/api/v1/model-services`, {
    headers: { Authorization: `Bearer ${t}` }
  })).json()
  const chat = (services.data || []).find((s) => s.capability === 'chat')
  if (chat) {
    const endpointId = chat.metadata.endpointId
    await page.goto(`${WEB}/playground/chat/${endpointId}?name=${encodeURIComponent(chat.displayName)}`, {
      waitUntil: 'networkidle', timeout: 30000
    })
    await page.waitForTimeout(500)
    check('ChatClient 打开', (await page.locator('.chat').count()) > 0)
    check('ChatClient 平台会话', (await page.locator('text=平台会话').count()) > 0)
    check('ChatClient 无 API Key 输入', (await page.locator('input[placeholder*="API Key"]').count()) === 0)
    await page.goto(`${WEB}/playground/debug/${encodeURIComponent(chat.serviceId)}`, { waitUntil: 'networkidle', timeout: 30000 })
    await page.waitForTimeout(400)
    check('Chat API 调试台', (await page.locator('text=SSE 流式').count()) > 0)
    const chatTokens = await page.locator('.param-grid .field', { hasText: 'max_tokens' }).locator('input').inputValue().catch(() => '')
    check('Chat 调试默认 512 tokens', chatTokens === '512', 'tokens=' + chatTokens)
    check('Chat API 示例', (await page.locator('body').innerText()).includes('/inference/console/chat'))
    check('Chat 示例含 Token 步骤', (await page.locator('.code').innerText()).includes('/auth/token'))
    await page.locator('select').first().selectOption('apiKey')
    await page.waitForTimeout(200)
    check('API Key 模式示例', (await page.locator('.code').innerText()).includes('ENDPOINT_API_KEY'))

    // SSE 回归：用本地可控流验证不会重复消费 response.body（避免 getReader locked）
    await page.route('**/api/v1/inference/console/chat', async (route) => {
      const body = [
        'data: {"choices":[{"delta":{"content":"你好"}}]}', '',
        'data: {"choices":[{"delta":{"content":"，流式正常"}}]}', '',
        'data: [DONE]', ''
      ].join('\n')
      await route.fulfill({
        status: 200,
        headers: { 'Content-Type': 'text/event-stream', 'X-Trace-Id': 'e2e-sse-trace' },
        body
      })
    })
    await page.locator('select').first().selectOption('platform')
    await page.locator('textarea.control').nth(1).fill('SSE E2E')
    await page.locator('button.btn--primary', { hasText: '发送' }).click()
    await page.waitForTimeout(600)
    check('SSE 流式输出', (await page.locator('pre.output').innerText()).includes('流式正常'))
    check('SSE 无 getReader 错误', !(await page.locator('.error').allTextContents()).some((x) => x.includes('getReader')))
    await page.unroute('**/api/v1/inference/console/chat')

    // 额度：仅本机 maas-redis 可用时设置计数并验证 429
    if (redisAvailable()) {
      const key = `maas:console:usage:0:admin:${localDate()}`
      execFileSync('docker', ['exec', 'maas-redis', 'redis-cli', 'HSET', key, 'request', '500'], { stdio: 'ignore' })
      execFileSync('docker', ['exec', 'maas-redis', 'redis-cli', 'EXPIRE', key, '600'], { stdio: 'ignore' })
      const res = await fetch(`${API}/api/v1/inference/console/chat`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${t}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({ endpointId, messages: [{ role: 'user', content: 'quota-test' }], stream: false })
      })
      check('体验额度超限 429', res.status === 429, 'status=' + res.status)
      execFileSync('docker', ['exec', 'maas-redis', 'redis-cli', 'DEL', key], { stdio: 'ignore' })
    } else {
      check('体验额度超限 429·跳过（maas-redis 不可用）', true)
    }

    // 触发一次平台会话调用（失败也会写 start/fail 审计）
    await fetch(`${API}/api/v1/inference/console/chat`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${t}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ endpointId, messages: [{ role: 'user', content: 'audit-e2e' }], stream: false })
    })

    // 审计写入（一次正常/失败调用均有记录）
    const audit = await (await fetch(`${API}/api/v1/admin/audit-logs?resource=model-service&page=1&size=20`, {
      headers: { Authorization: `Bearer ${t}` }
    })).json()
    check('体验审计写入', (audit.data?.records || []).some((r) => r.resource === 'model-service'))
  } else {
    check('ChatClient·跳过（无 chat 服务）', true)
  }

  // 体验审计页面
  await page.goto(`${WEB}/admin/model-audit`, { waitUntil: 'networkidle', timeout: 30000 })
  await page.waitForTimeout(500)
  check('体验审计页面打开', (await page.locator('body').innerText()).includes('体验审计'))
  check('无页面异常', pageErrors.length === 0, pageErrors.join('; '))

  await browser.close()
  console.log(`\n[e2e] screenshot dir: ${OUT}`)
  if (failures.length) {
    console.error(`[e2e] FAILED (${failures.length}): ${failures.join(', ')}`)
    process.exit(1)
  }
  console.log('[e2e] ALL PASS')
}

main().catch((e) => {
  console.error('[e2e] error:', e)
  process.exit(1)
})
