/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/**
 * 全局无障碍播报：单例 aria-live 区域，供状态变更时播报。
 */
let region: HTMLElement | null = null

function ensure(): HTMLElement | null {
  if (typeof document === 'undefined') return null
  if (!region) {
    region = document.createElement('div')
    region.setAttribute('aria-live', 'polite')
    region.setAttribute('aria-atomic', 'true')
    region.setAttribute('role', 'status')
    region.style.cssText =
      'position:absolute;width:1px;height:1px;margin:-1px;padding:0;overflow:hidden;' +
      'clip:rect(0 0 0 0);white-space:nowrap;border:0'
    document.body.appendChild(region)
  }
  return region
}

/** 播报一条消息（清空后异步写入以确保被读屏捕获）。 */
export function announce(message: string): void {
  const el = ensure()
  if (!el || !message) return
  el.textContent = ''
  window.setTimeout(() => { el!.textContent = message }, 50)
}
