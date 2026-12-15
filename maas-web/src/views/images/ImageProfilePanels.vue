<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 镜像结构面板：使用说明 / 内部结构（分层）/ 构件（分页）。 */
import { computed, ref, watch } from 'vue'
import {
  getArtifactFeatures, getArtifactProfile, getBaseImageFeatures, getBaseImageProfile,
  listArtifactComponents, listBaseImageComponents, type ImageComponentItem, 
  type ImageFeatureItem, type ImageProfileItem
} from '@/api/images'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'
import { parseImageConfig } from '@/utils/imageProfile'
import { PaginationBar, SearchInput } from '@/components/common'

const props = defineProps<{ subject: 'base' | 'artifact'; id: string; refreshKey?: number; pending?: boolean }>()
const toast = useToast()
const { formatBytes } = useLocale()

const profile = ref<ImageProfileItem | null>(null)
const components = ref<ImageComponentItem[]>([])
const features = ref<ImageFeatureItem[]>([])
const categoryFilter = ref('')
const keyword = ref('')
const page = ref(1)
const size = ref(20)
const total = ref(0)

const config = computed(() => parseImageConfig(profile.value?.configJson))
const filteredComponents = computed(() => categoryFilter.value
  ? components.value.filter((c) => (c.category || 'other') === categoryFilter.value)
  : components.value)

