/* 推理 UI 实机回归：详情 Tab/深链、统计、版本、移动端、真流式对话、导出。 */
import { launch, token, checker, WEB, API, sleep } from '../lib/env.mjs'

const T = await token()
const { check, fails } = checker()
let endpointId = ''

/** 调用平台 API，返回 data。 */
async function api(path, init = {}) {
  const r = await fetch(`${API}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${T}`,
      ...(init.headers || {})
    }
  })
  const body = await r.json()
  if (body.code !== 0) throw new Error(`${path}: ${body.code} ${body.message}`)
  return body.data
}

async function createEndpoint() {
  const page = await api('/api/v1/base-models?page=1&size=200')
  const model = (page.records || []).find((m) => m.name?.includes('Qwen3-0.6B') && m.status === 'available')
  if (!model) throw new Error('未找到可用 Qwen3-0.6B 基模')
  const created = await api('/api/v1/inference-endpoints', {
    method: 'POST',
    body: JSON.stringify({
      name: `e2e-inference-ui-${Date.now()}`,
      baseModelId: model.id,
      engine: 'vllm',
      configJson: JSON.stringify({ max_model_len: 16384, max_tokens: 8192 })
    })
  })
  endpointId = String(created.id)
  if (!created.apiKeyOnce) throw new Error('创建端点未返回一次性 API Key')
  return created.apiKeyOnce
}

async function waitRunning() {
  for (let i = 0; i < 50; i++) {
    const it = await api(`/api/v1/inference-endpoints/${endpointId}`)
    if (it.status === 'running') return
    if (it.status === 'failed') throw new Error(`端点失败: ${it.errorMessage || 'unknown'}`)
    await sleep(3000)
  }
  throw new Error('端点启动超时')
}

async function cleanup() {
  if (!endpointId) return
  try {
    await api(`/api/v1/inference-endpoints/${endpointId}/stop`, { method: 'POST' })
  } catch { /* ignore */ }
  await sleep(2000)
  try {
    await api(`/api/v1/inference-instances/${endpointId}`, { method: 'DELETE' })
  } catch { /* ignore */ }
}

