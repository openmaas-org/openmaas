/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 拉取/导入进度速率与剩余时间 —— 统一口径。
 *
 * 关键点：`downloadedBytes` 含**复用字节**（已存在/续传），直接用于速率会把
 * 恢复场景算成天文速率（如 475GB/短elapsed）并导致剩余 0 秒。
 * 因此：
 * - 速率基于**新鲜字节**（downloaded - reused）；
 * - 剩余时间基于**未下载字节**（total - downloaded）。
 */

/** 新鲜传输字节（排除复用）。 */
export function freshBytes(downloaded?: number, reused?: number): number {
  return Math.max((downloaded || 0) - (reused || 0), 0)
}

/** 平均速率（字节/秒，基于新鲜字节）；无有效样本返回 null。 */
export function avgRateBps(downloaded?: number, reused?: number, startedAt?: string): number | null {
  const started = startedAt ? new Date(startedAt).getTime() : 0
  const elapsed = started ? (Date.now() - started) / 1000 : 0
  const fresh = freshBytes(downloaded, reused)
  if (elapsed <= 0 || fresh <= 0) return null
  return fresh / elapsed
}

/** 估算剩余秒数（基于未下载字节与新鲜速率）；已完成/无速率返回 null。 */
export function avgEtaSeconds(downloaded?: number, total?: number, reused?: number,
                              startedAt?: string): number | null {
  const rate = avgRateBps(downloaded, reused, startedAt)
  const done = downloaded || 0
  const tot = total || 0
  if (!rate || rate <= 0 || tot <= done) return null
  return (tot - done) / rate
}
