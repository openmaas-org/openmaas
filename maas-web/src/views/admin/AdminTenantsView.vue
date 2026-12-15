<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AdminTenantsView 租户管理：列表 + 详情抽屉 + 编辑（名称/描述/默认角色）+ 启停/软删。
 */
import { computed, onMounted, ref } from 'vue'
import { PhPlus } from '@phosphor-icons/vue'
import { ConfirmDialog, DataTable, ErrorState, FormDialog, PaginationBar, SearchInput, StatusTag } from '@/components/common'
import { createTenant, deleteTenant, getTenant, listRoles, listTenants, setTenantStatus, updateTenant, type AdminRole, type AdminTenant } from '@/api/admin'
import { usePageSize } from '@/composables/usePageSize'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { useDraftForm } from '@/composables/useDraftForm'

const toast = useToast()
const { formatDate } = useLocale()
const rows = ref<AdminTenant[]>([])
const roles = ref<AdminRole[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('admin.tenants', 10)
const keyword = ref('')
const loading = ref(false)
const failed = ref(false)

const dialogVisible = ref(false)
const editing = ref<AdminTenant | null>(null)
const form = ref({ code: '', domain: '', name: '', description: '', defaultRole: '', status: 'active' })
const draftEnabled = computed(() => !editing.value)
const draft = useDraftForm('admin-tenant', form, draftEnabled)

const detailVisible = ref(false)
const detailTenant = ref<AdminTenant | null>(null)
const confirmDelete = ref<AdminTenant | null>(null)

const columns: ColumnDef<AdminTenant>[] = [
  { key: 'code', label: tt('admin.tenant.code', '编码'), width: 150 },
  { key: 'domain', label: tt('admin.tenant.domain', '域名'), width: 180, formatter: (v) => (v ? String(v) : '—') },
  { key: 'name', label: tt('admin.tenant.name', '名称'), minWidth: 160 },
  { key: 'description', label: tt('admin.tenant.description', '描述'), minWidth: 180, formatter: (v) => (v ? String(v) : '—') },
  { key: 'status', label: tt('common.status', '状态'), width: 100 },
  { key: 'actions', label: tt('common.actions', '操作'), width: 240, fixed: 'right', align: 'right' }
]

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    const res = await listTenants({ page: page.value, size: size.value, keyword: keyword.value || undefined })
    rows.value = res.items
    total.value = res.total
    failed.value = false
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  editing.value = null
  form.value = { code: '', domain: '', name: '', description: '', defaultRole: '', status: 'active' }
  draft.restore()
  dialogVisible.value = true
}

function openEdit(row: AdminTenant): void {
  editing.value = row
  form.value = {
    code: row.code,
    domain: row.domain ?? '',
    name: row.name,
    description: row.description ?? '',
    defaultRole: row.defaultRole ?? '',
    status: row.status || 'active'
  }
  dialogVisible.value = true
}

async function openDetail(row: AdminTenant): Promise<void> {
  detailTenant.value = await getTenant(row.id).catch(() => row)
  detailVisible.value = true
}

