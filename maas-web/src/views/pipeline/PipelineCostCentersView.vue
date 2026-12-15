<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 成本中心树与月度预算。 */
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { PhArrowLeft, PhPencil, PhPlus, PhTrash } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import {
  createPipelineCostCenter,
  deletePipelineCostCenter,
  getPipelineBudgetSummary,
  getPipelineSettings,
  listPipelineBudgets,
  listPipelineCostCenters,
  setPipelineBudget,
  updatePipelineCostCenter,
  listPipelineApprovalRules,
  createPipelineApprovalRule,
  deletePipelineApprovalRule,
  type PipelineApprovalRule,
  type PipelineCostCenter
} from '@/api/pipeline'
import { useToast } from '@/composables/useToast'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const toast = useToast()
const centers = ref<PipelineCostCenter[]>([])
const budgets = ref<Record<string, number>>({})
const periodMonth = ref(new Date().toISOString().slice(0, 7))
const form = ref<{ type: 'DEPARTMENT' | 'PROJECT'; code: string; name: string; parentId: string }>({
  type: 'PROJECT', code: '', name: '', parentId: ''
})
const loading = ref(false)
const editingId = ref('')
const approvalEnabled = ref(false)
const rules = ref<PipelineApprovalRule[]>([])
const summary = ref<Record<string, { actualCny: number; budgetCny: number; remainingCny: number }>>({})
const ruleForm = ref({ name: '', pathType: '', minEstimatedCny: 0, requiredApprovals: 1, levelsJson: '[{"role":"TENANT_ADMIN","count":1}]' })

const departments = computed(() => centers.value.filter((c) => c.type === 'DEPARTMENT'))

/** 父层级展示。 */
function parentName(center: PipelineCostCenter): string {
  return centers.value.find((c) => String(c.id) === String(center.parentId))?.name || '—'
}

/** 加载。 */
async function load(): Promise<void> {
  loading.value = true
  try {
    centers.value = await listPipelineCostCenters()
    const rows = await listPipelineBudgets(periodMonth.value)
    const map: Record<string, number> = {}
    rows.forEach((row) => { if (row.costCenterId != null) map[String(row.costCenterId)] = Number(row.amountCny || 0) })
    budgets.value = map
    const rowsSummary = await getPipelineBudgetSummary(periodMonth.value).catch(() => [])
    summary.value = Object.fromEntries(rowsSummary.map((r) => [String(r.id), r]))
    approvalEnabled.value = (await getPipelineSettings()).approvalEnabled
    rules.value = approvalEnabled.value ? await listPipelineApprovalRules() : []
  } finally {
    loading.value = false
  }
}

