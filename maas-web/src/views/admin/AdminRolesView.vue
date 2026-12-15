<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AdminRolesView 角色管理（内置 + 租户自定义；权限矩阵编辑）。
 */
import { computed, onMounted, ref } from 'vue'
import { PhPlus } from '@phosphor-icons/vue'
import { ConfirmDialog, DataTable, ErrorState, FormDialog } from '@/components/common'
import { createRole, deleteRole, getRole, listRoles, listTenantOptions, updateRole, type AdminRole, type AdminTenantOption } from '@/api/admin'
import PermissionMatrix from '@/components/admin/PermissionMatrix.vue'
import TenantSelector from '@/components/admin/TenantSelector.vue'
import { useToast } from '@/composables/useToast'
import { useAuthStore } from '@/stores/auth'
import { isPlatformAdmin } from '@/utils/authRole'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { useDraftForm } from '@/composables/useDraftForm'

const toast = useToast()
const auth = useAuthStore()
const tenantId = ref(isPlatformAdmin() ? '0' : String(auth.tenantId))
const rows = ref<AdminRole[]>([])
const loading = ref(false)
const tenantOptions = ref<AdminTenantOption[]>([])
const failed = ref(false)

const dialogVisible = ref(false)
const editing = ref<AdminRole | null>(null)
const form = ref({ code: '', name: '', description: '', permissions: '{}' })
const draftEnabled = computed(() => !editing.value)
const draft = useDraftForm('admin-role', form, draftEnabled)
const confirmDelete = ref<AdminRole | null>(null)
const detailVisible = ref(false)
const detailRole = ref<AdminRole | null>(null)

const columns: ColumnDef<AdminRole>[] = [
  { key: 'code', label: tt('admin.role.code', '角色码'), width: 160 },
  { key: 'name', label: tt('admin.role.name', '显示名'), minWidth: 140 },
  { key: 'description', label: tt('admin.role.description', '描述'), minWidth: 180, formatter: (v) => (v ? String(v) : '—') },
  { key: 'isSystem', label: tt('admin.role.type', '类型'), width: 110 },
  { key: 'actions', label: tt('common.actions', '操作'), width: 160, fixed: 'right', align: 'right' }
]

