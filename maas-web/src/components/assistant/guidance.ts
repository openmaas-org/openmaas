/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import type { AssistantPageContext } from '@/api/assistant'
import { tt } from '@/utils/i18nText'

/**
 * 智伴页面引导：一句话提示词（点击直接提问）与上下文格式化。
 */

/** 页面标识 → 提示词 i18n 键（每页 3~5 条）。 */
const PAGE_PROMPTS: Record<string, string[]> = {
  training: [
    'assistant.prompt.training.p1',
    'assistant.prompt.training.p2',
    'assistant.prompt.training.p3',
    'assistant.prompt.training.p4'
  ],
  'training-detail': [
    'assistant.prompt.trainingDetail.p1',
    'assistant.prompt.trainingDetail.p2',
    'assistant.prompt.trainingDetail.p3',
    'assistant.prompt.trainingDetail.p4'
  ],
  inference: [
    'assistant.prompt.inference.p1',
    'assistant.prompt.inference.p2',
    'assistant.prompt.inference.p3'
  ],
  gpu: [
    'assistant.prompt.gpu.p1',
    'assistant.prompt.gpu.p2',
    'assistant.prompt.gpu.p3'
  ],
  dataset: [
    'assistant.prompt.dataset.p1',
    'assistant.prompt.dataset.p2',
    'assistant.prompt.dataset.p3'
  ],
  quota: [
    'assistant.prompt.quota.p1',
    'assistant.prompt.quota.p2',
    'assistant.prompt.quota.p3'
  ]
}

/**
 * 当前页面的一句话提示词。
 *
 * @param context 页面上下文
 * @return 提示词列表（本地化）
 */
export function pagePrompts(context: AssistantPageContext | null): string[] {
  const keys = context ? PAGE_PROMPTS[context.page] : undefined
  if (!keys) return []
  return keys.map((key) => tt(key, key))
}
