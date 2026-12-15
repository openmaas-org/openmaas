/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

/** 列表导航上下文（由列表页带入详情页 query）。 */
export interface ListNavContext {
  /** 列表页码 */
  page: number
  /** 每页条数 */
  size: number
  /** 关键字 */
  keyword?: string
  /** 分类 */
  category?: string
  /** 特征过滤 kind:value */
  feature?: string
}

/** 分页结果。 */
interface NavPage<T> {
  items: T[]
  total: number
}

/** 上下条（含所在页，供跳转时保留分页）。 */
interface Neighbor {
  id: string
  page: number
}

/**
 * 详情页上下翻页：沿用列表过滤/分页上下文计算上一条/下一条。
 *
 * query 约定：`lp` 页码、`ls` 每页、`lk` 关键字、`lc` 分类、`lf` 特征。
 * 提供键盘 ← 上一条、→ 下一条（输入框/日志窗口内不拦截）。
 *
 * @param opts.id        当前记录 id（响应式）
 * @param opts.basePath  详情路由前缀（如 /images/base-images）
 * @param opts.fetchPage 按上下文取一页
 * @param opts.getId     记录 id 提取
 */
export function useRecordNav<T>(opts: {
  id: () => string
  basePath: string
  fetchPage: (ctx: ListNavContext) => Promise<NavPage<T>>
  getId: (item: T) => string
}) {
  const route = useRoute()
  const router = useRouter()
  const prev = ref<Neighbor | null>(null)
  const next = ref<Neighbor | null>(null)

  /** 从 query 读取列表上下文。 */
  function context(): ListNavContext {
    const q = route.query
    return {
      page: Number(q.lp) || 1,
      size: Number(q.ls) || 20,
      keyword: (q.lk as string) || undefined,
      category: (q.lc as string) || undefined,
      feature: (q.lf as string) || undefined
    }
  }

  /** 拉取相邻一页，返回列表与总数。 */
  async function pageItems(page: number, ctx: ListNavContext): Promise<NavPage<T>> {
    return opts.fetchPage({ ...ctx, page })
  }

  /** 计算上一条/下一条（跨页边界时取相邻页首尾）。 */
  async function update(): Promise<void> {
    const ctx = context()
    try {
      const cur = await pageItems(ctx.page, ctx)
      const i = cur.items.findIndex((it) => opts.getId(it) === opts.id())
      if (i < 0) {
        prev.value = null
        next.value = null
        return
      }
      let p: Neighbor | null = i > 0 ? { id: opts.getId(cur.items[i - 1]), page: ctx.page } : null
      let n: Neighbor | null = i < cur.items.length - 1 ? { id: opts.getId(cur.items[i + 1]), page: ctx.page } : null
      if (!p && ctx.page > 1) {
        const pp = await pageItems(ctx.page - 1, ctx)
        if (pp.items.length) p = { id: opts.getId(pp.items[pp.items.length - 1]), page: ctx.page - 1 }
      }
      if (!n && ctx.page * ctx.size < cur.total) {
        const np = await pageItems(ctx.page + 1, ctx)
        if (np.items.length) n = { id: opts.getId(np.items[0]), page: ctx.page + 1 }
      }
      prev.value = p
      next.value = n
    } catch {
      prev.value = null
      next.value = null
    }
  }

  /** 跳转到相邻记录（保留过滤，更新页码）。 */
  function go(target: Neighbor | null): void {
    if (!target) return
    void router.push({ path: `${opts.basePath}/${target.id}`, query: { ...route.query, lp: String(target.page) } })
  }

  /** 键盘翻页（忽略输入/日志区域）。 */
  function onKeydown(e: KeyboardEvent): void {
    if (e.metaKey || e.ctrlKey || e.altKey || e.shiftKey) return
    const el = e.target as HTMLElement | null
    const tag = el?.tagName?.toLowerCase()
    if (tag === 'input' || tag === 'textarea' || tag === 'select' || el?.isContentEditable) return
    if (el?.closest('.log-window')) return
    if (e.key === 'ArrowLeft') {
      if (prev.value) { e.preventDefault(); go(prev.value) }
    } else if (e.key === 'ArrowRight') {
      if (next.value) { e.preventDefault(); go(next.value) }
    }
  }

  /**
   * 删除当前记录后的导航：优先下一条；无下一条则跳第一页首条；仍无则返回 false（列表已空）。
   *
   * @returns 是否已跳转（false 表示无记录可跳，调用方应回到列表）
   */
  async function afterDelete(): Promise<boolean> {
    if (next.value) {
      go(next.value)
      return true
    }
    const ctx = context()
    try {
      const first = await pageItems(1, ctx)
      if (first.items.length) {
        go({ id: opts.getId(first.items[0]), page: 1 })
        return true
      }
    } catch {
      // 忽略：交由调用方回列表
    }
    return false
  }

  watch(() => opts.id(), update, { immediate: true })
  onMounted(() => window.addEventListener('keydown', onKeydown))
  onBeforeUnmount(() => window.removeEventListener('keydown', onKeydown))

  return { prev, next, goPrev: () => go(prev.value), goNext: () => go(next.value), afterDelete }
}