async function load(): Promise<void> {
  loading.value = true
  try {
    rows.value = await listRoles(tenantId.value)
    failed.value = false
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  editing.value = null
  form.value = { code: '', name: '', description: '', permissions: '{}' }
  draft.restore()
  dialogVisible.value = true
}

async function openDetail(row: AdminRole): Promise<void> {
  detailRole.value = await getRole(row.id).catch(() => row)
  detailVisible.value = true
}

function openEdit(row: AdminRole): void {
  editing.value = row
  form.value = {
    code: row.code,
    name: row.name,
    description: row.description ?? '',
    permissions: row.permissions ?? '{}'
  }
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  try {
    if (editing.value) {
      await updateRole(editing.value.id, {
        name: form.value.name,
        description: form.value.description,
        permissions: form.value.permissions
      })
    } else {
      await createRole({
        tenantId: tenantId.value,
        code: form.value.code.trim(),
        name: form.value.name,
        description: form.value.description,
        permissions: form.value.permissions
      })
    }
    if (!editing.value) draft.clear()
    toast.success(tt('common.save', '保存'))
    dialogVisible.value = false
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function doDelete(): Promise<void> {
  const row = confirmDelete.value
  confirmDelete.value = null
  if (!row) return
  try {
    await deleteRole(row.id)
    toast.success(tt('common.delete', '删除'))
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function tenantName(id: string): string {
  return tenantOptions.value.find((o) => o.id === id)?.name || id
}

onMounted(async () => {
  tenantOptions.value = await listTenantOptions().catch(() => [])
  await load()
})
</script>

<template>
  <div>
    <div class="toolbar">
      <TenantSelector v-model="tenantId" @change="load" />
      <button class="btn btn--primary" type="button" @click="openCreate">
        <PhPlus :size="15" /> {{ tt('admin.role.new', '新建角色') }}
      </button>
    </div>
    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="load()" />
    <template v-else>
      <DataTable :columns="columns" :rows="rows" :loading="loading" :empty-title="tt('admin.role.new', '角色')">
        <template #cell-isSystem="{ value }">
          <span class="badge">{{ value ? tt('admin.role.system', '系统') : tt('admin.role.custom', '自定义') }}</span>
        </template>
        <template #cell-actions="{ row }">
          <button class="link" type="button" @click="openDetail(row)">{{ tt('common.detail', '详情') }}</button>
          <button class="link" type="button" @click="openEdit(row)">{{ tt('common.edit', '编辑') }}</button>
          <button v-if="!row.isSystem" class="link link--danger" type="button" @click="confirmDelete = row">
            {{ tt('common.delete', '删除') }}
          </button>
        </template>
      </DataTable>
    </template>

    <Teleport to="body">
      <div v-if="dialogVisible" class="overlay" @mousedown.self="dialogVisible = false">
        <FormDialog :title="editing ? tt('admin.role.edit', '编辑角色') : tt('admin.role.new', '新建角色')" width="560px" @close="dialogVisible = false">
          <div class="dialog__body">
          <label class="field"><span>{{ tt('admin.role.code', '角色码') }}</span>
            <input v-model="form.code" class="control" :disabled="!!editing" />
          </label>
          <label class="field"><span>{{ tt('admin.role.name', '显示名') }}</span><input v-model="form.name" class="control" /></label>
          <label class="field"><span>{{ tt('admin.role.description', '描述') }}</span><input v-model="form.description" class="control" /></label>
          <div class="field">
            <span>{{ tt('admin.permission.title', '权限') }}</span>
            <PermissionMatrix v-model="form.permissions" />
          </div>
          </div>
          <template #footer>
            <button class="btn" type="button" @click="dialogVisible = false">{{ tt('common.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" @click="submit">{{ tt('common.save', '保存') }}</button>
          </template>
        </FormDialog>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="detailVisible" class="drawer-mask" @mousedown.self="detailVisible = false">
        <aside class="drawer">
          <header class="drawer__head">
            <h3>{{ tt('admin.role.detail', '角色详情') }}</h3>
            <button class="link" type="button" @click="detailVisible = false">{{ tt('common.close', '关闭') }}</button>
          </header>
          <dl v-if="detailRole" class="kv">
            <div><dt>{{ tt('admin.role.code', '角色码') }}</dt><dd>{{ detailRole.code }}</dd></div>
            <div><dt>{{ tt('admin.role.name', '显示名') }}</dt><dd>{{ detailRole.name || '—' }}</dd></div>
            <div><dt>{{ tt('admin.role.description', '描述') }}</dt><dd>{{ detailRole.description || '—' }}</dd></div>
            <div><dt>{{ tt('admin.role.type', '类型') }}</dt><dd>{{ detailRole.isSystem ? tt('admin.role.system', '系统') : tt('admin.role.custom', '自定义') }}</dd></div>
            <div><dt>{{ tt('admin.role.tenantId', '租户') }}</dt><dd>{{ tenantName(detailRole.tenantId) }}</dd></div>
          </dl>
          <div v-if="detailRole" class="detail-perm">
            <span class="field__label">{{ tt('admin.permission.title', '权限') }}</span>
            <PermissionMatrix :model-value="detailRole.permissions || '{}'" readonly />
          </div>
          <div class="drawer__foot">
            <button class="btn btn--primary" type="button" @click="detailVisible = false; openEdit(detailRole!)">
              {{ tt('common.edit', '编辑') }}
            </button>
          </div>
        </aside>
      </div>
    </Teleport>

    <ConfirmDialog
      :visible="!!confirmDelete"
      :title="tt('common.delete', '删除')"
      :message="tt('admin.role.deleteConfirm', '确定删除角色「{name}」？', { name: confirmDelete?.name || '' })"
      :danger="true"
      @confirm="doDelete"
      @update:visible="(v) => { if (!v) confirmDelete = null }"
    />
  </div>
</template>

<style scoped>
.toolbar { display: flex; align-items: flex-end; gap: var(--space-3); margin-bottom: var(--space-3); }
.badge { padding: 1px 8px; border-radius: 999px; border: 1px solid var(--border); font-size: var(--fs-caption); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; margin-left: var(--space-2); }
.link--danger { color: var(--color-danger); }
.drawer-mask { position: fixed; inset: 0; z-index: 1000; background: var(--overlay); display: flex; justify-content: flex-end; }
.drawer { width: 480px; height: 100%; overflow: auto; background: var(--bg-elevated); border-left: 1px solid var(--border); padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-3); }
.drawer__head { display: flex; align-items: center; justify-content: space-between; }
.drawer__head h3 { margin: 0; font-size: var(--fs-h3); }
.drawer__foot { display: flex; justify-content: flex-end; }
.kv { display: flex; flex-direction: column; gap: var(--space-2); margin: 0; }
.kv div { display: flex; justify-content: space-between; gap: var(--space-3); border-bottom: 1px dashed var(--border); padding-bottom: var(--space-1); }
.kv dt { color: var(--text-tertiary); font-size: var(--fs-small); }
.kv dd { margin: 0; color: var(--text-primary); text-align: right; }
.detail-perm { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { font-size: var(--fs-caption); color: var(--text-tertiary); }
.overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog { width: 560px; max-height: calc(100vh - 32px); overflow: auto; background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-3); }
.dialog__title { margin: 0; font-size: var(--fs-h3); }
.dialog__body { display: flex; flex-direction: column; gap: var(--space-3); padding: var(--space-5); }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-2); }
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
</style>
