/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 页面上下文统一结构（随聊天请求 context 字段下发）。
 */

/** 页面上下文字段项。 */
export interface ContextElement {
  key: string
  value: string | number | boolean | null
  label: string
}

/** 页面上下文（结构化）。 */
export interface PageContextFacts {
  route: string
  title: string
  module: string
  action?: string
  elements: ContextElement[]
  state?: Record<string, unknown>
  /** 允许作为通用上下文记录传递 */
  [key: string]: unknown
}

/**
 * 构造结构化上下文。
 *
 * @param route    路由
 * @param title    页面标题
 * @param module   模块
 * @param action   动作（create/detail/list…）
 * @param elements 元素值
 * @param state    状态摘要
 * @return 结构化上下文
 */
export function pageFacts(route: string, title: string, module: string, action: string,
                          elements: ContextElement[],
                          state?: Record<string, unknown>): PageContextFacts {
  return { route, title, module, action, elements, state }
}
