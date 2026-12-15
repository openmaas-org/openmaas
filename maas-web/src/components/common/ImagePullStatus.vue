<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 镜像拉取状态标签：与镜像列表保持一致（原始状态文本 + 颜色）。 */
defineProps<{ status?: string }>()
</script>

<template>
  <span class="pull" :class="'pull--' + (status || 'registered')">{{ status || 'registered' }}</span>
</template>

<style scoped>
.pull { display: inline-flex; align-items: center; padding: 0 6px; border-radius: 999px; border: 1px solid var(--border); font-size: var(--fs-small); }
.pull--registered { color: var(--text-secondary); }
.pull--queued { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
.pull--pulling { color: var(--color-primary); border-color: var(--color-primary); }
.pull--mirrored { color: var(--color-success); border-color: var(--color-success); }
.pull--failed, .pull--cancelled { color: var(--color-danger); border-color: var(--color-danger); }
.pull--paused { color: var(--color-warning, #d97706); border-color: var(--color-warning, #d97706); }
</style>
