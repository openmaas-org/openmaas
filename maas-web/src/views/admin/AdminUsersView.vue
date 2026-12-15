<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AdminUsersView 用户管理：列表 + 详情抽屉 + 编辑（显示名/邮箱/角色）+ 启停/重置密码/软删。
 */
import { computed, onMounted, ref } from 'vue'
import { PhPlus } from '@phosphor-icons/vue'
import { ConfirmDialog, DataTable, ErrorState, FormDialog, PaginationBar, SearchInput, StatusTag } from '@/components/common'
import {
  createUser, deleteUser, getUser, listRoles, listTenantOptions, listUsers, resetUserPassword,
  setUserStatus, updateUser,
  type AdminRole, type AdminTenantOption, type AdminUser
} from '@/api/admin'
import { usePageSize } from '@/composables/usePageSize'
import { useToast } from '@/composables/useToast'
import { useLocale } from '@/composables/useLocale'
import type { ColumnDef } from '@/types/ui'
import { tt } from '@/utils/i18nText'
import { useDraftForm } from '@/composables/useDraftForm'

const toast = useToast()
const { formatDate } = useLocale()
const rows = ref<AdminUser[]>([])
const roles = ref<AdminRole[]>([])
const total = ref(0)
const page = ref(1)
const { size } = usePageSize('admin.users', 10)
const keyword = ref('')
const tenantFilter = ref('')
const tenantOptions = ref<AdminTenantOption[]>([])
const loading = ref(false)
const failed = ref(false)

const dialogVisible = ref(false)
const editing = ref<AdminUser | null>(null)
const form = ref({ tenantId: '0', username: '', displayName: '', email: '', description: '', password: '', status: 'active', roles: [] as string[] })
const draftEnabled = computed(() => !editing.value)
const draft = useDraftForm('admin-user', form, draftEnabled)

const detailVisible = ref(false)
const detailUser = ref<AdminUser | null>(null)

const resetVisible = ref(false)
const resetTarget = ref<AdminUser | null>(null)
const newPassword = ref('')
const confirmDelete = ref<AdminUser | null>(null)

const columns: ColumnDef<AdminUser>[] = [
  { key: 'tenantId', label: tt('admin.user.tenant', '所属租户'), width: 140 },
  { key: 'username', label: tt('admin.user.username', '登录名'), width: 160 },
  { key: 'displayName', label: tt('admin.user.displayName', '显示名'), minWidth: 140 },
  { key: 'email', label: tt('admin.user.email', '邮箱'), minWidth: 160, formatter: (v) => (v ? String(v) : '—') },
  { key: 'roles', label: tt('admin.user.roles', '角色'), width: 180, formatter: (v) => (Array.isArray(v) ? v.join(', ') : '—') },
  { key: 'status', label: tt('common.status', '状态'), width: 90 },
  { key: 'actions', label: tt('common.actions', '操作'), width: 280, fixed: 'right', align: 'right' }
]

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    const res = await listUsers({
      page: page.value,
      size: size.value,
      keyword: keyword.value || undefined,
      tenantId: tenantFilter.value || undefined
    })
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
  form.value = { tenantId: tenantOptions.value[0]?.id || '0', username: '', displayName: '', email: '', description: '', password: '', status: 'active', roles: [] }
  draft.restore()
  dialogVisible.value = true
  void loadRoles(form.value.tenantId)
}

async function openEdit(row: AdminUser): Promise<void> {
  const full = await getUser(row.id).catch(() => row)
  editing.value = full
  form.value = {
    tenantId: full.tenantId,
    username: full.username,
    displayName: full.displayName ?? '',
    email: full.email ?? '',
    description: full.description ?? '',
    password: '',
    status: full.status || 'active',
    roles: full.roles ?? []
  }
  dialogVisible.value = true
  void loadRoles(full.tenantId)
}

async function openDetail(row: AdminUser): Promise<void> {
  detailUser.value = await getUser(row.id).catch(() => row)
  detailVisible.value = true
}