/** 创建审批规则。 */
async function createRule(): Promise<void> {
  if (!ruleForm.value.name.trim()) {
    toast.error(tt('pipelineCostCenter.ruleNameRequired', '规则名称不能为空'))
    return
  }
  try {
    await createPipelineApprovalRule({
      name: ruleForm.value.name.trim(),
      pathType: ruleForm.value.pathType || undefined,
      minEstimatedCny: Number(ruleForm.value.minEstimatedCny || 0),
      requiredApprovals: Math.max(1, Number(ruleForm.value.requiredApprovals || 1)),
      levelsJson: ruleForm.value.levelsJson || undefined,
      enabled: true
    })
    ruleForm.value = { name: '', pathType: '', minEstimatedCny: 0, requiredApprovals: 1, levelsJson: '[{"role":"TENANT_ADMIN","count":1}]' }
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 删除审批规则。 */
async function removeRule(rule: PipelineApprovalRule): Promise<void> {
  if (!window.confirm(tt('pipelineCostCenter.ruleDeleteConfirm', '确认删除该审批规则？'))) return
  try {
    await deletePipelineApprovalRule(rule.id)
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 创建。 */
async function create(): Promise<void> {
  if (!form.value.code.trim() || !form.value.name.trim()) {
    toast.error(tt('pipelineCostCenter.required', '编码和名称不能为空'))
    return
  }
  try {
    await createPipelineCostCenter({
      type: form.value.type,
      code: form.value.code.trim(),
      name: form.value.name.trim(),
      parentId: form.value.parentId || undefined
    })
    form.value = { type: 'PROJECT', code: '', name: '', parentId: '' }
    await load()
    toast.success(tt('pipelineCostCenter.created', '成本中心已创建'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}


/** 进入编辑。 */
function edit(center: PipelineCostCenter): void {
  editingId.value = String(center.id)
  form.value = {
    type: center.type,
    code: center.code,
    name: center.name,
    parentId: center.parentId ? String(center.parentId) : ''
  }
}

/** 取消编辑。 */
function cancelEdit(): void {
  editingId.value = ''
  form.value = { type: 'PROJECT', code: '', name: '', parentId: '' }
}

/** 保存编辑。 */
async function saveEdit(): Promise<void> {
  if (!form.value.code.trim() || !form.value.name.trim()) {
    toast.error(tt('pipelineCostCenter.required', '编码和名称不能为空'))
    return
  }
  try {
    await updatePipelineCostCenter(editingId.value, {
      type: form.value.type,
      code: form.value.code.trim(),
      name: form.value.name.trim(),
      parentId: form.value.parentId || undefined
    })
    cancelEdit()
    await load()
    toast.success(tt('pipelineCostCenter.updated', '成本中心已更新'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}
/** 删除。 */
async function remove(center: PipelineCostCenter): Promise<void> {
  if (!window.confirm(tt('pipelineCostCenter.deleteConfirm', '确认删除该成本中心？'))) return
  try {
    await deletePipelineCostCenter(center.id)
    await load()
  } catch (e) {
    toast.error((e as Error).message)
  }
}

/** 保存预算。 */
async function saveBudget(center: PipelineCostCenter): Promise<void> {
  try {
    await setPipelineBudget(center.id, periodMonth.value, Number(budgets.value[String(center.id)] || 0))
    toast.success(tt('pipelineCostCenter.budgetSaved', '预算已保存'))
  } catch (e) {
    toast.error((e as Error).message)
  }
}

onMounted(() => { void load() })
</script>

<template>
  <div>
    <PageHeader :title="tt('pipelineCostCenter.title', '成本中心与预算')" :subtitle="tt('pipelineCostCenter.subtitle', '平台部门/项目树与月度预算')">
      <template #actions><button class="btn" type="button" @click="router.push('/pipeline')"><PhArrowLeft :size="15" />{{ tt('common.back', '返回') }}</button></template>
    </PageHeader>

    <section class="panel form">
      <div class="form__row">
        <select v-model="form.type" class="field__control"><option value="DEPARTMENT">{{ tt('pipelineCostCenter.department', '部门') }}</option><option value="PROJECT">{{ tt('pipelineCostCenter.project', '项目') }}</option></select>
        <input v-model="form.code" class="field__control" :placeholder="tt('pipelineCostCenter.code', '编码，如 dept-ml / project-alpha')" />
        <input v-model="form.name" class="field__control" :placeholder="tt('pipelineCostCenter.name', '名称')" />
        <select v-model="form.parentId" class="field__control"><option value="">{{ tt('pipelineCostCenter.noParent', '无父级') }}</option><option v-for="d in departments" :key="d.id" :value="String(d.id)">{{ d.name }}</option></select>
        <button v-if="!editingId" class="btn btn--primary" type="button" @click="create"><PhPlus :size="15" />{{ tt('common.create', '创建') }}</button>
        <button v-else class="btn btn--primary" type="button" @click="saveEdit">{{ tt('common.save', '保存') }}</button>
        <button v-if="editingId" class="btn" type="button" @click="cancelEdit">{{ tt('common.cancel', '取消') }}</button>
      </div>
      <p class="muted">{{ tt('pipelineCostCenter.hint', '项目可挂在部门下；流水线成本归属填写项目成本中心 ID。') }}</p>
    </section>

    <section class="panel">
      <div class="form__row">
        <label class="field"><span class="field__label">{{ tt('pipelineCostCenter.month', '预算月份') }}</span><input v-model="periodMonth" type="month" class="field__control" @change="load" /></label>
      </div>
      <table class="centers">
        <thead><tr><th>{{ tt('pipelineCostCenter.type', '类型') }}</th><th>{{ tt('pipelineCostCenter.code', '编码') }}</th><th>{{ tt('pipelineCostCenter.name', '名称') }}</th><th>{{ tt('pipelineCostCenter.parent', '父级') }}</th><th>{{ tt('pipelineCostCenter.actual', '实际/预算') }}</th><th>{{ tt('pipelineCostCenter.remaining', '剩余') }}</th><th /></tr></thead>
        <tbody>
          <tr v-for="c in centers" :key="c.id">
            <td>{{ c.type === 'DEPARTMENT' ? tt('pipelineCostCenter.departmentType', '部门') : tt('pipelineCostCenter.projectType', '项目') }}</td>
            <td>{{ c.code }}</td>
            <td>{{ c.name }}</td>
            <td>{{ parentName(c) }}</td>
            <td><input v-model.number="budgets[String(c.id)]" type="number" min="0" step="0.01" class="budget-input" /><button class="link" type="button" @click="saveBudget(c)">{{ tt('common.save', '保存') }}</button><small class="muted">{{ summary[String(c.id)]?.actualCny ?? 0 }} / {{ summary[String(c.id)]?.budgetCny ?? budgets[String(c.id)] ?? 0 }}</small></td>
            <td>{{ summary[String(c.id)]?.remainingCny ?? '—' }}</td>
            <td><button class="icon-btn" type="button" @click="edit(c)"><PhPencil :size="15" /></button><button class="icon-btn" type="button" @click="remove(c)"><PhTrash :size="15" /></button></td>
          </tr>
          <tr v-if="!centers.length"><td colspan="7" class="muted">{{ loading ? tt('pipelineCostCenter.loading', '加载中…') : tt('pipelineCostCenter.noCenters', '暂无成本中心') }}</td></tr>
        </tbody>
      </table>
    </section>

    <section v-if="approvalEnabled" class="panel">
      <div class="centers-head"><b>{{ tt('pipelineCostCenter.rules', '自动审批规则') }}</b><span class="muted">{{ tt('pipelineCostCenter.rulesHint', '路径/预估成本匹配时自动要求审批') }}</span></div>
      <div class="form__row">
        <input v-model="ruleForm.name" class="field__control" :placeholder="tt('pipelineCostCenter.ruleName', '规则名称')" />
        <select v-model="ruleForm.pathType" class="field__control"><option value="">{{ tt('pipelineCostCenter.allPaths', '全部路径') }}</option><option value="TRAIN_DEPLOY">训练并部署</option><option value="TRAIN_ONLY">只训练</option><option value="EVAL_ARTIFACT">评测制品</option></select>
        <input v-model.number="ruleForm.minEstimatedCny" type="number" min="0" class="field__control" :placeholder="tt('pipelineCostCenter.minCost', '最低预估成本')" />
        <input v-model.number="ruleForm.requiredApprovals" type="number" min="1" class="field__control" :placeholder="tt('pipelineCostCenter.required', '审批人数')" />
        <input v-model="ruleForm.levelsJson" class="field__control levels-json" placeholder='[{"role":"TENANT_ADMIN","count":1}]' />
        <button class="btn btn--primary" type="button" @click="createRule"><PhPlus :size="15" />{{ tt('common.create', '创建') }}</button>
      </div>
      <table class="centers">
        <thead><tr><th>{{ tt('pipelineCostCenter.colRule', '规则') }}</th><th>{{ tt('pipelineCostCenter.colPath', '路径') }}</th><th>{{ tt('pipelineCostCenter.colMinCost', '最低成本') }}</th><th>{{ tt('pipelineCostCenter.colApprovals', '审批人数') }}</th><th>{{ tt('pipelineCostCenter.colLevelsJson', '层级 JSON') }}</th><th /></tr></thead>
        <tbody>
          <tr v-for="r in rules" :key="r.id"><td>{{ r.name }}</td><td>{{ r.pathType || tt('pipelineCostCenter.allPaths', '全部') }}</td><td>{{ r.minEstimatedCny || 0 }}</td><td>{{ r.requiredApprovals }}</td><td class="levels-cell">{{ r.levelsJson || '—' }}</td><td><button class="icon-btn" type="button" @click="removeRule(r)"><PhTrash :size="15" /></button></td></tr>
          <tr v-if="!rules.length"><td colspan="7" class="muted">{{ tt('pipelineCostCenter.noRules', '暂无审批规则') }}</td></tr>
        </tbody>
      </table>
    </section>
  </div>
</template>

<style scoped>
.form { margin-bottom: var(--space-3); }
.form__row { display: flex; gap: var(--space-2); flex-wrap: wrap; align-items: flex-end; }
.field { display: flex; flex-direction: column; gap: var(--space-1); }
.field__label { color: var(--text-secondary); font-size: var(--fs-small); }
.field__control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.levels-json { min-width: 260px; }
.levels-cell { max-width: 260px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: var(--fs-caption); }
.centers-head { display: flex; justify-content: space-between; margin-bottom: var(--space-2); }
.centers { width: 100%; border-collapse: collapse; font-size: var(--fs-small); margin-top: var(--space-3); }
.centers th, .centers td { padding: var(--space-2); border-bottom: 1px solid var(--border); text-align: left; }
.budget-input { width: 110px; height: 30px; margin-right: var(--space-1); border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-primary); }
.icon-btn { border: 0; background: transparent; color: var(--text-secondary); cursor: pointer; }
.link { border: 0; background: transparent; color: var(--color-primary); cursor: pointer; }
@media (max-width: 640px) { .form__row { flex-direction: column; align-items: stretch; } .centers { min-width: 680px; } }
</style>
