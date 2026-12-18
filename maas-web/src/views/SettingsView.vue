<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * SettingsView 设置 —— 对照规划文档 §2.7
 *
 * 左侧分组 + 右侧表单；不生效项灰显 + 悬浮提示；语言/主题/轮询本地持久化。
 */
import { computed, onMounted, ref } from 'vue'
import { PhInfo } from '@phosphor-icons/vue'
import { PageHeader } from '@/components/common'
import { getAdminSettings, updateAdminSettings } from '@/api/admin'
import { canManage } from '@/utils/authRole'
import AssistantSettings from '@/components/assistant/AssistantSettings.vue'
import ChangePasswordDialog from '@/components/admin/ChangePasswordDialog.vue'
import { ConfirmDialog } from '@/components/common'
import { useToast } from '@/composables/useToast'
import { useAppStore, LOCALE_OPTIONS } from '@/stores/app'
import { useTheme, type ThemeMode } from '@/composables/useTheme'
import { tt } from '@/utils/i18nText'

const appStore = useAppStore()
const theme = useTheme()
const toast = useToast()

type GroupKey = 'mirror' | 'storage' | 'token' | 'assistant' | 'quota' | 'cost' | 'publication' | 'account' | 'security' | 'imagegen' | 'appearance' | 'about'
const group = ref<GroupKey>('appearance')
const groups: { key: GroupKey; label: string }[] = [
  { key: 'mirror', label: tt('settings.group.mirror', '镜像站') },
  { key: 'storage', label: tt('settings.group.storage', '存储') },
  { key: 'token', label: tt('settings.group.token', '访问令牌') },
  { key: 'assistant', label: tt('settings.group.assistant', '智伴模型') },
  { key: 'quota', label: tt('settings.group.quota', '默认配额') },
  { key: 'cost', label: tt('settings.group.cost', '流水线成本') },
  { key: 'publication', label: tt('settings.group.publication', '公开发布策略') },
  { key: 'account', label: tt('settings.group.account', '账户安全') },
  { key: 'security', label: tt('settings.group.security', '安全') },
  { key: 'imagegen', label: tt('settings.group.imagegen', '图像生成') },
  { key: 'appearance', label: tt('settings.group.appearance', '外观与语言') },
  { key: 'about', label: tt('settings.group.about', '关于') }
]

/** 分组可见性：安全分组仅管理员可见。 */
const visibleGroups = computed(() => groups.filter((g) => g.key !== 'security' || manage))

const preview = tt('settings.preview', '此设置需服务端配合，当前仅本地预览')
const version = '0.1.0'
const health = ref<'unknown' | 'up' | 'down'>('unknown')

/** 管理设置（仅管理员可编辑；普通用户只读预览）。 */
const manage = canManage()
const hfMirror = ref('https://hf-mirror.com')
const msMirror = ref('')
const storagePath = ref('s3://maas-models/base-models/')
const hfToken = ref('')
const hfTokenMasked = ref('')
const msToken = ref('')
const msTokenMasked = ref('')
/** 默认配额（供「计量与配额 → 重置默认」使用）。 */
const defCostYuan = ref(0)
const defTokens = ref(0)
const defGpuHours = ref(0)
const fastEnabled = ref(true)
const fastAutoApprove = ref(true)
const requireSecondConfirm = ref(false)
const publicationContact = ref('')
const publicationTags = ref('')
const costGpuHourly = ref(0)
const costToken1k = ref(0)
const costStorageGbMonth = ref(0)
const costEval = ref(0)
const costRetentionDays = ref(30)
const costGpuShare = ref(1)
const costStorageShare = ref(1)
const costBudget = ref(0)
const settingsSaving = ref(false)

