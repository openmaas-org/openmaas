/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import i18n, { initialLocale, setI18nLocale } from './i18n'

/** 启动：先加载语言包（含 <html lang>），再挂载应用。 */
async function bootstrap() {
  await setI18nLocale(initialLocale())
  createApp(App).use(createPinia()).use(router).use(i18n).mount('#app')
}

bootstrap()
