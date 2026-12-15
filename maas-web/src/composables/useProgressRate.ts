/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { reactive } from 'vue'

/** 速率采样状态。 */
interface RateState {
  /** 最近一次采样字节数 */
  done: number
  /** 采样时间戳（ms） */
  ts: number
  /** 平滑速率（字节/秒），不足两个样本为 null */
  rate: number | null
}

/**
 * 拉取进度速率估算 —— 从轮询采样推算速率与剩余时间。
 *
 * 每次刷新对同一 id 调用 `track(id, doneBytes)`，内部用 EWMA 平滑瞬时速率，
 * 避免进度抖动；`rateOf`/`etaOf` 供模板读取（只读，不产生副作用）。
 *
 * @param smoothing EWMA 平滑系数（0~1，越大越跟随瞬时值），默认 0.4
 */
export function useProgressRate(smoothing = 0.4) {
  const state = reactive<Record<string, RateState>>({})
  const MAX_TRACKED = 200

  /** 采样一次进度；优先使用服务端滑动窗口速率。 */
  function track(id: string, done: number, rateBps?: number | null): void {
    const now = Date.now()
    if (!state[id] && Object.keys(state).length >= MAX_TRACKED) {
      const oldest = Object.keys(state)[0]
      if (oldest) delete state[oldest]
    }
    const prev = state[id]
    if (!prev || done < prev.done) {
      state[id] = { done, ts: now, rate: rateBps != null && rateBps >= 0 ? rateBps : null }
      return
    }
    const dt = (now - prev.ts) / 1000
    if (rateBps != null && Number.isFinite(rateBps) && rateBps >= 0) {
      state[id] = { done, ts: now, rate: rateBps }
      return
    }
    // 采样过密时保留旧时间戳，让下一次有效样本覆盖更长窗口，避免瞬时值放大。
    if (dt < 0.75) {
      state[id] = { done, ts: prev.ts, rate: prev.rate }
      return
    }
    const instant = (done - prev.done) / dt
    if (instant < 0) return
    const capped = prev.rate != null && instant > prev.rate * 8 ? prev.rate * 4 : instant
    state[id] = {
      done,
      ts: now,
      rate: prev.rate == null ? capped : prev.rate * (1 - smoothing) + capped * smoothing
    }
  }

  /** 读取平滑速率（字节/秒），无样本返回 null。 */
  function rateOf(id: string): number | null {
    return state[id]?.rate ?? null
  }

  /** 估算剩余秒数，无速率/已完成返回 null。 */
  function etaOf(id: string, total: number): number | null {
    const s = state[id]
    const rate = s?.rate
    if (!rate || rate <= 0 || !total || total <= 0) return null
    const remaining = total - s.done
    if (remaining <= 0) return null
    return remaining / rate
  }

  /** 重置采样（状态切换/任务结束时调用）。 */
  function reset(id?: string): void {
    if (id) delete state[id]
    else Object.keys(state).forEach((k) => delete state[k])
  }

  return { track, rateOf, etaOf, reset }
}
