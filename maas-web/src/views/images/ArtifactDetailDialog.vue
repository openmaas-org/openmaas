<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 镜像产物详情：漏洞扫描 / SBOM / 签名。 */
import { computed, ref, watch } from 'vue'
import { PhX } from '@phosphor-icons/vue'
import { getImageArtifact, type ImageArtifactDetail } from '@/api/images'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean; artifactId?: string | null }>()
const emit = defineEmits<{ (e: 'close'): void }>()

const toast = useToast()
const { formatBytes, formatDate } = useLocale()
const detail = ref<ImageArtifactDetail | null>(null)
type SecTab = 'vulns' | 'sbom' | 'signature'
const secTab = ref<SecTab>('vulns')

interface VulnRow { id: string; pkg: string; installed: string; fixed: string; severity: string; title: string }
interface ComponentRow { name: string; version: string; type: string }

const vulns = computed<VulnRow[]>(() => {
  if (!detail.value?.scanJson) return []
  try {
    const data = JSON.parse(detail.value.scanJson)
    const rows: VulnRow[] = []
    for (const r of data.Results || []) {
      for (const v of r.Vulnerabilities || []) {
        rows.push({
          id: v.VulnerabilityID || '—',
          pkg: v.PkgName || '—',
          installed: v.InstalledVersion || '—',
          fixed: v.FixedVersion || '—',
          severity: (v.Severity || 'UNKNOWN').toUpperCase(),
          title: v.Title || ''
        })
      }
    }
    return rows
  } catch { return [] }
})

const components = computed<ComponentRow[]>(() => {
  if (!detail.value?.sbomJson) return []
  try {
    const data = JSON.parse(detail.value.sbomJson)
    return (data.components || []).map((c: Record<string, string>) => ({
      name: c.name || '—', version: c.version || '—', type: c.type || '—'
    }))
  } catch { return [] }
})

const severityClass = (s: string): string => `sev sev--${s.toLowerCase()}`