async function submit(): Promise<void> {
  try {
    if (editing.value) {
      await updateTenant(editing.value.id, {
        name: form.value.name,
        domain: form.value.domain,
        description: form.value.description,
        defaultRole: form.value.defaultRole || undefined,
        status: form.value.status
      })
    } else {
      await createTenant({
        code: form.value.code.trim(),
        domain: form.value.domain.trim() || undefined,
        name: form.value.name.trim(),
        description: form.value.description || undefined,
        defaultRole: form.value.defaultRole || undefined
      })
    }
    if (!editing.value) draft.clear()
    toast.success(tt('common.save', '保存'))
    dialogVisible.value = false
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function toggle(row: AdminTenant): Promise<void> {
  try {
    await setTenantStatus(row.id, row.status === 'active' ? 'disabled' : 'active')
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function doDelete(): Promise<void> {
  const row = confirmDelete.value
  confirmDelete.value = null
  if (!row) return
  try {
    await deleteTenant(row.id)
    toast.success(tt('common.delete', '删除'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

const hasRows = computed(() => rows.value.length > 0)
onMounted(async () => {
  roles.value = await listRoles().catch(() => [])
  await fetchList()
})
</script>

<template>
  <div>
    <div class="toolbar">
      <SearchInput v-model="keyword" :placeholder="tt('admin.tenant.name', '名称')" @update:model-value="() => { page = 1; fetchList() }" />
      <button class="btn btn--primary" type="button" @click="openCreate">
        <PhPlus :size="15" /> {{ tt('admin.tenant.new', '新建租户') }}
      </button>
    </div>
    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="fetchList()" />
    <template v-else>
      <DataTable :columns="columns" :rows="rows" :loading="loading" :empty-title="tt('admin.tenant.new', '租户')">
        <template #cell-status="{ value }">
          <StatusTag :status="String(value)" type="account" />
        </template>
        <template #cell-actions="{ row }">
          <button class="link" type="button" @click="openDetail(row)">{{ tt('common.detail', '详情') }}</button>
          <button class="link" type="button" @click="openEdit(row)">{{ tt('common.edit', '编辑') }}</button>
          <button v-if="row.id !== '0'" class="link" type="button" @click="toggle(row)">
            {{ row.status === 'active' ? tt('admin.tenant.disable', '停用') : tt('admin.tenant.enable', '启用') }}
          </button>
          <button class="link link--danger" type="button" @click="confirmDelete = row">{{ tt('common.delete', '删除') }}</button>
        </template>
      </DataTable>
      <PaginationBar v-if="hasRows" :total="total" :page="page" :size="size" @update:page="(p) => { page = p; fetchList() }" @update:size="(s) => { size = s; page = 1; fetchList() }" />
    </template>

    <Teleport to="body">
      <div v-if="detailVisible" class="drawer-mask" @mousedown.self="detailVisible = false">
        <aside class="drawer">
          <header class="drawer__head">
            <h3>{{ tt('admin.tenant.detail', '租户详情') }}</h3>
            <button class="link" type="button" @click="detailVisible = false">{{ tt('common.close', '关闭') }}</button>
          </header>
          <dl v-if="detailTenant" class="kv">
            <div><dt>{{ tt('admin.tenant.code', '编码') }}</dt><dd>{{ detailTenant.code }}</dd></div>
            <div><dt>{{ tt('admin.tenant.domain', '域名') }}</dt><dd>{{ detailTenant.domain || '—' }}</dd></div>
            <div><dt>{{ tt('admin.tenant.name', '名称') }}</dt><dd>{{ detailTenant.name }}</dd></div>
            <div><dt>{{ tt('admin.tenant.description', '描述') }}</dt><dd>{{ detailTenant.description || '—' }}</dd></div>
            <div><dt>{{ tt('common.status', '状态') }}</dt><dd><StatusTag :status="detailTenant.status" type="account" /></dd></div>
            <div><dt>{{ tt('admin.tenant.defaultRole', '默认角色') }}</dt><dd>{{ detailTenant.defaultRole || '—' }}</dd></div>
            <div><dt>{{ tt('admin.tenant.quota', '配额') }}</dt><dd class="mono">{{ detailTenant.quotaJson || '—' }}</dd></div>
            <div><dt>{{ tt('admin.tenant.createdAt', '创建时间') }}</dt><dd>{{ detailTenant.createdAt ? formatDate(detailTenant.createdAt) : '—' }}</dd></div>
          </dl>
          <div v-if="detailTenant" class="drawer__foot">
            <button class="btn btn--primary" type="button" @click="detailVisible = false; openEdit(detailTenant)">
              {{ tt('common.edit', '编辑') }}
            </button>
          </div>
        </aside>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="dialogVisible" class="overlay" @mousedown.self="dialogVisible = false">
        <FormDialog :title="editing ? tt('admin.tenant.edit', '编辑租户') : tt('admin.tenant.new', '新建租户')" width="440px" @close="dialogVisible = false">
          <div class="dialog__body">
          <label class="field"><span>{{ tt('admin.tenant.code', '编码') }}</span><input v-model="form.code" class="control" :disabled="!!editing" /></label>
          <label class="field"><span>{{ tt('admin.tenant.domain', '域名') }}</span><input v-model="form.domain" class="control" placeholder="acme.example.com" /></label>
          <label class="field"><span>{{ tt('admin.tenant.name', '名称') }}</span><input v-model="form.name" class="control" /></label>
          <label class="field"><span>{{ tt('admin.tenant.description', '描述') }}</span><input v-model="form.description" class="control" /></label>
          <label v-if="editing" class="field"><span>{{ tt('common.status', '状态') }}</span>
            <select v-model="form.status" class="control">
              <option value="active">{{ tt('accountStatus.active', '已启用') }}</option>
              <option value="disabled">{{ tt('accountStatus.disabled', '已停用') }}</option>
            </select>
          </label>
          <label class="field"><span>{{ tt('admin.tenant.defaultRole', '默认角色') }}</span>
            <select v-model="form.defaultRole" class="control">
              <option value="">{{ tt('admin.tenant.defaultRoleNone', '不指定') }}</option>
              <option v-for="r in roles" :key="r.code" :value="r.code">{{ r.name || r.code }}</option>
            </select>
          </label>
          </div>
          <template #footer>
            <button class="btn" type="button" @click="dialogVisible = false">{{ tt('common.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" @click="submit">{{ tt('common.save', '保存') }}</button>
          </template>
        </FormDialog>
      </div>
    </Teleport>

    <ConfirmDialog
      :visible="!!confirmDelete"
      :title="tt('common.delete', '删除')"
      :message="tt('admin.tenant.deleteConfirm', '确定删除租户「{name}」？', { name: confirmDelete?.name || '' })"
      :danger="true"
      @confirm="doDelete"
      @update:visible="(v) => { if (!v) confirmDelete = null }"
    />
  </div>
</template>

<style scoped>
.toolbar { display: flex; gap: var(--space-2); margin-bottom: var(--space-3); }
.link { border: none; background: none; color: var(--color-primary); cursor: pointer; margin-left: var(--space-2); }
.link--danger { color: var(--color-danger); }
.badge { padding: 1px 8px; border-radius: 999px; border: 1px solid var(--border); font-size: var(--fs-caption); }
.badge--active { color: var(--color-success); border-color: var(--color-success); }
.badge--disabled { color: var(--text-tertiary); }
.overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog { width: 440px; background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-3); }
.dialog__title { margin: 0; font-size: var(--fs-h3); }
.dialog__body { display: flex; flex-direction: column; gap: var(--space-3); padding: var(--space-5); }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-2); }
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
.drawer-mask { position: fixed; inset: 0; z-index: 1000; background: var(--overlay); display: flex; justify-content: flex-end; }
.drawer { width: 420px; height: 100%; overflow: auto; background: var(--bg-elevated); border-left: 1px solid var(--border); padding: var(--space-5); }
.drawer__head { display: flex; align-items: center; justify-content: space-between; margin-bottom: var(--space-4); }
.drawer__head h3 { margin: 0; font-size: var(--fs-h3); }
.drawer__foot { display: flex; justify-content: flex-end; margin-top: var(--space-4); }
.kv { display: flex; flex-direction: column; gap: var(--space-2); margin: 0; }
.kv div { display: flex; justify-content: space-between; gap: var(--space-3); border-bottom: 1px dashed var(--border); padding-bottom: var(--space-1); }
.kv dt { color: var(--text-tertiary); font-size: var(--fs-small); }
.kv dd { margin: 0; color: var(--text-primary); text-align: right; word-break: break-all; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: var(--fs-mono); }
</style>
