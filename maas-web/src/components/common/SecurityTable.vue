<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 安全扫描卡：严重级统计 + 漏洞表 + 分页（基础镜像/产物复用）。 */
import { computed, ref } from 'vue'
import PaginationBar from './PaginationBar.vue'
import StatusTag from './StatusTag.vue'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'

export interface VulnItem {
  id: string; pkgName: string; installedVersion?: string; fixedVersion?: string
  severity?: string; title?: string
}
const props = withDefaults(defineProps<{
  vulnerabilities: VulnItem[]
  status?: string
  scannedAt?: string
  componentCount?: number
  filterable?: boolean
  title?: string
}>(), { vulnerabilities: () => [], filterable: false })

const { formatDate } = useLocale()
const SEV_ORDER = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW']
const page = ref(1)
const size = ref(10)
const selected = ref<string[]>([])

const counts = computed(() => {
  const c: Record<string, number> = { CRITICAL: 0, HIGH: 0, MEDIUM: 0, LOW: 0 }
  for (const v of props.vulnerabilities) {
    const s = (v.severity || '').toUpperCase()
    if (c[s] !== undefined) c[s]++
  }
  return c
})
const filtered = computed(() => selected.value.length === 0
  ? props.vulnerabilities
  : props.vulnerabilities.filter((v) => selected.value.includes((v.severity || '').toUpperCase())))
const paged = computed(() => filtered.value.slice((page.value - 1) * size.value, page.value * size.value))
function sevClass(s?: string): string { return 'sev--' + (s || '').toLowerCase() }
function vulnUrl(vid?: string): string | null {
  if (!vid) return null
  if (/^CVE-/i.test(vid)) return `https://nvd.nist.gov/vuln/detail/${vid}`
  if (/^GHSA-/i.test(vid)) return `https://github.com/advisories/${vid}`
  return null
}
function toggle(s: string): void {
  const i = selected.value.indexOf(s)
  if (i >= 0) selected.value.splice(i, 1)
  else selected.value.push(s)
  page.value = 1
}
</script>

<template>
  <section class="panel" id="security">
    <h3 class="panel__title">{{ title || tt('images.securityCard', '安全扫描') }}
      <span v-if="scannedAt" class="muted">· {{ formatDate(scannedAt) }}</span>
    </h3>
    <div class="head">
      <StatusTag v-if="status" type="image-scan" :status="status" />
      <span v-if="componentCount != null" class="muted">· {{ componentCount }} {{ tt('images.components', '构件') }}</span>
    </div>
    <div class="sev-stats">
      <button v-for="s in SEV_ORDER" :key="s" type="button" class="sev" :class="[sevClass(s), { 'sev--active': selected.includes(s) }]"
        :disabled="!filterable" @click="toggle(s)">{{ s }} {{ counts[s] }}</button>
    </div>
    <p v-if="!vulnerabilities.length" class="muted">{{ tt('images.vulnNone', '暂无漏洞') }}</p>
    <table v-else class="tbl">
      <thead>
        <tr>
          <th class="col-seq">#</th>
          <th>{{ tt('images.vulnId', '漏洞') }}</th>
          <th>{{ tt('images.package', '组件') }}</th>
          <th>{{ tt('images.installedVersion', '当前版本') }}</th>
          <th>{{ tt('images.fixedVersion', '修复版本') }}</th>
          <th>{{ tt('images.severity', '级别') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="(v, i) in paged" :key="v.id + v.pkgName">
          <td class="col-seq">{{ (page - 1) * size + i + 1 }}</td>
          <td class="mono"><a v-if="vulnUrl(v.id)" class="link" :href="vulnUrl(v.id)!" target="_blank" rel="noopener">{{ v.id }}</a><span v-else>{{ v.id }}</span></td>
          <td>{{ v.pkgName }}</td>
          <td class="mono">{{ v.installedVersion || '—' }}</td>
          <td class="mono">{{ v.fixedVersion || tt('images.noFix', '暂无') }}</td>
          <td><span class="sev" :class="sevClass(v.severity)">{{ (v.severity || '').toUpperCase() }}</span></td>
        </tr>
      </tbody>
    </table>
    <PaginationBar v-if="filtered.length > size" :total="filtered.length" v-model:page="page" v-model:size="size" />
  </section>
</template>

<style scoped>
.panel { border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); background: var(--bg-surface); font-size: var(--fs-small); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); }
.head { display: flex; align-items: center; gap: var(--space-2); margin-bottom: var(--space-2); }
.sev-stats { display: flex; gap: var(--space-2); margin-bottom: var(--space-2); flex-wrap: wrap; }
.sev { display: inline-flex; align-items: center; padding: 1px 8px; border-radius: 999px; font-size: 12px; color: #fff; background: var(--text-secondary); border: 1px solid var(--border-color, var(--border)); }
.sev--active { outline: 2px solid var(--text-primary); outline-offset: 1px; }
.sev--critical { background: #b91c1c; } .sev--high { background: #dc2626; } .sev--medium { background: #d97706; } .sev--low { background: #0891b2; }
.tbl { width: 100%; border-collapse: collapse; }
.tbl th, .tbl td { text-align: left; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); }
.col-seq { width: 44px; color: var(--text-secondary); }
.mono { font-family: var(--font-mono, monospace); }
.muted { color: var(--text-secondary); }
</style>
