/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import type { VNode } from 'vue'

/** 排序方向：null 表示未排序（点击循环 none → asc → desc → none）。 */
export type SortOrder = 'asc' | 'desc' | null

/** 时间线条目（供 Timeline 组件与任务详情使用）。 */
export interface TimelineItem {
  label: string
  time?: string
  status: 'done' | 'active' | 'pending'
}

/**
 * 扫描事件（基座/数据集共用；对应后端事件表行）。
 * 时间为毫秒精度 ISO 字符串 `created_at`；`variant`（基座）/`group_key`（数据集）为触发目标。
 */
export interface ScanEvent {
  event: string
  from_wire?: string | null
  to_wire?: string | null
  operator?: string | null
  detail?: string | null
  /** 进度阶段（progress 事件） */
  phase?: string | null
  /** 基座：触发变体 */
  variant?: string | null
  /** 数据集：触发分组 */
  group_key?: string | null
  created_at?: string | null
  [key: string]: unknown
}

/**
 * 表格列定义 —— 对照规划文档 §2.2 数据表格、第三步组件规格
 *
 * @template T 行数据类型
 */
export interface ColumnDef<T = Record<string, unknown>> {
  /** 取值字段名 */
  key: string
  /** 表头文案 */
  label: string
  /** 列宽（数字按 px，字符串原样） */
  width?: number | string
  /** 最小宽度（px） */
  minWidth?: number
  /** 视口小于该宽度时隐藏（px） */
  hideBelow?: number
  /** 固定列 */
  fixed?: 'left' | 'right'
  /** 是否可排序 */
  sortable?: boolean
  /** 对齐 */
  align?: 'left' | 'center' | 'right'
  /** 自定义渲染：字符串或 VNode（配合 #cell-<key> 插槽更佳） */
  formatter?: (value: unknown, row: T) => string | VNode
}