async function loadAdminSettings(): Promise<void> {
  if (!manage) return
  try {
    const items = await getAdminSettings()
    const get = (k: string): string => items.find((i) => i.key === k)?.value ?? ''
    hfMirror.value = get('mirror.hf') || hfMirror.value
    msMirror.value = get('mirror.modelscope')
    storagePath.value = get('storage.defaultPath') || storagePath.value
    hfTokenMasked.value = get('token.hf')
    hfToken.value = ''
    msTokenMasked.value = get('token.modelscope')
    msToken.value = ''
    defCostYuan.value = Number(get('quota.default.cost_yuan') || 0)
    permEnabled.value = get('security.permission_enabled') === 'true'
    nsfwEnabled.value = get('imagegen.nsfw.enabled') === 'true'
    defTokens.value = Number(get('quota.default.tokens') || 0)
    defGpuHours.value = Number(get('quota.default.gpu_hours') || 0)
    fastEnabled.value = get('artifact.publication.fast_enabled') !== 'false'
    fastAutoApprove.value = get('artifact.publication.fast_auto_approve') !== 'false'
    requireSecondConfirm.value = get('artifact.publication.fast_require_second_confirm') === 'true'
    publicationContact.value = get('artifact.publication.public_contact')
    publicationTags.value = get('artifact.publication.default_tags')
    costGpuHourly.value = Number(get('cost.gpu_hourly_cny') || 0)
    costToken1k.value = Number(get('cost.token_per_1k_cny') || 0)
    costStorageGbMonth.value = Number(get('cost.storage_gb_month_cny') || 0)
    costEval.value = Number(get('cost.eval_cny') || 0)
    costRetentionDays.value = Number(get('cost.storage_retention_days') || 30)
    costGpuShare.value = Number(get('cost.gpu_share_factor') || 1)
    costStorageShare.value = Number(get('cost.storage_share_factor') || 1)
    costBudget.value = Number(get('cost.budget_cny') || 0)
  } catch {
    // 忽略：保持默认
  }
}

async function saveAdminSettings(): Promise<void> {
  settingsSaving.value = true
  try {
    await updateAdminSettings({
      'mirror.hf': hfMirror.value,
      'mirror.modelscope': msMirror.value,
      'storage.defaultPath': storagePath.value,
      'token.hf': hfToken.value,
      'token.modelscope': msToken.value
    })
    toast.success(tt('settings.saved', '已保存'))
    await loadAdminSettings()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    settingsSaving.value = false
  }
}

async function saveDefaultQuota(): Promise<void> {
  settingsSaving.value = true
  try {
    await updateAdminSettings({
      'quota.default.cost_yuan': String(Math.max(0, defCostYuan.value)),
      'quota.default.tokens': String(Math.max(0, Math.floor(defTokens.value))),
      'quota.default.gpu_hours': String(Math.max(0, Math.floor(defGpuHours.value)))
    })
    toast.success(tt('settings.saved', '已保存'))
    await loadAdminSettings()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    settingsSaving.value = false
  }
}

/** 切换权限拦截：开启时弹窗提示管理员。 */
async function onPermissionToggle(e: Event): Promise<void> {
  const next = (e.target as HTMLInputElement).checked
  if (next) {
    permConfirmVisible.value = true
    return
  }
  await persistPermission(false)
}

async function saveCostPolicy(): Promise<void> {
  settingsSaving.value = true
  try {
    await updateAdminSettings({
      'cost.gpu_hourly_cny': String(Math.max(0, costGpuHourly.value)),
      'cost.token_per_1k_cny': String(Math.max(0, costToken1k.value)),
      'cost.storage_gb_month_cny': String(Math.max(0, costStorageGbMonth.value)),
      'cost.eval_cny': String(Math.max(0, costEval.value)),
      'cost.storage_retention_days': String(Math.max(1, Math.floor(costRetentionDays.value))),
      'cost.gpu_share_factor': String(Math.max(0, costGpuShare.value)),
      'cost.storage_share_factor': String(Math.max(0, costStorageShare.value)),
      'cost.budget_cny': String(Math.max(0, costBudget.value))
    })
    toast.success(tt('settings.saved', '已保存'))
    await loadAdminSettings()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    settingsSaving.value = false
  }
}

async function savePublicationPolicy(): Promise<void> {
  settingsSaving.value = true
  try {
    await updateAdminSettings({
      'artifact.publication.fast_enabled': fastEnabled.value ? 'true' : 'false',
      'artifact.publication.fast_auto_approve': fastAutoApprove.value ? 'true' : 'false',
      'artifact.publication.fast_require_second_confirm': requireSecondConfirm.value ? 'true' : 'false',
      'artifact.publication.public_contact': publicationContact.value,
      'artifact.publication.default_tags': publicationTags.value
    })
    toast.success(tt('settings.saved', '已保存'))
    await loadAdminSettings()
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    settingsSaving.value = false
  }
}

