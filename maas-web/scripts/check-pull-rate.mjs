/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 *
 * 拉取速率/剩余时间口径单测（无框架：esbuild 转译 + node:assert）。
 * 用法：node scripts/check-pull-rate.mjs
 */

import { createRequire } from 'node:module'
import { mkdtempSync, writeFileSync, readFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { dirname, join } from 'node:path'
import assert from 'node:assert'

const require = createRequire(import.meta.url)
const esbuild = require('esbuild')
const here = dirname(fileURLToPath(import.meta.url))

const src = readFileSync(join(here, '../src/utils/pullRate.ts'), 'utf8')
const { code } = esbuild.transformSync(src, { loader: 'ts', format: 'esm' })
const tmp = mkdtempSync(join(tmpdir(), 'pullrate-'))
const file = join(tmp, 'pullRate.mjs')
writeFileSync(file, code)
const { freshBytes, avgRateBps, avgEtaSeconds } = await import(pathToFileURL(file).href)

const near = (a, b, tol = 1e-6) => Math.abs(a - b) <= tol

// 1) 新鲜字节 = 已下载 - 复用（不为负）
assert.strictEqual(freshBytes(100, 40), 60)
assert.strictEqual(freshBytes(10, 50), 0)
assert.strictEqual(freshBytes(undefined, undefined), 0)

// 2) 速率基于新鲜字节（排除复用），而非总量
const started10s = new Date(Date.now() - 10_000).toISOString()
const rate = avgRateBps(/*downloaded*/ 50, /*reused*/ 10, started10s)
assert.ok(rate != null && near(rate, 4, 0.2), `rate=${rate}`)   // (50-10)/10 ≈ 4 B/s

// 3) 复用占绝大多数时不再出现天文速率：fresh=0 → 无速率
assert.strictEqual(avgRateBps(475_000_000_000, 475_000_000_000, started10s), null)

// 4) 剩余时间按未下载量：total=150, downloaded=50, fresh rate≈4 → 25s
const eta = avgEtaSeconds(/*downloaded*/ 50, /*total*/ 150, /*reused*/ 10, started10s)
assert.ok(eta != null && near(eta, 25, 1.5), `eta=${eta}`)

// 5) 已完成（total<=downloaded）→ 无剩余
assert.strictEqual(avgEtaSeconds(150, 150, 0, started10s), null)

console.log('[check-pull-rate] OK')