async function loadProfile(): Promise<void> {
  try {
    profile.value = props.subject === 'base'
      ? await getBaseImageProfile(props.id)
      : await getArtifactProfile(props.id)
    features.value = props.subject === 'base'
      ? await getBaseImageFeatures(props.id)
      : await getArtifactFeatures(props.id)
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function loadComponents(): Promise<void> {
  try {
    const res = props.subject === 'base'
      ? await listBaseImageComponents(props.id, { page: page.value, size: size.value, keyword: keyword.value || undefined })
      : await listArtifactComponents(props.id, { page: page.value, size: size.value, keyword: keyword.value || undefined })
    components.value = res.items
    total.value = res.total
  } catch (e) {
    toast.error((e as Error).message)
  }
}

watch(() => [props.subject, props.id, props.refreshKey], () => {
  page.value = 1
  keyword.value = ''
  void loadProfile()
  void loadComponents()
}, { immediate: true })
</script>

<template>
  <section class="panel">
    <h3 class="panel__title">{{ tt('images.features', '特征') }} <span class="muted">{{ features.length }}</span></h3>
    <p v-if="!features.length" class="muted">{{ tt('images.noFeatures', '暂无特征（可先执行构件扫描）') }}</p>
    <div v-else class="feat">
      <span v-for="f in features" :key="f.key + (f.value || '')" class="feat__item" :class="'feat--' + (f.kind || 'other')">
        {{ f.key }}<template v-if="f.value"> {{ f.value }}</template>
      </span>
    </div>
  </section>

  <section class="panel">
    <h3 class="panel__title">{{ tt('images.usage', '使用说明') }}</h3>
    <p v-if="!config" class="muted">{{ tt('images.noProfile', '暂无结构信息，可先执行扫描') }}</p>
    <dl v-else class="kv">
      <dt>{{ tt('images.entrypoint', '入口') }}</dt><dd>{{ config.entrypoint || '—' }}</dd>
      <dt>{{ tt('images.cmd', '命令') }}</dt><dd>{{ config.cmd || '—' }}</dd>
      <dt>{{ tt('images.workdir', '工作目录') }}</dt><dd>{{ config.workdir || '—' }}</dd>
      <dt>{{ tt('images.user', '用户') }}</dt><dd>{{ config.user || '—' }}</dd>
      <dt>{{ tt('images.ports', '端口') }}</dt><dd>{{ config.ports.join(', ') || '—' }}</dd>
      <dt>{{ tt('images.volumes', '数据卷') }}</dt><dd>{{ config.volumes.join(', ') || '—' }}</dd>
      <dt>{{ tt('images.env', '环境变量') }}</dt>
      <dd><span v-for="e in config.env" :key="e" class="chip">{{ e }}</span><span v-if="!config.env.length">—</span></dd>
    </dl>
  </section>

  <section class="panel">
    <h3 class="panel__title">
      {{ tt('images.structure', '分层结构') }}
      <span v-if="profile" class="muted">
        {{ profile.os }}/{{ profile.architecture }} ·
        {{ tt('images.layerCount', '层数') }} {{ profile.layerCount ?? profile.layers.length }} ·
        {{ formatBytes(Number(profile.sizeBytes || 0)) }}
      </span>
    </h3>
    <p v-if="!profile?.layers?.length" class="muted">{{ pending ? tt('images.analyzing', '分析中…') : tt('images.noLayers', '暂无分层信息') }}</p>
    <table v-else class="tbl tbl--layers">
      <colgroup>
        <col class="col-seq" />
        <col class="col-digest" />
        <col class="col-size" />
        <col />
      </colgroup>
      <thead>
        <tr>
          <th>#</th>
          <th>{{ tt('images.digest', '摘要') }}</th>
          <th>{{ tt('images.size', '大小') }}</th>
          <th>{{ tt('images.createdBy', '创建指令') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="l in profile.layers" :key="l.seq">
          <td>{{ l.seq }}</td>
          <td class="mono ellipsis" :title="l.digest || ''">{{ l.emptyLayer ? tt('images.emptyLayer', '空层') : (l.digest || '—') }}</td>
          <td class="size">{{ l.sizeBytes ? formatBytes(l.sizeBytes) : '—' }}</td>
          <td class="cmd" :title="l.createdBy || ''">{{ l.createdBy || '—' }}</td>
        </tr>
      </tbody>
    </table>
  </section>

  <slot name="before-components" />
  <section class="panel" id="profile-components">
    <div class="panel__head">
      <h3 class="panel__title">{{ tt('images.installedComponents', '已安装构件') }} <span class="muted">{{ total }}</span></h3>
      <div class="filters">
        <select v-model="categoryFilter" class="select">
          <option value="">{{ tt('images.allCategories', '全部分类') }}</option>
          <option value="os">os</option>
          <option value="language">language</option>
          <option value="application">application</option>
        </select>
        <SearchInput v-model="keyword" :placeholder="tt('images.componentSearch', '搜索构件')" @update:model-value="() => { page = 1; loadComponents() }" />
      </div>
    </div>
    <p v-if="!filteredComponents.length" class="muted">{{ tt('images.noComponents', '暂无构件（可先执行构件扫描）') }}</p>
    <table v-else class="tbl">
      <thead>
        <tr>
          <th class="col-seq">#</th>
          <th>{{ tt('images.name', '名称') }}</th>
          <th>{{ tt('images.version', '版本') }}</th>
          <th>{{ tt('images.category', '分类') }}</th>
          <th>{{ tt('images.license', '许可') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="(c, idx) in filteredComponents" :key="c.name + c.version">
          <td class="col-seq">{{ (page - 1) * size + idx + 1 }}</td>
          <td class="ellipsis" :title="c.name">{{ c.name }}</td>
          <td>{{ c.version || '—' }}</td>
          <td>{{ c.ecosystem || c.category || '—' }}</td>
          <td>{{ c.license || '—' }}</td>
        </tr>
      </tbody>
    </table>
    <PaginationBar v-if="total > size" :total="total" :page="page" :size="size"
      @update:page="(p) => { page = p; loadComponents() }"
      @update:size="(s) => { size = s; page = 1; loadComponents() }" />
  </section>
</template>

<style scoped>
.panel { border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-4); margin-bottom: var(--space-4); background: var(--bg-surface); }
.panel__head { display: flex; justify-content: space-between; align-items: center; gap: var(--space-3); }
.panel__title { margin: 0 0 var(--space-3); font-size: var(--fs-h4); display: flex; gap: var(--space-2); align-items: baseline; }
.kv { display: grid; grid-template-columns: 120px 1fr; gap: var(--space-1) var(--space-3); margin: 0; }
.kv dt { color: var(--text-secondary); }
.kv dd { margin: 0; word-break: break-all; }
.chip { display: inline-block; margin: 0 4px 4px 0; padding: 0 6px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl .col-seq { width: 44px; color: var(--text-secondary); }
.tbl--layers { table-layout: fixed; }
.tbl--layers .col-seq { width: 44px; }
.tbl--layers .col-digest { width: 250px; }
.tbl--layers .col-size { width: 92px; }
.tbl--layers .size { white-space: nowrap; }
.tbl--layers .cmd { white-space: normal; word-break: break-word; overflow-wrap: anywhere; line-height: 1.35; }
.tbl--layers .ellipsis { max-width: 100%; }
.tbl th, .tbl td { text-align: left; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); }
.mono { font-family: var(--font-mono, monospace); }
.ellipsis { display: inline-block; max-width: 320px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.muted { color: var(--text-secondary); }
.feat { display: flex; flex-wrap: wrap; gap: 6px; }
.feat__item { padding: 2px 8px; border: 1px solid var(--border); border-radius: 999px; font-size: var(--fs-small); }
.feat--runtime { color: #2563eb; border-color: #2563eb; }
.feat--framework { color: var(--color-primary); border-color: var(--color-primary); }
.feat--role { color: #d97706; border-color: #d97706; }
.feat--accelerator { color: var(--color-success); border-color: var(--color-success); }
.filters { display: flex; gap: var(--space-2); align-items: center; }
.select { padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: inherit; }
</style>