async function saveImageGenSettings(): Promise<void> {
  settingsSaving.value = true
  try {
    await updateAdminSettings({ 'imagegen.nsfw.enabled': nsfwEnabled.value ? 'true' : 'false' })
    toast.success(tt('settings.saved', '已保存'))
  } catch (err) {
    toast.error((err as Error).message)
    nsfwEnabled.value = !nsfwEnabled.value
  } finally {
    settingsSaving.value = false
  }
}

async function persistPermission(value: boolean): Promise<void> {
  try {
    await updateAdminSettings({ 'security.permission_enabled': value ? 'true' : 'false' })
    permEnabled.value = value
    toast.success(tt('settings.saved', '已保存'))
  } catch (err) {
    toast.error((err as Error).message)
    permEnabled.value = !value
  }
}

const POLL_KEY = 'poll-interval'
const pollInterval = ref<number>(Number(localStorage.getItem(POLL_KEY) || 3))

const themeModes: ThemeMode[] = ['system', 'light', 'dark']
const changeVisible = ref(false)
/** 权限拦截开关（默认关闭）。 */
const permEnabled = ref(false)
/** 图像生成 NSFW 全局开关。 */
const nsfwEnabled = ref(false)
const permConfirmVisible = ref(false)

function setTheme(mode: ThemeMode): void {
  theme.setMode(mode)
}

function setLocale(v: string): void {
  appStore.setLocale(v)
}

function save(): void {
  localStorage.setItem(POLL_KEY, String(pollInterval.value))
  toast.success(tt('settings.saved', '已保存'))
}

async function checkHealth(): Promise<void> {
  try {
    const res = await fetch('/api/v1/system/public-config')
    health.value = res.ok ? 'up' : 'down'
  } catch {
    health.value = 'down'
  }
}

onMounted(() => {
  void checkHealth()
  void loadAdminSettings()
})
</script>

