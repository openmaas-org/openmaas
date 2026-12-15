<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 元境模型设置：external LLM 配置、数据出境确认、角色模型与 allowlist。 */
import { computed, onMounted, reactive, ref } from 'vue'
import { PhFloppyDisk, PhPlus, PhTrash, PhWarning } from '@phosphor-icons/vue'
import { tt } from '@/utils/i18nText'
import {
  ackLlmPolicy,
  addAllowlist,
  createModelProfile,
  deleteModelProfile,
  getLlmPolicy,
  listAllowlist,
  listLlmAudit,
  listModelProfiles,
  listRoleModels,
  removeAllowlist,
  selectRoleModel,
  setDefaultModelProfile,
  testModelProfile,
  updateModelProfile,
  updateRolePersona,
  type ChatLlmAudit,
  type ChatLlmPolicy,
  type ChatLlmTestResult,
  type ChatModelProfile,
  type ChatRoleModel
} from '@/api/chat'
import { isPlatformAdmin } from '@/utils/authRole'

const policy = ref<ChatLlmPolicy | null>(null)
const profiles = ref<ChatModelProfile[]>([])
const roles = ref<ChatRoleModel[]>([])
const allowlist = ref<string[]>([])
const audits = ref<ChatLlmAudit[]>([])
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const notice = ref('')
const platformAdmin = isPlatformAdmin()
const editingId = ref<string | null>(null)
const testResults = reactive<Record<string, ChatLlmTestResult>>({})
const form = reactive({
  name: '',
  baseUrl: '',
  model: '',
  apiKey: '',
  temperature: 0.7,
  maxTokens: 2048
})
const newHost = ref('')
type RoleProvider = 'PLATFORM' | 'TENANT_DEFAULT' | 'EXTERNAL'
const roleSelection = reactive<Record<string, { provider: RoleProvider; modelProfileId?: string }>>({})
const personaEditing = ref<ChatRoleModel | null>(null)
const personaForm = reactive({
  systemPrompt: '', maxReplyChars: 300, allowTables: false,
  name: '', nationality: '', age: 25, nativeLanguage: 'en-US', secondaryLanguage: 'zh-CN',
  travel: '', interests: '', personality: '', allowedPhrases: '', maxSecondaryChars: 12, primaryRatio: 0.92
})

const baseUrlPreview = computed(() => {
  const base = form.baseUrl.trim().replace(/\/+$/, '')
  return base ? `${base}/chat/completions` : '—'
})
const baseUrlError = computed(() => {
  const base = form.baseUrl.trim()
  if (!base) return ''
  if (!/^https?:\/\//i.test(base)) return tt('chatSettings.urlScheme', 'Base URL 必须以 http:// 或 https:// 开头')
  if (/\/(chat\/completions|completions)$/i.test(base.replace(/\/+$/, ''))) {
    return tt('chatSettings.urlNoPath', 'Base URL 不要包含 /chat/completions；客户端会自动追加')
  }
  return ''
})
const allowlistMissing = computed(() => {
  if (!platformAdmin) return false
  const host = hostOf(form.baseUrl)
  return !!host && !allowlist.value.includes(host)
})


onMounted(() => { void reload() })

async function reload(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    policy.value = await getLlmPolicy()
    profiles.value = await listModelProfiles()
    roles.value = await listRoleModels()
    for (const role of roles.value) {
      roleSelection[role.participantId] = {
        provider: role.provider,
        modelProfileId: role.modelProfileId
      }
    }
    if (platformAdmin) allowlist.value = await listAllowlist()
    audits.value = await listLlmAudit(30)
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loading.value = false
  }
}

async function toggleEgress(): Promise<void> {
  const enable = !policy.value?.externalEnabled
  if (enable && !window.confirm(tt('chatSettings.confirmEnable', '启用 external LLM 后，会话内容将发送到租户配置的外部端点。确认继续？'))) {
    return
  }
  try {
    policy.value = await ackLlmPolicy(enable)
    notice.value = enable ? tt('chatSettings.egressAcked', '已确认数据出境') : tt('chatSettings.externalDisabled', '已关闭 external LLM')
    await reload()
  } catch (err) {
    error.value = messageOf(err)
  }
}

function resetForm(): void {
  editingId.value = null
  form.name = ''
  form.baseUrl = ''
  form.model = ''
  form.apiKey = ''
  form.temperature = 0.7
  form.maxTokens = 2048
}