async function submit(): Promise<void> {
  if (editing.value) {
    try {
      await updateUser(editing.value.id, {
        displayName: form.value.displayName,
        email: form.value.email,
        description: form.value.description,
        status: form.value.status,
        roles: form.value.roles
      })
      toast.success(tt('common.save', '保存'))
      dialogVisible.value = false
      await fetchList()
    } catch (e) {
      toast.error((e as Error).message)
    }
    return
  }
  if (!form.value.username.trim()) {
    toast.error(tt('admin.user.err.username', '请输入登录名'))
    return
  }
  if (form.value.password.length < 8) {
    toast.error(tt('admin.user.err.password', '密码至少 8 位'))
    return
  }
  try {
    await createUser({
      tenantId: form.value.tenantId,
      username: form.value.username.trim(),
      displayName: form.value.displayName.trim(),
      email: form.value.email.trim() || undefined,
      description: form.value.description.trim() || undefined,
      password: form.value.password,
      roles: form.value.roles
    })
    draft.clear()
    toast.success(tt('common.create', '创建'))
    dialogVisible.value = false
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

function askReset(row: AdminUser): void {
  resetTarget.value = row
  newPassword.value = ''
  resetVisible.value = true
}

async function doReset(): Promise<void> {
  if (!resetTarget.value || newPassword.value.length < 8) return
  try {
    await resetUserPassword(resetTarget.value.id, newPassword.value)
    toast.success(tt('admin.user.resetPassword', '重置密码'))
    resetVisible.value = false
  } catch (e) {
    toast.error((e as Error).message)
  }
}

async function toggle(row: AdminUser): Promise<void> {
  try {
    await setUserStatus(row.id, row.status === 'active' ? 'disabled' : 'active')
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
    await deleteUser(row.id)
    toast.success(tt('common.delete', '删除'))
    await fetchList()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

const hasRows = computed(() => rows.value.length > 0)
function tenantName(id: string): string {
  return tenantOptions.value.find((o) => o.id === id)?.name || id
}

async function loadRoles(tenant: string): Promise<void> {
  roles.value = await listRoles(tenant).catch(() => [])
}

function onTenantChange(): void {
  if (!editing.value) void loadRoles(form.value.tenantId)
}

onMounted(async () => {
  tenantOptions.value = await listTenantOptions().catch(() => [])
  await fetchList()
})
</script>

<template>
  <div>
    <div class="toolbar">
      <select v-model="tenantFilter" class="control" @change="() => { page = 1; fetchList() }">
        <option value="">{{ tt('admin.user.allTenants', '全部租户') }}</option>
        <option v-for="o in tenantOptions" :key="o.id" :value="o.id">{{ o.name }}</option>
      </select>
      <SearchInput v-model="keyword" :placeholder="tt('admin.user.username', '登录名')" @update:model-value="() => { page = 1; fetchList() }" />
      <button class="btn btn--primary" type="button" @click="openCreate">
        <PhPlus :size="15" /> {{ tt('admin.user.new', '新建用户') }}
      </button>
    </div>
    <ErrorState v-if="failed && !loading" :message="tt('common.loadFailed', '数据加载失败')" @retry="fetchList()" />
    <template v-else>
      <DataTable :columns="columns" :rows="rows" :loading="loading" :empty-title="tt('admin.user.new', '用户')">
        <template #cell-username="{ value, row }">
          <button class="link-text" type="button" @click="openDetail(row)">{{ value }}</button>
        </template>
        <template #cell-tenantId="{ row }">
          {{ tenantName(row.tenantId) }}
        </template>
        <template #cell-status="{ value }">
          <StatusTag :status="String(value)" type="account" />
        </template>
        <template #cell-actions="{ row }">
          <button class="link" type="button" @click="openDetail(row)">{{ tt('common.detail', '详情') }}</button>
          <button class="link" type="button" @click="openEdit(row)">{{ tt('common.edit', '编辑') }}</button>
          <button class="link" type="button" @click="askReset(row)">{{ tt('admin.user.resetPassword', '重置密码') }}</button>
          <button class="link" type="button" @click="toggle(row)">
            {{ row.status === 'active' ? tt('admin.tenant.disable', '停用') : tt('admin.tenant.enable', '启用') }}
          </button>
          <button class="link link--danger" type="button" @click="confirmDelete = row">{{ tt('common.delete', '删除') }}</button>
        </template>
      </DataTable>
      <PaginationBar v-if="hasRows" :total="total" :page="page" :size="size" @update:page="(p) => { page = p; fetchList() }" @update:size="(s) => { size = s; page = 1; fetchList() }" />
    </template>

    <!-- 详情抽屉 -->
    <Teleport to="body">
      <div v-if="detailVisible" class="drawer-mask" @mousedown.self="detailVisible = false">
        <aside class="drawer">
          <header class="drawer__head">
            <h3>{{ tt('admin.user.detail', '用户详情') }}</h3>
            <button class="link" type="button" @click="detailVisible = false">{{ tt('common.close', '关闭') }}</button>
          </header>
          <dl v-if="detailUser" class="kv">
            <div><dt>{{ tt('admin.user.username', '登录名') }}</dt><dd>{{ detailUser.username }}</dd></div>
            <div><dt>{{ tt('admin.user.displayName', '显示名') }}</dt><dd>{{ detailUser.displayName || '—' }}</dd></div>
            <div><dt>{{ tt('admin.user.tenant', '所属租户') }}</dt><dd>{{ tenantName(detailUser.tenantId) }}</dd></div>
            <div><dt>{{ tt('admin.user.email', '邮箱') }}</dt><dd>{{ detailUser.email || '—' }}</dd></div>
            <div><dt>{{ tt('admin.user.description', '描述') }}</dt><dd>{{ detailUser.description || '—' }}</dd></div>
            <div><dt>{{ tt('admin.user.roles', '角色') }}</dt><dd>{{ (detailUser.roles ?? []).join(', ') || '—' }}</dd></div>
            <div><dt>{{ tt('common.status', '状态') }}</dt><dd><StatusTag :status="detailUser.status" type="account" /></dd></div>
            <div><dt>{{ tt('admin.user.platformAdmin', '平台管理员') }}</dt><dd>{{ detailUser.isPlatformAdmin ? '✓' : '—' }}</dd></div>
            <div><dt>{{ tt('admin.user.mustChange', '需改密') }}</dt><dd>{{ detailUser.mustChangePassword ? '✓' : '—' }}</dd></div>
            <div><dt>{{ tt('admin.tenant.createdAt', '创建时间') }}</dt><dd>{{ detailUser.createdAt ? formatDate(detailUser.createdAt) : '—' }}</dd></div>
          </dl>
          <div v-if="detailUser" class="drawer__foot">
            <button class="btn btn--primary" type="button" @click="detailVisible = false; openEdit(detailUser)">
              {{ tt('common.edit', '编辑') }}
            </button>
          </div>
        </aside>
      </div>
    </Teleport>

    <!-- 新建/编辑弹窗 -->
    <Teleport to="body">
      <div v-if="dialogVisible" class="overlay" @mousedown.self="dialogVisible = false">
        <FormDialog :title="editing ? tt('admin.user.edit', '编辑用户') : tt('admin.user.new', '新建用户')" width="460px" @close="dialogVisible = false">
          <div class="dialog__body">
          <label class="field"><span>{{ tt('admin.user.username', '登录名') }}</span><input v-model="form.username" class="control" :disabled="!!editing" /></label>
          <label class="field"><span>{{ tt('admin.user.tenant', '所属租户') }}</span>
            <select v-model="form.tenantId" class="control" :disabled="!!editing" @change="onTenantChange">
              <option v-for="o in tenantOptions" :key="o.id" :value="o.id">{{ o.name }}</option>
            </select>
          </label>
          <label class="field"><span>{{ tt('admin.user.displayName', '显示名') }}</span><input v-model="form.displayName" class="control" /></label>
          <label class="field"><span>{{ tt('admin.user.email', '邮箱') }}</span><input v-model="form.email" class="control" /></label>
          <label class="field"><span>{{ tt('admin.user.description', '描述') }}</span><input v-model="form.description" class="control" /></label>
          <label v-if="editing" class="field"><span>{{ tt('common.status', '状态') }}</span>
            <select v-model="form.status" class="control">
              <option value="active">{{ tt('accountStatus.active', '已启用') }}</option>
              <option value="disabled">{{ tt('accountStatus.disabled', '已停用') }}</option>
            </select>
          </label>
          <label v-if="!editing" class="field"><span>{{ tt('admin.user.password', '初始密码') }}</span><input v-model="form.password" type="password" class="control" /></label>
          <div class="field">
            <span>{{ tt('admin.user.roles', '角色') }}</span>
            <label v-for="r in roles" :key="r.code" class="checkbox">
              <input v-model="form.roles" type="checkbox" :value="r.code" /> {{ r.name || r.code }}
            </label>
          </div>
          </div>
          <template #footer>
            <button class="btn" type="button" @click="dialogVisible = false">{{ tt('common.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" @click="submit">{{ tt('common.save', '保存') }}</button>
          </template>
        </FormDialog>
      </div>
      <div v-if="resetVisible" class="overlay" @mousedown.self="resetVisible = false">
        <FormDialog :title="tt('admin.user.resetPassword', '重置密码')" width="420px" @close="resetVisible = false">
          <div class="dialog__body">
            <label class="field"><span>{{ tt('admin.user.newPassword', '新密码') }}</span><input v-model="newPassword" type="password" class="control" /></label>
          </div>
          <template #footer>
            <button class="btn" type="button" @click="resetVisible = false">{{ tt('common.cancel', '取消') }}</button>
            <button class="btn btn--primary" type="button" @click="doReset">{{ tt('common.save', '保存') }}</button>
          </template>
        </FormDialog>
      </div>
    </Teleport>

    <ConfirmDialog
      :visible="!!confirmDelete"
      :title="tt('common.delete', '删除')"
      :message="tt('admin.user.deleteConfirm', '确定删除用户「{name}」？', { name: confirmDelete?.username || '' })"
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
.link-text { border: none; background: none; color: var(--color-primary); cursor: pointer; padding: 0; }
.overlay { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog { width: 460px; max-height: calc(100vh - 32px); overflow: auto; background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-3); }
.dialog__title { margin: 0; font-size: var(--fs-h3); }
.dialog__body { display: flex; flex-direction: column; gap: var(--space-3); padding: var(--space-5); }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-2); }
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.checkbox { display: flex; align-items: center; gap: var(--space-1); color: var(--text-primary); }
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
.kv dd { margin: 0; color: var(--text-primary); text-align: right; }
</style>