<template>
  <div>
    <PageHeader :title="tt('settings.title', '设置')" :subtitle="tt('settings.subtitle', '全局配置')" />

    <div class="settings">
      <aside class="settings__nav">
        <button
          v-for="g in visibleGroups"
          :key="g.key"
          type="button"
          class="settings__nav-item"
          :class="{ 'is-active': group === g.key }"
          @click="group = g.key"
        >
          {{ g.label }}
        </button>
      </aside>

      <section class="settings__body">
        <!-- 镜像站 -->
        <div v-if="group === 'mirror'" class="form">
          <label class="field" :title="manage ? '' : preview">
            <span class="field__label">{{ tt('settings.mirror.hf', 'HuggingFace 镜像') }} <PhInfo :size="12" /></span>
            <input v-model="hfMirror" class="field__control" :disabled="!manage" />
          </label>
          <label class="field" :title="manage ? '' : preview">
            <span class="field__label">{{ tt('settings.mirror.modelscope', 'ModelScope 镜像') }} <PhInfo :size="12" /></span>
            <input v-model="msMirror" class="field__control" :disabled="!manage" />
          </label>
          <p class="field__hint">{{ tt('settings.mirror.effectHint', '保存后需重启对应运行时（model-puller / dataset-importer）生效。') }}</p>
          <div v-if="manage" class="form__footer">
            <button class="btn btn--primary" type="button" :disabled="settingsSaving" @click="saveAdminSettings">{{ tt('common.save', '保存') }}</button>
          </div>
        </div>

        <!-- 存储 -->
        <div v-else-if="group === 'storage'" class="form">
          <label class="field" :title="manage ? '' : preview">
            <span class="field__label">{{ tt('settings.storage.defaultPath', '默认模型桶/路径') }} <PhInfo :size="12" /></span>
            <input v-model="storagePath" class="field__control" :disabled="!manage" />
          </label>
          <div v-if="manage" class="form__footer">
            <button class="btn btn--primary" type="button" :disabled="settingsSaving" @click="saveAdminSettings">{{ tt('common.save', '保存') }}</button>
          </div>
        </div>

        <!-- 访问令牌 -->
        <div v-else-if="group === 'token'" class="form">
          <label class="field" :title="manage ? '' : preview">
            <span class="field__label">{{ tt('settings.token.hfToken', 'HF Token') }} <PhInfo :size="12" /></span>
            <input v-model="hfToken" class="field__control" type="password" :placeholder="hfTokenMasked || (manage ? '' : preview)" :disabled="!manage" />
          </label>
          <p class="field__hint">{{ tt('settings.token.hfHint', 'gated/私有模型需接受许可并使用有读取权限的 Token；镜像下载 403 时会自动同源回退官方 huggingface.co。') }}</p>
          <label class="field" :title="manage ? '' : preview">
            <span class="field__label">{{ tt('settings.token.msToken', 'ModelScope Token') }} <PhInfo :size="12" /></span>
            <input v-model="msToken" class="field__control" type="password" :placeholder="msTokenMasked || (manage ? '' : preview)" :disabled="!manage" />
          </label>
          <p class="field__hint">{{ tt('settings.token.msHint', '私有/需申请的 ModelScope 模型需配置有访问权限的 Token。') }}</p>
          <div v-if="manage" class="form__footer">
            <button class="btn btn--primary" type="button" :disabled="settingsSaving" @click="saveAdminSettings">{{ tt('common.save', '保存') }}</button>
          </div>
        </div>

        <!-- 智伴模型配置 -->
        <div v-else-if="group === 'assistant'" class="form">
          <AssistantSettings embedded />
        </div>

        <!-- 默认配额 -->
        <div v-else-if="group === 'quota'" class="form">
          <p class="field__hint">{{ tt('settings.quota.hint', '用于「计量与配额」页的「重置默认」；留 0 表示不限制。') }}</p>
          <label class="field">
            <span class="field__label">{{ tt('settings.quota.cost', '成本上限') }}（{{ tt('quota.unitYuan', '元') }}） <PhInfo :size="12" /></span>
            <input v-model.number="defCostYuan" type="number" min="0" step="0.01" class="field__control" :disabled="!manage" />
          </label>
          <label class="field">
            <span class="field__label">{{ tt('settings.quota.tokens', 'Token 上限') }}（{{ tt('quota.unitTokens', '个') }}）</span>
            <input v-model.number="defTokens" type="number" min="0" class="field__control" :disabled="!manage" />
          </label>
          <label class="field">
            <span class="field__label">{{ tt('settings.quota.gpuHours', 'GPU 小时上限') }}（{{ tt('quota.unitHours', '小时') }}）</span>
            <input v-model.number="defGpuHours" type="number" min="0" class="field__control" :disabled="!manage" />
          </label>
          <div v-if="manage" class="form__footer">
            <button class="btn btn--primary" type="button" :disabled="settingsSaving" @click="saveDefaultQuota">{{ tt('common.save', '保存') }}</button>
          </div>
        </div>

        <!-- 流水线成本策略 -->
        <div v-else-if="group === 'cost'" class="form">
          <p class="field__hint">{{ tt('settings.cost.hint', '用于流水线运行成本预估；Runner 可用环境变量覆盖。') }}</p>
          <label class="field"><span class="field__label">{{ tt('settings.cost.gpuHourly', 'GPU 小时单价') }}（{{ tt('quota.unitYuan', '元') }}）</span><input v-model.number="costGpuHourly" type="number" min="0" step="0.01" class="field__control" :disabled="!manage" /></label>
          <label class="field"><span class="field__label">{{ tt('settings.cost.token1k', '每千 completion token 单价') }}（{{ tt('quota.unitYuan', '元') }}）</span><input v-model.number="costToken1k" type="number" min="0" step="0.0001" class="field__control" :disabled="!manage" /></label>
          <label class="field"><span class="field__label">{{ tt('settings.cost.storageGbMonth', '存储 GB/月单价') }}（{{ tt('quota.unitYuan', '元') }}）</span><input v-model.number="costStorageGbMonth" type="number" min="0" step="0.01" class="field__control" :disabled="!manage" /></label>
          <label class="field"><span class="field__label">{{ tt('settings.cost.eval', '单次评测成本') }}（{{ tt('quota.unitYuan', '元') }}）</span><input v-model.number="costEval" type="number" min="0" step="0.01" class="field__control" :disabled="!manage" /></label>
          <label class="field"><span class="field__label">{{ tt('settings.cost.retentionDays', '存储摊销天数') }}</span><input v-model.number="costRetentionDays" type="number" min="1" class="field__control" :disabled="!manage" /></label>
          <label class="field"><span class="field__label">{{ tt('settings.cost.gpuShare', 'GPU 分摊系数') }}</span><input v-model.number="costGpuShare" type="number" min="0" step="0.01" class="field__control" :disabled="!manage" /></label>
          <label class="field"><span class="field__label">{{ tt('settings.cost.storageShare', '存储分摊系数') }}</span><input v-model.number="costStorageShare" type="number" min="0" step="0.01" class="field__control" :disabled="!manage" /></label>
          <label class="field"><span class="field__label">{{ tt('settings.cost.budget', '运行成本预算') }}（{{ tt('quota.unitYuan', '元') }}）</span><input v-model.number="costBudget" type="number" min="0" step="0.01" class="field__control" :disabled="!manage" /></label>
          <div v-if="manage" class="form__footer"><button class="btn" type="button" @click="$router.push('/pipeline/cost-centers')">{{ tt('settings.cost.centers', '成本中心与预算') }}</button><button class="btn btn--primary" type="button" :disabled="settingsSaving" @click="saveCostPolicy">{{ tt('common.save', '保存') }}</button></div>
        </div>

        <!-- 公开发布策略 -->
        <div v-else-if="group === 'publication'" class="form">
          <label class="field field--row">
            <input v-model="fastEnabled" type="checkbox" :disabled="!manage" />
            <span>{{ tt('settings.publication.fastEnabled', '启用公开快速通道') }}</span>
          </label>
          <label class="field field--row">
            <input v-model="fastAutoApprove" type="checkbox" :disabled="!manage || !fastEnabled" />
            <span>{{ tt('settings.publication.autoApprove', '快速通道自动审批') }}</span>
          </label>
          <label class="field field--row">
            <input v-model="requireSecondConfirm" type="checkbox" :disabled="!manage || !fastAutoApprove" />
            <span>{{ tt('settings.publication.secondConfirm', '要求第二人审批') }}</span>
          </label>
          <p class="field__hint">{{ tt('settings.publication.hint', '关闭自动审批或要求第二人审批时，快速发布将转为待审批。') }}</p>
          <label class="field">
            <span class="field__label">{{ tt('settings.publication.contact', '默认公开联系人') }}</span>
            <input v-model="publicationContact" class="field__control" :disabled="!manage" placeholder="ml-platform@company.com" />
          </label>
          <label class="field">
            <span class="field__label">{{ tt('settings.publication.tags', '默认公开标签') }}</span>
            <input v-model="publicationTags" class="field__control" :disabled="!manage" placeholder="finance, qa" />
          </label>
          <div v-if="manage" class="form__footer">
            <button class="btn btn--primary" type="button" :disabled="settingsSaving" @click="savePublicationPolicy">{{ tt('common.save', '保存') }}</button>
          </div>
        </div>

        <!-- 账户安全 -->
        <div v-else-if="group === 'account'" class="form">
          <p class="field__hint">{{ tt('account.hint', '修改当前登录账号密码（首次登录需先修改初始密码）。') }}</p>
          <div class="form__footer">
            <button class="btn btn--primary" type="button" @click="changeVisible = true">{{ tt('account.change', '修改密码') }}</button>
          </div>
        </div>

        <!-- 图像生成 -->
        <div v-else-if="group === 'imagegen'" class="form">
          <label class="field field--row" :title="manage ? '' : preview">
            <input v-model="nsfwEnabled" type="checkbox" :disabled="!manage" />
            <span>{{ tt('settings.imagegen.nsfw', '启用 NSFW 全局检测') }}</span>
          </label>
          <p class="field__hint">{{ tt('settings.imagegen.hint', '开启后 serving 向 imagegen-worker 下发 postprocess.nsfw=true；worker 未配置分类器时任务 fail-closed。') }}</p>
          <div v-if="manage" class="form__footer">
            <button class="btn btn--primary" type="button" :disabled="settingsSaving" @click="saveImageGenSettings">{{ tt('common.save', '保存') }}</button>
          </div>
        </div>

        <!-- 安全 -->
        <div v-else-if="group === 'security'" class="form">
          <label class="field field--row">
            <input type="checkbox" :checked="permEnabled" @change="onPermissionToggle" />
            <span>{{ tt('security.permission.title', '开启权限级拦截') }}</span>
          </label>
          <p class="field__hint">{{ tt('security.permission.hint', '开启后按角色的「模块×操作」权限拦截接口（平台管理员始终放行）；默认关闭。') }}</p>
        </div>

        <!-- 外观与语言 -->
        <div v-else-if="group === 'appearance'" class="form">
          <div class="field">
            <span class="field__label">{{ tt('settings.appearance.theme', '主题') }}</span>
            <div class="segmented">
              <button
                v-for="m in themeModes"
                :key="m"
                type="button"
                :class="{ 'is-active': appStore.themeMode === m }"
                @click="setTheme(m)"
              >
                {{ tt(`nav.theme.${m}`, m) }}
              </button>
            </div>
          </div>
          <div class="field">
            <span class="field__label">{{ tt('settings.appearance.language', '界面语言') }}</span>
            <select class="field__control" :value="appStore.locale" @change="setLocale(($event.target as HTMLSelectElement).value)">
              <option v-for="l in LOCALE_OPTIONS" :key="l.value" :value="l.value">{{ l.label }}</option>
            </select>
          </div>
          <div class="field">
            <span class="field__label">{{ tt('settings.appearance.pollInterval', '拉取轮询间隔') }}</span>
            <select v-model.number="pollInterval" class="field__control">
              <option v-for="s in [3, 5, 10, 30]" :key="s" :value="s">{{ s }}s</option>
            </select>
          </div>
        </div>

        <!-- 关于 -->
        <div v-else class="form">
          <div class="field">
            <span class="field__label">{{ tt('settings.about.version', '版本') }}</span>
            <span class="field__static">{{ version }}</span>
          </div>
          <div class="field">
            <span class="field__label">{{ tt('settings.about.health', '后端健康状态') }}</span>
            <span class="health" :class="`is-${health}`">
              {{ health === 'up' ? tt('settings.healthUp', '正常') : health === 'down' ? tt('settings.healthDown', '不可用') : '...' }}
            </span>
          </div>
        </div>

        <div v-if="group === 'appearance'" class="form__footer">
          <button class="btn btn--primary" type="button" @click="save">
            {{ tt('common.save', '保存') }}
          </button>
        </div>
      </section>
    </div>
    <ChangePasswordDialog v-model:visible="changeVisible" />
    <ConfirmDialog
      v-model:visible="permConfirmVisible"
      :title="tt('security.permission.title', '开启权限级拦截')"
      :message="tt('security.permission.warn', '开启后将按角色权限拦截接口。请先确认各角色权限已正确配置，否则用户可能被拒绝访问。是否继续？')"
      :danger="true"
      @confirm="persistPermission(true)"
    />
  </div>
