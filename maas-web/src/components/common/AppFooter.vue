<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AppFooter 页脚 —— 展示版权与作者信息（版本来自构建期 __APP_VERSION__）。
 */
const year = new Date().getFullYear()
const version = typeof __APP_VERSION__ === 'string' ? __APP_VERSION__ : ''
</script>

<template>
  <footer class="app-footer">
    <span class="app-footer__text">
      © {{ year }} OpenMaas · Made with
      <span class="app-footer__heart">❤</span> by
      <a class="app-footer__link" href="https://github.com/solomonxu" target="_blank" rel="noopener noreferrer">清如许</a>
    </span>
    <span v-if="version" class="app-footer__version">v{{ version }}</span>
  </footer>
</template>

<style scoped>
.app-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-6);
  border-top: 1px solid var(--border);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--fs-small);
}
.app-footer__text {
  display: inline-flex;
  align-items: center;
  gap: 0.25em;
}
.app-footer__heart {
  color: var(--color-danger);
}
.app-footer__link {
  color: var(--color-primary);
  text-decoration: none;
  font-weight: var(--fw-medium);
}
.app-footer__link:hover {
  text-decoration: underline;
}
.app-footer__version {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  color: var(--text-tertiary);
}
</style>