function hostOf(value: string): string {
  try {
    return new URL(value).hostname.toLowerCase()
  } catch {
    return ''
  }
}

function useQwenPreset(): void {
  form.name = 'qwen3.8-flash'
  form.baseUrl = 'https://cn-beijing.maas.qianwenaiapi.com/compatible-mode/v1'
  form.model = 'qwen3.8-flash'
  form.apiKey = ''
}

function useDeepSeekPreset(): void {
  form.name = 'deepseek-flash'
  form.baseUrl = 'https://api.deepseek.com/v1'
  form.model = 'deepseek-flash'
  form.apiKey = ''
}

function openPersona(role: ChatRoleModel): void {
  personaEditing.value = role
  personaForm.systemPrompt = role.systemPrompt ?? ''
  personaForm.maxReplyChars = role.maxReplyChars ?? 300
  personaForm.allowTables = !!role.allowTables
  const spec = safeJson(role.roleSpec)
  const identity = spec.identity ?? {}
  personaForm.name = String(identity.name ?? '')
  personaForm.nationality = String(identity.nationality ?? '')
  personaForm.age = Number(identity.age ?? 25)
  personaForm.nativeLanguage = String(identity.nativeLanguage ?? 'en-US')
  personaForm.secondaryLanguage = String(identity.secondaryLanguage ?? 'zh-CN')
  personaForm.travel = Array.isArray(spec.travel) ? spec.travel.join(', ') : ''
  personaForm.interests = Array.isArray(spec.interests) ? spec.interests.join(', ') : ''
  personaForm.personality = Array.isArray(spec.personality) ? spec.personality.join(', ') : ''
  const policy = safeJson(role.languagePolicy)
  personaForm.allowedPhrases = Array.isArray(policy.allowedPhrases) ? policy.allowedPhrases.join(' ') : ''
  personaForm.maxSecondaryChars = Number(policy.maxSecondaryChars ?? 12)
  personaForm.primaryRatio = Number(policy.primaryRatio ?? 0.92)
}

async function savePersona(): Promise<void> {
  if (!personaEditing.value || !personaForm.systemPrompt.trim()) {
    error.value = tt('chatSettings.personaEmpty', '角色人设不能为空')
    return
  }
  try {
    const previousSpec = safeJson(personaEditing.value.roleSpec)
    const roleSpec = {
      ...previousSpec,
      identity: {
        ...(previousSpec.identity ?? {}),
        name: personaForm.name.trim(), nationality: personaForm.nationality.trim(),
        age: Number(personaForm.age), nativeLanguage: personaForm.nativeLanguage,
        secondaryLanguage: personaForm.secondaryLanguage
      },
      travel: splitTags(personaForm.travel),
      interests: splitTags(personaForm.interests),
      personality: splitTags(personaForm.personality)
    }
    const previousPolicy = safeJson(personaEditing.value.languagePolicy)
    const languagePolicy = {
      ...previousPolicy,
      primary: personaForm.nativeLanguage, secondary: personaForm.secondaryLanguage,
      primaryRatio: Number(personaForm.primaryRatio), maxSecondaryChars: Number(personaForm.maxSecondaryChars),
      allowedPhrases: splitTags(personaForm.allowedPhrases),
      allowMixedReply: previousPolicy.allowMixedReply ?? false,
      rule: previousPolicy.rule
        ?? tt('chatSettings.personaDefault', '主回复必须主语言；最多一句白名单常用第二语言；禁止整段第二语言或机器翻译腔')
    }
    await updateRolePersona(personaEditing.value.participantId, personaForm.systemPrompt.trim(),
      Number(personaForm.maxReplyChars), personaForm.allowTables,
      JSON.stringify(roleSpec), JSON.stringify(languagePolicy))
    personaEditing.value = null
    notice.value = tt('chatSettings.personaSaved', '角色人设已保存')
    await reload()
  } catch (err) {
    error.value = messageOf(err)
  }
}

function safeJson(value?: string): Record<string, any> {
  try { return value ? JSON.parse(value) : {} } catch { return {} }
}

function splitTags(value: string): string[] {
  return value.split(/[,，\s]+/).map((item) => item.trim()).filter(Boolean)
}