let browser
try {
  const apiKey = await createEndpoint()
  await waitRunning()

  browser = await launch()
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 1000 }, locale: 'zh-CN' })
  await ctx.addInitScript(([tok]) => {
    localStorage.setItem('maas.token', tok)
    localStorage.setItem('maas.user', 'admin')
    localStorage.setItem('maas.tenant', '0')
    localStorage.setItem('maas.remember', 'true')
    localStorage.setItem('app-locale', 'zh-CN')
  }, [T])
  const page = await ctx.newPage()
  const pageErrors = []
  page.on('pageerror', (e) => pageErrors.push(e.message))

  // 详情页 + 统计 + 版本
  await page.goto(`${WEB}/inference/${endpointId}`, { waitUntil: 'domcontentloaded' })
  await page.locator('.status-card').waitFor({ timeout: 15000 })
  check('详情状态卡可见', true)
  check('Tab 概览可见', await page.getByRole('tab', { name: '概览' }).isVisible())
  check('统计卡片可见', await page.locator('.stat-card').first().isVisible())
  check('推理参数区可见', await page.getByText('推理参数', { exact: true }).first().isVisible())
  check('鉴权模式默认 API Key', (await page.locator('.conn').filter({ hasText: '鉴权模式' }).locator('strong').innerText()).includes('API Key'))
  check('TTFT 卡片可见', await page.locator('.stat-card').filter({ hasText: 'TTFT' }).first().isVisible())

  await page.getByRole('tab', { name: '版本历史' }).click()
  await page.locator('.version-table').waitFor({ timeout: 10000 })
  check('版本历史包含创建记录', (await page.locator('.version-table').innerText()).includes('创建'))

  // 深链：日志
  await page.goto(`${WEB}/inference/${endpointId}?tab=logs`, { waitUntil: 'domcontentloaded' })
  await page.locator('.log-panel').waitFor({ timeout: 10000 })
  check('日志深链直接打开日志页签', true)
  await page.locator('.log-line').first().waitFor({ timeout: 10000 })
  const persistedLogs = await page.locator('.log-line').allInnerTexts()
  check('日志已持久化并回放', persistedLogs.length > 0, `lines=${persistedLogs.length}`)
  check('日志包含生命周期', persistedLogs.some((line) => line.includes('task accepted') || line.includes('[ready]')), persistedLogs.slice(-3).join(' | '))

  // 移动端版本卡片
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto(`${WEB}/inference/${endpointId}?tab=versions`, { waitUntil: 'domcontentloaded' })
  await page.locator('.version-row:not(.version-row--head)').first().waitFor({ timeout: 10000 })
  const columns = await page.locator('.version-row:not(.version-row--head)').first().evaluate(
    (el) => getComputedStyle(el).gridTemplateColumns.split(' ').filter(Boolean).length)
  check('移动端版本行单列', columns === 1, `columns=${columns}`)
  await page.setViewportSize({ width: 1440, height: 1000 })

  // 聊天：悬浮面板、端点选择、最小化/最大化、真流式、Markdown、导出、清空
  await page.goto(`${WEB}/inference/${endpointId}/chat`, { waitUntil: 'domcontentloaded' })
  await page.locator('.fp').waitFor({ timeout: 15000 })
  check('聊天以悬浮面板打开', await page.locator('.fp').isVisible())
  const endpointOptions = await page.locator('.chat__endpoint option').allInnerTexts()
  check('端点下拉显示端点地址', endpointOptions.some((text) => text.includes('inference.example.com:18010')), endpointOptions.join(' | '))
  check('端点摘要可见', (await page.locator('.chat__summary').innerText()).length > 0)
  check('输入框默认 3 行', (await page.locator('.chat__input').getAttribute('rows')) === '3')
  check('顶部区域吸顶', (await page.locator('.chat__top').evaluate((el) => getComputedStyle(el).position)) === 'sticky')

  await page.getByTitle('最小化').click()
  await page.locator('.chat-pill').waitFor({ timeout: 5000 })
  check('最小化为悬浮胶囊', await page.locator('.chat-pill').isVisible())
  await page.locator('.chat-pill').click()
  await page.locator('.fp').waitFor({ timeout: 5000 })
  check('胶囊可恢复聊天', await page.locator('.fp').isVisible())

  await page.getByTitle('最大化').click()
  check('可最大化', await page.locator('.fp--max').isVisible())
  const bodyWidth = await page.locator('.fp__body').evaluate((el) => el.getBoundingClientRect().width)
  const streamWidth = await page.locator('.chat__stream').evaluate((el) => el.getBoundingClientRect().width)
  const composerWidth = await page.locator('.chat__composer').evaluate((el) => el.getBoundingClientRect().width)
  check('最大化后内容区约 90% 宽', streamWidth / bodyWidth > 0.8 && streamWidth / bodyWidth < 0.95,
    `width=${Math.round(streamWidth)} body=${Math.round(bodyWidth)}`)
  check('最大化后输入区约 90% 宽', composerWidth / bodyWidth > 0.8 && composerWidth / bodyWidth < 0.95,
    `width=${Math.round(composerWidth)} body=${Math.round(bodyWidth)}`)
  const inputStyle = await page.locator('.chat__input').evaluate((el) => {
    const style = getComputedStyle(el)
    return { resize: style.resize, maxHeight: style.maxHeight, lineHeight: style.lineHeight }
  })
  check('输入框可纵向拖动', inputStyle.resize === 'vertical', inputStyle.resize)
  const maxHeight = Number.parseFloat(inputStyle.maxHeight)
  const lineHeight = Number.parseFloat(inputStyle.lineHeight)
  check('输入框最高 6 行', Math.abs(maxHeight - (lineHeight * 6 + 8)) < 2,
    `max=${inputStyle.maxHeight} line=${inputStyle.lineHeight}`)
  await page.getByTitle('还原').click()
  check('可还原窗口', (await page.locator('.fp--max').count()) === 0)

  await page.locator('.chat__key').fill(apiKey)
  await page.locator('.chat__input').fill('Count from 1 to 5.')
  await page.getByRole('button', { name: '发送' }).click()
  const stopVisible = await page.getByRole('button', { name: '停止生成' })
    .waitFor({ timeout: 4000 }).then(() => true).catch(() => false)
  check('流式期间显示停止生成', stopVisible)
  await page.waitForFunction(() => {
    const nodes = [...document.querySelectorAll('.bubble__markdown')]
    return nodes.some((el) => (el.textContent || '').trim().length > 0)
  }, { timeout: 15000 })
  const firstText = await page.locator('.bubble__markdown').last().innerText()
  await page.locator('.chat__sending').waitFor({ state: 'detached', timeout: 60000 })
  const finalText = await page.locator('.bubble__markdown').last().innerText()
  const finalHtml = await page.locator('.bubble__markdown').last().innerHTML()
  check('流式回复非空', finalText.trim().length > 0, `len=${finalText.length}`)
  check('流式内容持续增长或已完成', finalText.length >= firstText.length, `${firstText.length}->${finalText.length}`)
  check('Markdown 已渲染', /<(p|ul|ol|pre|table)[ >]/.test(finalHtml))

  const download = page.waitForEvent('download', { timeout: 5000 }).catch(() => null)
  await page.getByRole('button', { name: '导出 Markdown' }).click()
  check('会话可导出 Markdown', !!(await download))
  await page.getByRole('button', { name: '清空对话' }).click()
  check('清空对话生效', (await page.locator('.bubble').count()) === 0)

  // 深度思考：标签隐藏、灰色内容可折叠
  await page.evaluate(({ id }) => {
    sessionStorage.setItem(`maas.inference.messages.${id}`, JSON.stringify([
      { role: 'user', content: 'Explain briefly.' },
      { role: 'assistant', content: '<think>internal reasoning here</think>Final answer.', thinkingMs: 2300 }
    ]))
  }, { id: endpointId })
  await page.reload({ waitUntil: 'domcontentloaded' })
  const thinkToggle = page.locator('.think__toggle')
  await thinkToggle.waitFor({ timeout: 10000 })
  check('思考标题已替换 think 标签', (await thinkToggle.innerText()).includes('已深度思考'))
  check('思考内容默认折叠', (await page.locator('.think__body').count()) === 0)
  await thinkToggle.click()
  await page.locator('.think__body').waitFor({ timeout: 5000 })
  check('思考内容可展开', (await page.locator('.think__body').innerText()).includes('internal reasoning here'))
  check('think 标签不再显示', !(await page.locator('.chat__stream').innerText()).includes('<think>'))

  // 统计：聊天后请求数 >= 1
  await page.goto(`${WEB}/inference/${endpointId}`, { waitUntil: 'domcontentloaded' })
  await sleep(800)
  const requestCard = page.locator('.stat-card').filter({ hasText: '请求数' }).first()
  await requestCard.waitFor({ timeout: 10000 })
  const requestValue = (await requestCard.locator('.stat-card__value').innerText()).trim()
  check('聊天后请求统计 >= 1', Number(requestValue) >= 1, `requests=${requestValue}`)
  check('统计趋势图可见', await page.locator('.stats-chart').isVisible())

  // 实时日志：在日志页签触发 stop，SSE 应追加新行
  await page.goto(`${WEB}/inference/${endpointId}?tab=logs`, { waitUntil: 'domcontentloaded' })
  await page.locator('.log-line').first().waitFor({ timeout: 10000 })
  const beforeLive = await page.locator('.log-line').count()
  await sleep(1200)
  await api(`/api/v1/inference-endpoints/${endpointId}/stop`, { method: 'POST' })
  await page.waitForFunction((before) => {
    const lines = [...document.querySelectorAll('.log-line')].map((el) => el.textContent || '')
    return lines.length > before && lines.some((line) => /cancel|cancelled|stopped/i.test(line))
  }, beforeLive, { timeout: 15000 })
  check('SSE 实时追加停止日志', true)

  check('无页面脚本异常', pageErrors.length === 0, pageErrors.join(' | '))
} catch (e) {
  console.error(e)
  check('E2E 执行完成', false, e.message)
} finally {
  await browser?.close().catch(() => undefined)
  await cleanup()
}

console.log(fails.length ? `\nFAILURES: ${fails.join(', ')}` : '\nALL PASS')
process.exit(fails.length ? 1 : 0)