</template>

<style scoped>
.field__hint {
  margin: 0;
  font-size: var(--fs-caption);
  color: var(--text-tertiary);
}
.settings {
  display: grid;
  grid-template-columns: 200px 1fr;
  gap: var(--space-4);
}
.settings__nav {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-2);
  align-self: start;
}
.settings__nav-item {
  text-align: start;
  border: none;
  background: transparent;
  color: var(--text-secondary);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  cursor: pointer;
}
.settings__nav-item:hover {
  background: var(--bg-hover);
}
.settings__nav-item.is-active {
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-weight: var(--fw-medium);
}
.settings__body {
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: var(--space-6);
}
.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  max-width: 520px;
}
.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.field--row {
  flex-direction: row;
  align-items: center;
  gap: var(--space-2);
}
.field__label {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.field__control {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
}
.field__control:disabled {
  background: var(--bg-muted);
  color: var(--text-tertiary);
  cursor: not-allowed;
}
.field__static {
  color: var(--text-primary);
}
.segmented {
  display: inline-flex;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  overflow: hidden;
  width: fit-content;
}
.segmented button {
  border: none;
  background: var(--bg-surface);
  color: var(--text-secondary);
  padding: var(--space-2) var(--space-4);
  cursor: pointer;
}
.segmented button.is-active {
  background: var(--color-primary);
  color: var(--color-text-inverse);
}
.health.is-up {
  color: var(--color-success);
}
.health.is-down {
  color: var(--color-danger);
}
.form__footer {
  margin-top: var(--space-6);
  padding-top: var(--space-4);
  border-top: 1px solid var(--border);
}
.btn {
  height: var(--control-height);
  padding: 0 var(--space-5);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  cursor: pointer;
}
.btn--primary {
  background: var(--color-primary);
  border-color: var(--color-primary);
  color: var(--color-text-inverse);
}
</style>
