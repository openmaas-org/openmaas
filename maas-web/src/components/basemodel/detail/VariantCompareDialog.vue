<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 变体对比对话框：并排展示 2–3 个变体关键字段。 */
import { computed } from 'vue'
import { Modal } from '@/components/common'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'
import type { ModelAssetVariant } from '@/api/types'
import { useBaseModelDetailContext } from './useBaseModelDetail'

const props = defineProps<{ variants: ModelAssetVariant[] }>()
const visible = defineModel<boolean>('visible', { default: false })

const d = useBaseModelDetailContext()
const { formatBytes } = useLocale()

function arch(v: ModelAssetVariant, k: string): string { const o = d.objOf(v.architecture); return o ? d.arrText(o[k]) : '-' }
function quant(v: ModelAssetVariant, k: string): string { const o = d.objOf(v.quantization); return o ? d.arrText(o[k]) : '-' }
function compat(v: ModelAssetVariant, k: string): string { const o = d.objOf(v.compatibility); return o ? d.arrText(o[k]) : '-' }
function lic(v: ModelAssetVariant, k: string): string { const o = d.objOf(v.license); return o ? d.arrText(o[k]) : '-' }

const rows = computed<Array<{ key: string; label: string; get: (v: ModelAssetVariant) => string }>>(() => [
  { key: 'status', label: L('statusLabel', '状态'), get: (v) => v.status },
  { key: 'disposition', label: L('dispositionLabel', '处置'), get: (v) => v.disposition || '-' },
  { key: 'schedulable', label: L('schedulable', '可调度'), get: (v) => (v.schedulable ? tt('common.yes', '是') : tt('common.no', '否')) },
  { key: 'size', label: tt('baseModel.size', '大小'), get: (v) => (v.sizeBytes ? formatBytes(v.sizeBytes) : '-') },
  { key: 'arch', label: L('arch', '架构'), get: (v) => arch(v, 'arch') },
  { key: 'precision', label: L('precision', '精度'), get: (v) => quant(v, 'precision') },
  { key: 'quant', label: L('quant', '量化'), get: (v) => (quant(v, 'algorithm') !== '-' ? quant(v, 'algorithm') : quant(v, 'ggufType')) },
  { key: 'params', label: L('params', '参数量'), get: (v) => arch(v, 'params') },
  { key: 'ctxLen', label: L('ctxLen', '上下文'), get: (v) => arch(v, 'ctxLen') },
  { key: 'graphOpt', label: L('graphOpt', '图优化'), get: (v) => compat(v, 'graphOptimizationLevels') },
  { key: 'engines', label: L('engines', '兼容引擎'), get: (v) => compat(v, 'engines') },
  { key: 'licenseDeclared', label: L('licenseDeclared', '许可声明'), get: (v) => lic(v, 'declared') },
  { key: 'licenseStatus', label: L('licenseStatus', '许可状态'), get: (v) => lic(v, 'status') },
  { key: 'security', label: L('security', '安全级别'), get: (v) => d.securityLevel(v.variant) },
  { key: 'files', label: L('filesLabel', '文件数'), get: (v) => String(d.fileCount(v.variant)) },
  { key: 'provenance', label: L('provenance', '血缘'), get: (v) => d.provenanceText(v) },
  { key: 'error', label: L('error', '失败原因'), get: (v) => v.errorMessage || '-' }
])

function L(key: string, fb: string): string { return tt(`baseModel.asset.${key}`, fb) }
</script>

<template>
  <Modal v-model:visible="visible" :title="tt('baseModel.asset.compareTitle', '变体对比')" size="lg">
    <div class="cmp">
      <table class="cmp__table">
        <thead>
          <tr>
            <th class="cmp__field"></th>
            <th v-for="v in props.variants" :key="v.id" class="mono">{{ v.variant }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="r in rows" :key="r.key">
            <th class="cmp__field">{{ r.label }}</th>
            <td v-for="v in props.variants" :key="v.id">{{ r.get(v) }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </Modal>
</template>

<style scoped>
.cmp { overflow-x: auto; }
.cmp__table { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.cmp__table th, .cmp__table td { text-align: start; padding: var(--space-2); border-bottom: 1px dashed var(--border); vertical-align: top; overflow-wrap: anywhere; }
.cmp__field { color: var(--text-tertiary); white-space: nowrap; }
.cmp__table .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; color: var(--text-primary); }
</style>
