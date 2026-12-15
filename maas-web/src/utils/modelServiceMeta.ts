/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 模型服务卡片名称/描述本地化。
 *
 * 内置 Speech（ASR/TTS）与 ImageGen 的名称/描述由后端数据给出且为中文，
 * 这里按当前语言 + 语言码/模式/引擎在前端合成，用户自建服务保持原名。
 */
import i18n from '@/i18n'
import { tt } from '@/utils/i18nText'
import type { ModelService } from '@/api/modelServices'

/** 当前语言。 */
function currentLocale(): string {
  return (i18n.global.locale as unknown as { value?: string }).value || 'zh-CN'
}

/** 语言码 → 当前语言的显示名（Intl.DisplayNames，失败回退语言码）。 */
export function languageLabel(code?: string): string {
  if (!code) return ''
  const base = code.split('-')[0]
  try {
    const display = new Intl.DisplayNames([currentLocale()], { type: 'language' })
    return display.of(base) || code
  } catch {
    return code
  }
}

/** 引擎标识 → 友好名称（保留技术品牌名）。 */
function engineLabel(engine?: string): string {
  const low = (engine || '').toLowerCase()
  if (!low) return ''
  const known: Array<[RegExp, string]> = [
    [/sensevoice/, 'SenseVoice'],
    [/piper/, 'Piper'],
    [/kokoro/, 'Kokoro'],
    [/whisper/, 'Whisper'],
    [/funasr/, 'FunASR']
  ]
  for (const [re, label] of known) if (re.test(low)) return label
  return engine || ''
}

/** 内置服务的本地化名称。 */
export function serviceDisplayName(service: ModelService): string {
  const meta = service.metadata
  const cjk = /[\u4e00-\u9fff]/.test(service.displayName || '')
  if ((meta.source === 'speech' || meta.source === 'imagegen')
      && (currentLocale() === 'zh-CN' || !cjk)) {
    return service.displayName
  }
  if (meta.source === 'speech') {
    const langCode = meta.speechLanguage || ''
    const isTts = meta.speechMode === 'tts'
    if (!isTts && (!langCode || langCode.toLowerCase() === 'auto')) {
      return tt('playground.speech.asrAutoName', '自动识别转写')
    }
    const lang = languageLabel(langCode)
    if (lang) {
      return isTts
        ? tt('playground.speech.ttsName', '{lang}语音合成', { lang })
        : tt('playground.speech.asrName', '{lang}文件转写', { lang })
    }
    return isTts ? tt('playground.speech.ttsNamePlain', '语音合成') : tt('playground.speech.asrNamePlain', '文件转写')
  }
  if (meta.source === 'imagegen') return tt('imagegen.title', '图像生成')
  return service.displayName
}

/** 内置服务的本地化描述。 */
export function serviceDescription(service: ModelService): string {
  const meta = service.metadata
  const text = service.description || ''
  const cjk = /[\u4e00-\u9fff]/.test(text)
  if ((meta.source === 'speech' || meta.source === 'imagegen')
      && (currentLocale() === 'zh-CN' || !cjk)) {
    return text
  }
  if (meta.source === 'speech') {
    const langCode = meta.speechLanguage || ''
    const isTts = meta.speechMode === 'tts'
    if (!isTts && (!langCode || langCode.toLowerCase() === 'auto')) {
      return tt('playground.speech.asrAutoDesc', 'Whisper 自动语言识别（评测中，CPU）')
    }
    const lang = languageLabel(langCode)
    const engine = engineLabel(meta.engine)
    if (isTts) {
      if (lang && engine) return tt('playground.speech.ttsDesc', '{lang}文本播报（{engine}）', { lang, engine })
      return lang ? tt('playground.speech.ttsDescPlain', '{lang}文本播报', { lang }) : tt('playground.speech.ttsNamePlain', '语音合成')
    }
    if (lang && engine) return tt('playground.speech.asrDesc', '{lang}语音识别（{engine}）', { lang, engine })
    return lang ? tt('playground.speech.asrDescPlain', '{lang}语音识别', { lang }) : tt('playground.speech.asrNamePlain', '文件转写')
  }
  if (meta.source === 'imagegen') {
    if (meta.workerCount != null && meta.maxResolution != null) {
      return tt('playground.imagegen.desc', '文生图异步任务 · 最大边长 {size}px', { size: meta.maxResolution })
    }
    return tt('playground.imagegen.unavailable', '图像生成队列暂不可用')
  }
  return service.description || ''
}