function edit(profile: ChatModelProfile): void {
  editingId.value = profile.id
  form.name = profile.name
  form.baseUrl = profile.baseUrl
  form.model = profile.model
  form.apiKey = ''
  form.temperature = profile.temperature ?? 0.7
  form.maxTokens = profile.maxTokens ?? 2048
}

async function save(): Promise<void> {
  if (!form.name.trim() || !form.baseUrl.trim() || !form.model.trim()) {
    error.value = tt('chatSettings.profileRequired', '名称、Base URL、模型不能为空')
    return
  }
  if (baseUrlError.value) {
    error.value = baseUrlError.value
    return
  }
  saving.value = true
  error.value = ''
  try {
    const body = {
      name: form.name.trim(),
      baseUrl: form.baseUrl.trim().replace(/\/+$/, ''),
      model: form.model.trim(),
      apiKey: form.apiKey.trim() || undefined,
      temperature: Number(form.temperature),
      maxTokens: Number(form.maxTokens)
    }
    if (editingId.value) {
      await updateModelProfile(editingId.value, body)
    } else {
      await createModelProfile(body)
    }
    resetForm()
    notice.value = tt('chatSettings.profileSaved', '配置已保存')
    await reload()
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    saving.value = false
  }
}

async function remove(profile: ChatModelProfile): Promise<void> {
  if (!window.confirm(tt('chatSettings.deleteProfile', '删除配置「{name}」？', { name: profile.name }))) return
  try {
    await deleteModelProfile(profile.id)
    await reload()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function makeDefault(profile: ChatModelProfile): Promise<void> {
  try {
    await setDefaultModelProfile(profile.id)
    await reload()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function test(profile: ChatModelProfile): Promise<void> {
  try {
    testResults[profile.id] = await testModelProfile(profile.id)
    await reload()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function saveRole(role: ChatRoleModel): Promise<void> {
  const selection = roleSelection[role.participantId]
  if (!selection) return
  if (selection.provider === 'EXTERNAL'
      && !window.confirm(tt('chatSettings.confirmRoleSwitch', '角色「{name}」将切换到 external LLM，会话内容会发送到外部端点。确认？', { name: role.name }))) {
    return
  }
  try {
    await selectRoleModel(role.participantId, selection.provider, selection.modelProfileId)
    notice.value = tt('chatSettings.roleUpdated', '角色「{name}」模型已更新', { name: role.name })
    await reload()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function addHost(): Promise<void> {
  if (!newHost.value.trim()) return
  try {
    await addAllowlist(newHost.value.trim())
    newHost.value = ''
    allowlist.value = await listAllowlist()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function removeHost(host: string): Promise<void> {
  if (!window.confirm(tt('chatSettings.removeHost', '移除 allowlist {host}？', { host }))) return
  try {
    await removeAllowlist(host)
    allowlist.value = await listAllowlist()
  } catch (err) {
    error.value = messageOf(err)
  }
}

function messageOf(err: unknown): string {
  return err instanceof Error ? err.message : String(err)
}
</script>

<template>
  <section class="settings-page">
    <header class="page-head">
      <div>
        <h1>{{ tt('chatSettings.title', '模型设置') }}</h1>
        <p class="muted">{{ tt('chatSettings.subtitle', 'external LLM 配置、数据出境确认与角色模型选择') }}</p>
      </div>
      <button class="btn" type="button" @click="reload">{{ tt('chatSettings.refresh', '刷新') }}</button>
    </header>

    <div v-if="error" class="alert alert--error">{{ error }}</div>
    <div v-if="notice" class="alert alert--ok">{{ notice }}</div>

    <section class="card">
      <div class="card__head">
        <h2>{{ tt('chatSettings.egressTitle', '数据出境') }}</h2>
        <span class="badge" :class="policy?.externalEnabled ? 'badge--ok' : 'badge--muted'">
          {{ policy?.externalEnabled ? tt('chatSettings.externalEnabled', 'external 已启用') : tt('chatSettings.externalNotEnabled', 'external 未启用') }}
        </span>
      </div>
      <p class="muted">
        {{ tt('chatSettings.egressHint', '启用后，会话内容会发送到租户配置的外部 LLM。平台默认端点不经过 external。') }}
      </p>
      <div class="row">
        <button class="btn" :class="{ danger: policy?.externalEnabled }" type="button" @click="toggleEgress()">
          {{ policy?.externalEnabled ? tt('chatSettings.disableExternal', '关闭 external') : tt('chatSettings.enableExternal', '确认并启用 external') }}
        </button>
        <span v-if="policy?.egressAckedAt" class="muted">{{ tt('chatSettings.ackedAt', '确认时间：{time}', { time: policy.egressAckedAt }) }}</span>
      </div>
    </section>

    <section class="card">
      <div class="card__head">
        <h2>{{ tt('chatSettings.externalConfig', 'External 配置') }}</h2>
        <span class="muted">{{ tt('chatSettings.count', '{count} 个', { count: profiles.length }) }}</span>
      </div>
      <table class="table">
        <thead>
          <tr>
            <th>{{ tt('chatSettings.colName', '名称') }}</th>
            <th>Base URL</th>
            <th>{{ tt('chatSettings.colModel', '模型') }}</th>
            <th>{{ tt('chatSettings.colDefault', '默认') }}</th>
            <th>Key</th>
            <th>{{ tt('chatSettings.colActions', '操作') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="profile in profiles" :key="profile.id">
            <td>{{ profile.name }}</td>
            <td class="mono">{{ profile.baseUrl }}</td>
            <td class="mono">{{ profile.model }}</td>
            <td><span v-if="profile.isDefault" class="badge badge--ok">{{ tt('chatSettings.defaultBadge', '默认') }}</span><span v-else>—</span></td>
            <td>{{ profile.hasApiKey ? tt('chatSettings.saved', '已保存') : tt('chatSettings.notSaved', '未保存') }}</td>
            <td class="actions">
              <button class="mini" type="button" @click="test(profile)">{{ tt('chatSettings.test', '测试') }}</button>
              <button class="mini" type="button" @click="makeDefault(profile)">{{ tt('chatSettings.setDefault', '设默认') }}</button>
              <button class="mini" type="button" @click="edit(profile)">{{ tt('chatSettings.edit', '编辑') }}</button>
              <button class="mini danger" type="button" @click="remove(profile)">{{ tt('chatSettings.delete', '删除') }}</button>
              <span v-if="testResults[profile.id]" class="test-result" :class="{ ok: testResults[profile.id].ok }">
                {{ testResults[profile.id].ok ? `OK ${testResults[profile.id].latencyMs}ms` : testResults[profile.id].message }}
              </span>
            </td>
          </tr>
          <tr v-if="!profiles.length"><td colspan="6" class="empty">{{ tt('chatSettings.emptyProfiles', '暂无配置；先确认数据出境，再加 allowlist 与配置。') }}</td></tr>
        </tbody>
      </table>

      <div class="form">
        <h3>{{ editingId ? tt('chatSettings.editConfig', '编辑配置') : tt('chatSettings.newConfig', '新增配置') }}</h3>
        <div class="row preset-row">
          <span class="muted">{{ tt('chatSettings.preset', '快速预设：') }}</span>
          <button class="mini" type="button" @click="useQwenPreset">{{ tt('chatSettings.presetQwen', '千问 Qwen3.8 Flash') }}</button>
          <button class="mini" type="button" @click="useDeepSeekPreset">DeepSeek</button>
        </div>
        <div class="form-grid">
          <label>{{ tt('chatSettings.name', '名称') }}<input v-model="form.name" :placeholder="tt('chatSettings.namePlaceholder', '如 deepseek-prod')" /></label>
          <label>Base URL<input v-model="form.baseUrl" placeholder="https://api.example.com/v1" /></label>
          <label>{{ tt('chatSettings.model', '模型') }}<input v-model="form.model" placeholder="deepseek-chat" /></label>
          <label>API Key<input v-model="form.apiKey" type="password" :placeholder="editingId ? tt('chatSettings.apiKeyKeep', '留空保持不变') : 'sk-...'" /></label>
          <label>Temperature<input v-model.number="form.temperature" type="number" min="0" max="2" step="0.1" /></label>
          <label>Max tokens<input v-model.number="form.maxTokens" type="number" min="1" max="8192" /></label>
        </div>
        <p class="endpoint-preview">{{ tt('chatSettings.endpointPreview', '最终请求地址：') }}<code>{{ baseUrlPreview }}</code></p>
        <p v-if="baseUrlError" class="form-error">{{ baseUrlError }}</p>
        <p v-if="allowlistMissing" class="form-warning">{{ tt('chatSettings.allowlistMissing', '当前 host 不在平台 allowlist，保存会失败；请先在下方添加 {host}。', { host: hostOf(form.baseUrl) }) }}</p>
        <div class="row">
          <button class="btn primary" type="button" :disabled="saving || !!baseUrlError" @click="save">
            <PhFloppyDisk :size="16" /> {{ saving ? tt('chatSettings.saving', '保存中…') : tt('chatSettings.save', '保存') }}
          </button>
          <button class="btn" type="button" @click="resetForm">{{ tt('chatSettings.clear', '清空') }}</button>
          <span v-if="!policy?.externalEnabled" class="muted"><PhWarning :size="14" /> {{ tt('chatSettings.needEgress', '需先确认数据出境') }}</span>
        </div>
      </div>
    </section>

    <section class="card">
      <div class="card__head"><h2>{{ tt('chatSettings.roleModels', '角色模型') }}</h2><span class="muted">{{ tt('chatSettings.roleModelsHint', '平台默认=强制平台；租户默认=租户 external/平台；External=指定配置') }}</span></div>
      <table class="table">
        <thead><tr><th>{{ tt('chatSettings.colRole', '角色') }}</th><th>Provider</th><th>{{ tt('chatSettings.colProfile', '配置') }}</th><th></th></tr></thead>
        <tbody>
          <tr v-for="role in roles" :key="role.participantId">
            <td>{{ role.name }} <span class="muted">{{ role.code }}</span></td>
            <td>
              <select v-model="roleSelection[role.participantId].provider" class="select">
                <option value="PLATFORM">{{ tt('chatSettings.platformDefault', '平台默认（强制平台）') }}</option>
                <option value="TENANT_DEFAULT">{{ tt('chatSettings.tenantDefault', '租户默认') }}</option>
                <option value="EXTERNAL" :disabled="!policy?.externalEnabled">External</option>
              </select>
            </td>
            <td>
              <select
                v-if="roleSelection[role.participantId].provider === 'EXTERNAL'"
                v-model="roleSelection[role.participantId].modelProfileId"
                class="select"
              >
                <option :value="undefined">{{ tt('chatSettings.selectProfile', '选择配置') }}</option>
                <option v-for="profile in profiles" :key="profile.id" :value="profile.id">{{ profile.name }}</option>
              </select>
              <span v-else class="muted">
                {{ roleSelection[role.participantId].provider === 'PLATFORM' ? tt('chatSettings.platformModel', '平台模型') : tt('chatSettings.tenantExternalPlatform', '租户默认 external / 平台') }}
              </span>
            </td>
            <td class="actions">
              <button class="mini" type="button" @click="openPersona(role)">{{ tt('chatSettings.persona', '人设') }}</button>
              <button class="mini" type="button" @click="saveRole(role)">{{ tt('chatSettings.save', '保存') }}</button>
            </td>
          </tr>
        </tbody>
      </table>
    </section>

    <div v-if="personaEditing" class="persona-modal">
      <div class="persona-dialog">
        <div class="card__head">
          <h2>{{ tt('chatSettings.personaTitle', '角色人设 · {name}', { name: personaEditing.name }) }}</h2>
          <span class="muted">{{ tt('chatSettings.personaHint', '像真人聊天，不要输出长篇模板') }}</span>
        </div>
        <textarea v-model="personaForm.systemPrompt" class="persona-prompt" rows="8" />
        <div class="persona-grid">
          <label>{{ tt('chatSettings.personaName', '姓名') }} <input v-model="personaForm.name" /></label>
          <label>{{ tt('chatSettings.nationality', '国籍') }} <input v-model="personaForm.nationality" /></label>
          <label>{{ tt('chatSettings.age', '年龄') }} <input v-model.number="personaForm.age" type="number" min="1" max="120" /></label>
          <label>{{ tt('chatSettings.nativeLanguage', '母语') }} <input v-model="personaForm.nativeLanguage" /></label>
          <label>{{ tt('chatSettings.secondaryLanguage', '第二语言') }} <input v-model="personaForm.secondaryLanguage" /></label>
          <label>{{ tt('chatSettings.allowedPhrases', '常用语白名单') }} <input v-model="personaForm.allowedPhrases" :placeholder="tt('chatSettings.allowedPhrasesPlaceholder', '你好 谢谢 再见')" /></label>
          <label>{{ tt('chatSettings.maxSecondaryChars', '第二语言最大字数') }} <input v-model.number="personaForm.maxSecondaryChars" type="number" min="0" max="80" /></label>
          <label>{{ tt('chatSettings.primaryRatio', '主语言占比') }} <input v-model.number="personaForm.primaryRatio" type="number" min="0.5" max="1" step="0.01" /></label>
        </div>
        <label>{{ tt('chatSettings.travel', '旅行经历') }} <input v-model="personaForm.travel" placeholder="Beijing, Shanghai" /></label>
        <label>{{ tt('chatSettings.interests', '兴趣') }} <input v-model="personaForm.interests" placeholder="food, culture" /></label>
        <label>{{ tt('chatSettings.personality', '性格') }} <input v-model="personaForm.personality" placeholder="lively, curious" /></label>
        <div class="row">
          <label>{{ tt('chatSettings.maxChars', '单条最大字数') }}
            <input v-model.number="personaForm.maxReplyChars" type="number" min="60" max="1200" />
          </label>
          <label class="inline-check">
            <input v-model="personaForm.allowTables" type="checkbox" />
            {{ tt('chatSettings.allowTable', '允许表格') }}
          </label>
        </div>
        <div class="row">
          <button class="btn primary" type="button" @click="savePersona">{{ tt('chatSettings.savePersona', '保存人设') }}</button>
          <button class="btn" type="button" @click="personaEditing = null">{{ tt('chatSettings.cancel', '取消') }}</button>
        </div>
      </div>
    </div>

    <section v-if="platformAdmin" class="card">
      <div class="card__head"><h2>{{ tt('chatSettings.allowlist', '平台 Allowlist') }}</h2><span class="muted">{{ tt('chatSettings.allowlistHint', 'external base_url host 必须在此白名单') }}</span></div>
      <div class="row">
        <input v-model="newHost" class="input" placeholder="api.example.com" />
        <button class="btn primary" type="button" @click="addHost"><PhPlus :size="16" /> {{ tt('chatSettings.add', '添加') }}</button>
      </div>
      <ul class="host-list">
        <li v-for="host in allowlist" :key="host">
          <span class="mono">{{ host }}</span>
          <button class="mini danger" type="button" @click="removeHost(host)"><PhTrash :size="14" /></button>
        </li>
        <li v-if="!allowlist.length" class="muted">{{ tt('chatSettings.allowlistEmpty', '暂无 allowlist；external 配置会因域名未放行而失败。') }}</li>
      </ul>
    </section>

    <section class="card">
      <div class="card__head"><h2>{{ tt('chatSettings.audit', '审计') }}</h2><span class="muted">{{ tt('chatSettings.last30', '最近 30 条') }}</span></div>
      <table class="table">
        <thead><tr><th>{{ tt('chatSettings.colTime', '时间') }}</th><th>{{ tt('chatSettings.colActor', '操作人') }}</th><th>{{ tt('chatSettings.colAction', '动作') }}</th><th>{{ tt('chatSettings.colDetail', '详情') }}</th></tr></thead>
        <tbody>
          <tr v-for="item in audits" :key="item.id">
            <td class="mono">{{ item.createdAt }}</td>
            <td>{{ item.actor || '—' }}</td>
            <td class="mono">{{ item.action }}</td>
            <td class="mono detail">{{ item.detailJson }}</td>
          </tr>
          <tr v-if="!audits.length"><td colspan="4" class="empty">{{ tt('chatSettings.noAudit', '暂无审计') }}</td></tr>
        </tbody>
      </table>
    </section>
  </section>
</template>

<style scoped>
.settings-page { display: flex; flex-direction: column; gap: var(--space-4); max-width: 1180px; }
.page-head { display: flex; align-items: center; justify-content: space-between; }
.page-head h1 { margin: 0; font-size: var(--fs-h1); }
.muted { color: var(--text-tertiary); font-size: var(--fs-small); }
.card { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); }
.card__head { display: flex; align-items: center; justify-content: space-between; margin-bottom: var(--space-3); }
.card h2 { margin: 0; font-size: var(--fs-h3); }
.card h3 { margin: var(--space-4) 0 var(--space-2); font-size: var(--fs-body); }
.alert { padding: var(--space-3); border-radius: var(--radius-md); font-size: var(--fs-small); }
.alert--error { background: var(--color-danger-soft); color: var(--color-danger); }
.alert--ok { background: var(--color-success-soft); color: var(--color-success); }
.badge { padding: 2px 8px; border-radius: var(--radius-full); font-size: 11px; }
.badge--ok { background: var(--color-success-soft); color: var(--color-success); }
.badge--off { background: var(--bg-muted); color: var(--text-tertiary); }
.row { display: flex; align-items: center; gap: var(--space-3); flex-wrap: wrap; }
.btn, .mini { display: inline-flex; align-items: center; gap: 4px; border: 1px solid var(--border); background: var(--bg-surface); color: var(--text-primary); border-radius: var(--radius-md); cursor: pointer; }
.btn { height: 34px; padding: 0 var(--space-3); }
.btn.primary { background: var(--color-primary); border-color: transparent; color: var(--color-text-inverse); }
.btn.danger, .mini.danger { color: var(--color-danger); }
.btn:disabled { opacity: 0.5; cursor: not-allowed; }
.mini { height: 26px; padding: 0 8px; font-size: var(--fs-small); }
.table { width: 100%; border-collapse: collapse; font-size: var(--fs-small); }
.table th, .table td { text-align: left; padding: 8px; border-bottom: 1px solid var(--border); vertical-align: top; }
.table th { color: var(--text-secondary); font-weight: var(--fw-medium); background: var(--bg-header); }
.actions { display: flex; gap: 4px; flex-wrap: wrap; align-items: center; }
.test-result { font-size: 11px; color: var(--color-danger); }
.test-result.ok { color: var(--color-success); }
.mono { font-family: var(--fs-mono); font-size: 12px; overflow-wrap: anywhere; }
.detail { max-width: 420px; }
.empty { text-align: center; color: var(--text-tertiary); }
.form { border-top: 1px dashed var(--border); margin-top: var(--space-4); }
.preset-row { justify-content: flex-start; }
.persona-modal { position: fixed; inset: 0; z-index: 20; display: flex; align-items: center; justify-content: center; background: rgba(0,0,0,.35); }
.persona-dialog { width: min(720px, calc(100vw - 32px)); max-height: calc(100vh - 48px); overflow: auto; display: flex; flex-direction: column; gap: var(--space-3); padding: var(--space-4); border-radius: var(--radius-lg); background: var(--bg-surface); }
.persona-grid { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-2); }
.persona-grid label { display: flex; flex-direction: column; align-items: stretch !important; }
.persona-grid input, .persona-dialog > label input { height: 30px; border: 1px solid var(--border); border-radius: var(--radius-sm); padding: 0 var(--space-2); background: var(--bg-surface); color: var(--text-primary); }
.persona-prompt { width: 100%; min-height: 140px; resize: vertical; border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-2); color: var(--text-primary); background: var(--bg-surface); font: inherit; line-height: 1.5; }
.persona-dialog label { display: flex; align-items: center; gap: var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.persona-dialog input[type="number"] { width: 100px; height: 30px; border: 1px solid var(--border); border-radius: var(--radius-sm); padding: 0 var(--space-2); background: var(--bg-surface); color: var(--text-primary); }
.inline-check { margin-left: var(--space-4); }
.endpoint-preview { margin: 0; color: var(--text-secondary); font-size: var(--fs-small); }
.endpoint-preview code { overflow-wrap: anywhere; }
.form-error { margin: 0; color: var(--color-danger); font-size: var(--fs-small); }
.form-warning { margin: 0; color: var(--color-warning); font-size: var(--fs-small); }
.form-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: var(--space-3); }
.form-grid label { display: flex; flex-direction: column; gap: 4px; color: var(--text-secondary); font-size: var(--fs-small); }
.form-grid input, .input, .select {
  height: 32px; border: 1px solid var(--border); border-radius: var(--radius-md);
  padding: 0 8px; background: var(--bg-surface); color: var(--text-primary); font: inherit;
}
.host-list { list-style: none; margin: var(--space-3) 0 0; padding: 0; display: flex; flex-direction: column; gap: 6px; }
.host-list li { display: flex; align-items: center; justify-content: space-between; border-bottom: 1px solid var(--border); padding-bottom: 6px; }
@media (max-width: 900px) { .table { display: block; overflow-x: auto; } }
</style>