async function load(): Promise<void> {
  if (!props.artifactId) return
  try {
    detail.value = await getImageArtifact(props.artifactId)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

watch(() => props.visible, (open) => {
  if (open) {
    secTab.value = 'vulns'
    void load()
  }
})
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
      <div class="dialog" role="dialog" aria-modal="true">
        <header class="dialog__header">
          <h3 class="dialog__title">{{ tt('images.artifactDetail', '产物详情') }}</h3>
          <button class="dialog__close" type="button" @click="emit('close')"><PhX :size="16" weight="bold" /></button>
        </header>
        <div class="dialog__body">
          <template v-if="detail">
            <div class="meta">
              <span class="ellipsis" :title="detail.repository">{{ detail.repository }}{{ detail.tag ? ':' + detail.tag : '' }}</span>
              <span class="muted">@{{ detail.digest?.slice(0, 19) }}</span>
            </div>
            <div class="meta">
              <span class="muted">{{ formatBytes(Number(detail.sizeBytes || 0)) }}</span>
              <span class="muted">{{ detail.builtAt ? formatDate(detail.builtAt) : '—' }}</span>
              <span v-if="detail.signature" class="badge badge--ok">{{ tt('images.signed', '已签名') }}</span>
              <span v-else class="badge">{{ tt('images.unsigned', '未签名') }}</span>
              <span v-if="detail.sbomJson" class="badge">{{ tt('images.sbom', 'SBOM') }} · {{ components.length }}</span>
            </div>

            <div class="tabs" role="tablist">
              <button class="tabs__item" :class="{ 'is-active': secTab === 'vulns' }" type="button" role="tab" :aria-selected="secTab === 'vulns'" @click="secTab = 'vulns'">
                {{ tt('images.vulnScan', '漏洞扫描') }} ({{ vulns.length }})
              </button>
              <button class="tabs__item" :class="{ 'is-active': secTab === 'sbom' }" type="button" role="tab" :aria-selected="secTab === 'sbom'" @click="secTab = 'sbom'">
                {{ tt('images.sbom', 'SBOM') }} ({{ components.length }})
              </button>
              <button class="tabs__item" :class="{ 'is-active': secTab === 'signature' }" type="button" role="tab" :aria-selected="secTab === 'signature'" @click="secTab = 'signature'">
                {{ tt('images.signature', '签名') }}
              </button>
            </div>

            <div v-if="secTab === 'vulns'" class="pane">
              <p v-if="!vulns.length" class="muted">{{ tt('images.noVulns', '未发现漏洞或未执行扫描') }}</p>
              <table v-else class="tbl">
                <thead>
                  <tr>
                    <th>{{ tt('images.severity', '级别') }}</th>
                    <th>{{ tt('images.vulnId', '漏洞') }}</th>
                    <th>{{ tt('images.package', '组件') }}</th>
                    <th>{{ tt('images.fixedVersion', '修复版本') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="v in vulns" :key="v.id + v.pkg">
                    <td><span :class="severityClass(v.severity)">{{ v.severity }}</span></td>
                    <td class="ellipsis" :title="v.title">{{ v.id }}</td>
                    <td class="ellipsis" :title="`${v.pkg} ${v.installed}`">{{ v.pkg }} {{ v.installed }}</td>
                    <td>{{ v.fixed }}</td>
                  </tr>
                </tbody>
              </table>
            </div>

            <div v-else-if="secTab === 'sbom'" class="pane">
              <p v-if="!components.length" class="muted">{{ tt('images.noSbom', '未生成 SBOM') }}</p>
              <table v-else class="tbl">
                <thead>
                  <tr>
                    <th>{{ tt('images.name', '名称') }}</th>
                    <th>{{ tt('images.version', '版本') }}</th>
                    <th>{{ tt('images.type', '类型') }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="c in components" :key="c.name + c.version">
                    <td class="ellipsis" :title="c.name">{{ c.name }}</td>
                    <td>{{ c.version }}</td>
                    <td>{{ c.type }}</td>
                  </tr>
                </tbody>
              </table>
            </div>

            <div v-else class="pane">
              <p v-if="!detail.signature" class="muted">{{ tt('images.noSignature', '未签名') }}</p>
              <code v-else class="sig">{{ detail.signature }}</code>
            </div>
          </template>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; background: rgba(0,0,0,0.4); display: flex; align-items: center; justify-content: center; z-index: 1000; }
.dialog { width: min(860px, 94vw); max-height: 86vh; display: flex; flex-direction: column; background: var(--bg-surface); border-radius: var(--radius-lg); border: 1px solid var(--border); }
.dialog__header { display: flex; justify-content: space-between; align-items: center; padding: var(--space-3) var(--space-4); border-bottom: 1px solid var(--border); }
.dialog__title { margin: 0; font-size: var(--fs-h4); }
.dialog__close { border: none; background: none; cursor: pointer; color: var(--text-secondary); }
.dialog__body { padding: var(--space-4); overflow: auto; }
.meta { display: flex; flex-wrap: wrap; gap: var(--space-3); align-items: center; margin-bottom: var(--space-2); }
.muted { color: var(--text-secondary); }
.ellipsis { display: inline-block; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.badge { padding: 1px var(--space-2); border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); }
.badge--ok { color: var(--color-success); border-color: var(--color-success); }
.tabs { display: flex; gap: var(--space-2); margin: var(--space-3) 0; border-bottom: 1px solid var(--border); }
.tabs__item { border: none; background: none; padding: var(--space-2) var(--space-3); color: var(--text-secondary); cursor: pointer; border-bottom: 2px solid transparent; }
.tabs__item.is-active { color: var(--color-primary); border-bottom-color: var(--color-primary); font-weight: 600; }
.pane { max-height: 46vh; overflow: auto; }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl th, .tbl td { text-align: left; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); }
.tbl th { position: sticky; top: 0; background: var(--bg-surface); }
.sev { padding: 1px var(--space-1); border-radius: var(--radius-sm); font-weight: 600; }
.sev--critical { color: #fff; background: #b91c1c; }
.sev--high { color: #fff; background: #dc2626; }
.sev--medium { color: #fff; background: #d97706; }
.sev--low { color: #fff; background: #2563eb; }
.sev--unknown { color: var(--text-secondary); background: var(--bg-subtle, var(--border)); }
.sig { display: block; word-break: break-all; background: var(--bg-subtle, var(--bg-surface)); border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-2); font-family: var(--font-mono, monospace); }
</style>
