<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
/** 构建器在线状态。 */
import { onBeforeUnmount, ref, watch } from 'vue'
import { PhX } from '@phosphor-icons/vue'
import { listImageBuilders, type BuilderStatus } from '@/api/images'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{ (e: 'close'): void }>()
const toast = useToast()
const { formatDate } = useLocale()
const builders = ref<BuilderStatus[]>([])
let timer: ReturnType<typeof setInterval> | null = null

async function load(): Promise<void> {
  try { builders.value = await listImageBuilders() } catch (e) { toast.error((e as Error).message) }
}
function stop(): void { if (timer) { clearInterval(timer); timer = null } }

watch(() => props.visible, (open) => {
  if (open) { void load(); timer = setInterval(load, 3000) } else { stop() }
})
onBeforeUnmount(stop)
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="dialog-overlay" @mousedown.self="emit('close')">
      <div class="dialog" role="dialog" aria-modal="true">
        <header class="dialog__header">
          <h3 class="dialog__title">{{ tt('images.builders', '构建器状态') }}</h3>
          <button class="dialog__close" type="button" @click="emit('close')"><PhX :size="16" weight="bold" /></button>
        </header>
        <div class="dialog__body">
          <p v-if="!builders.length" class="muted">{{ tt('images.buildersEmpty', '暂无构建器（未部署或未心跳）') }}</p>
          <table v-else class="tbl">
            <thead>
              <tr>
                <th>{{ tt('images.node', '节点') }}</th>
                <th>{{ tt('images.mode', '方式') }}</th>
                <th>{{ tt('common.status', '状态') }}</th>
                <th>{{ tt('images.lastSeen', '最后心跳') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="b in builders" :key="b.nodeId">
                <td class="mono">{{ b.nodeId }}</td>
                <td>{{ b.mode }}</td>
                <td><span class="st" :class="b.online ? 'st--on' : 'st--off'">{{ b.online ? tt('images.builderOnline', '在线') : tt('images.builderOffline', '离线') }}</span></td>
                <td>{{ b.lastSeen ? formatDate(b.lastSeen) : '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.dialog-overlay { position: fixed; inset: 0; background: rgba(0,0,0,0.4); display: flex; align-items: center; justify-content: center; z-index: 1000; }
.dialog { width: min(640px, 92vw); background: var(--bg-surface); border-radius: var(--radius-lg); border: 1px solid var(--border); }
.dialog__header { display: flex; justify-content: space-between; align-items: center; padding: var(--space-3) var(--space-4); border-bottom: 1px solid var(--border); }
.dialog__title { margin: 0; font-size: var(--fs-h4); }
.dialog__close { border: none; background: none; cursor: pointer; color: var(--text-secondary); }
.dialog__body { padding: var(--space-4); }
.tbl { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.tbl th, .tbl td { text-align: left; padding: var(--space-1) var(--space-2); border-bottom: 1px solid var(--border); }
.mono { font-family: var(--font-mono, monospace); }
.muted { color: var(--text-secondary); }
.st { padding: 0 6px; border-radius: 999px; border: 1px solid var(--border); }
.st--on { color: var(--color-success); border-color: var(--color-success); }
.st--off { color: var(--color-danger); border-color: var(--color-danger); }
</style>
