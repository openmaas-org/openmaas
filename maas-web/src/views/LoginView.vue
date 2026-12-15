<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * LoginView 登录页 —— 对照规划文档 §9.5（鉴权）；网关静态账号签发 JWT
 *
 * 登录成功后写入 auth store（localStorage），并跳转 redirect 或首页。
 */
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PhEye, PhEyeSlash, PhSignIn } from '@phosphor-icons/vue'
import { login } from '@/api/auth'
import { ApiError } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import { useAppStore, LOCALE_OPTIONS } from '@/stores/app'
import { tt } from '@/utils/i18nText'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const appStore = useAppStore()

const username = ref('')
const password = ref('')
const remember = ref<boolean>(localStorage.getItem('maas.remember') !== 'false')
const loading = ref(false)
const error = ref('')
const showPassword = ref(false)
const showTenant = ref(false)
const tenantCode = ref('')
const tenantDomain = ref('')
const version = typeof __APP_VERSION__ === 'string' ? __APP_VERSION__ : ''
const expired = route.query.expired === '1'

if (expired) {
  error.value = tt('auth.loginExpired', '登录已过期，请重新登录')
}

/** 登录后回跳目标：仅接受站内绝对路径（防开放重定向），否则回首页。 */
function safeRedirect(raw: unknown): string {
  const value = typeof raw === 'string' ? raw : ''
  if (value.startsWith('/') && !value.startsWith('//') && !value.startsWith('/login')) {
    return value
  }
  return '/'
}

async function onSubmit(): Promise<void> {
  error.value = ''
  const user = username.value.trim()
  if (!user || !password.value) {
    error.value = tt('auth.required', '请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const res = await login(
      user,
      password.value,
      remember.value,
      tenantCode.value || undefined,
      tenantDomain.value || undefined
    )
    auth.setSession(res.token, user, res.tenantId ?? 0, remember.value, !!res.mustChangePassword, res.expiresIn)
    await router.replace(safeRedirect(route.query.redirect))
  } catch (e) {
    if (!(e instanceof ApiError)) {
      error.value = (e as Error).message
    } else if (e.code === -1) {
      error.value = tt('auth.networkError', '无法连接服务，请检查网络或网关')
    } else if (e.code === 401 || e.code === 40100) {
      error.value = tt('auth.failed', '用户名或密码错误')
    } else if (e.code === 403) {
      error.value = tt('auth.forbidden', '账号无权限或已禁用')
    } else if (e.code === 429) {
      error.value = tt('auth.rateLimited', '尝试过于频繁，请稍后再试')
    } else {
      error.value = e.message
    }
  } finally {
    loading.value = false
  }
}

function onLocale(v: string): void {
  appStore.setLocale(v)
}

/** 关闭租户登录时清空临时租户字段，避免下次误用。 */
function onTenantToggle(): void {
  if (!showTenant.value) {
    tenantCode.value = ''
    tenantDomain.value = ''
  }
}
</script>

<template>
  <div class="login">
    <div class="login__lang">
      <select
        class="login__lang-select"
        :value="appStore.locale"
        @change="onLocale(($event.target as HTMLSelectElement).value)"
      >
        <option v-for="l in LOCALE_OPTIONS" :key="l.value" :value="l.value">{{ l.label }}</option>
      </select>
    </div>

    <form class="card" @submit.prevent="onSubmit">
      <div class="card__brand">
        <span class="card__logo">OM</span>
        <span class="card__name">OpenMaas</span>
      </div>
      <p class="card__subtitle">{{ tt('auth.subtitle', '私有化模型训推平台') }}</p>

      <label class="field">
        <span class="field__label">{{ tt('auth.username', '用户名') }}</span>
        <input
          v-model="username"
          class="field__control"
          autocomplete="username"
          autofocus
          spellcheck="false"
        />
      </label>
      <label class="field">
        <span class="field__label">{{ tt('auth.password', '密码') }}</span>
        <span class="field__password">
          <input
            v-model="password"
            class="field__control field__control--password"
            :type="showPassword ? 'text' : 'password'"
            autocomplete="current-password"
          />
          <button
            type="button"
            class="field__toggle"
            :aria-label="showPassword ? tt('auth.hidePassword', '隐藏密码') : tt('auth.showPassword', '显示密码')"
            :title="showPassword ? tt('auth.hidePassword', '隐藏密码') : tt('auth.showPassword', '显示密码')"
            @click="showPassword = !showPassword"
          >
            <PhEyeSlash v-if="showPassword" :size="18" />
            <PhEye v-else :size="18" />
          </button>
        </span>
      </label>

      <div class="login-options">
        <label class="remember">
          <input v-model="remember" type="checkbox" />
          <span>{{ tt('auth.remember', '记住我') }}</span>
        </label>
        <label class="remember">
          <input
            v-model="showTenant"
            type="checkbox"
            aria-controls="tenant-panel"
            :aria-expanded="showTenant"
            @change="onTenantToggle"
          />
          <span>{{ tt('auth.tenantUse', '租户登录') }}</span>
        </label>
      </div>

      <div v-if="showTenant" id="tenant-panel" class="tenant-panel">
        <p class="tenant-panel__title">{{ tt('auth.tenantPanelTitle', '租户登录选项') }}</p>
        <label class="field">
          <span class="field__label">{{ tt('auth.tenantCode', '租户编码') }}</span>
          <input v-model="tenantCode" class="field__control" autocomplete="organization" spellcheck="false" />
          <span class="field__hint">{{ tt('auth.tenantCodeHint', '单租户部署留空；编码优先于域名') }}</span>
        </label>
        <label class="field">
          <span class="field__label">{{ tt('auth.tenantDomain', '租户域名') }}</span>
          <input v-model="tenantDomain" class="field__control" autocomplete="off" spellcheck="false" placeholder="acme.example.com" />
          <span class="field__hint">{{ tt('auth.tenantDomainHint', '按域名解析租户，后端校验状态') }}</span>
        </label>
      </div>

      <p v-if="error" class="card__error" role="alert" aria-live="assertive">{{ error }}</p>

      <button class="btn" type="submit" :disabled="loading || !username.trim() || !password">
        <PhSignIn :size="16" />
        {{ loading ? tt('common.loading', '加载中...') : tt('auth.signIn', '登录') }}
      </button>

      <p v-if="version" class="card__version">OpenMaas v{{ version }}</p>
    </form>
  </div>
</template>

<style scoped>
.login {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  background: var(--bg-page);
  position: relative;
}
.login__lang {
  position: absolute;
  top: var(--space-5);
  inset-inline-end: var(--space-6);
}
.login__lang-select {
  height: var(--control-height);
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
}
.card {
  width: 380px;
  max-width: calc(100vw - var(--space-8));
  padding: var(--space-7);
  background: var(--bg-surface);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-md);
}
.card__brand {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
}
.card__logo {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-text-inverse);
  font-weight: var(--fw-semibold);
}
.card__name {
  font-size: var(--fs-h2);
  font-weight: var(--fw-semibold);
  color: var(--text-primary);
}
.card__subtitle {
  text-align: center;
  color: var(--text-tertiary);
  font-size: var(--fs-small);
  margin: var(--space-2) 0 var(--space-6);
}
.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin-bottom: var(--space-4);
}
.field__label {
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
.field__control:focus {
  outline: none;
  border-color: var(--color-primary);
  box-shadow: 0 0 0 3px var(--focus-ring);
}
.field__password {
  position: relative;
  display: block;
}
.field__control--password {
  width: 100%;
  padding-inline-end: 42px;
  box-sizing: border-box;
}
.field__toggle {
  position: absolute;
  inset-inline-end: 4px;
  top: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  transform: translateY(-50%);
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
}
.field__toggle:hover {
  color: var(--text-primary);
  background: var(--bg-subtle);
}
.field__hint {
  font-size: var(--fs-small);
  color: var(--text-tertiary);
}
.login-options {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
  margin-bottom: var(--space-4);
}
.remember {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--text-secondary);
  font-size: var(--fs-body);
  cursor: pointer;
}
.tenant-panel {
  display: grid;
  gap: var(--space-4);
  margin-bottom: var(--space-4);
  padding: var(--space-4);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-subtle);
}
.tenant-panel__title {
  margin: 0;
  color: var(--text-secondary);
  font-size: var(--fs-small);
  font-weight: var(--fw-medium);
}
.tenant-panel .field {
  margin-bottom: 0;
}
.card__error {
  color: var(--color-danger);
  font-size: var(--fs-small);
  margin: 0 0 var(--space-3);
}
.btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  width: 100%;
  height: var(--control-height);
  border: none;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-text-inverse);
  font-size: var(--fs-body);
  font-weight: var(--fw-medium);
  cursor: pointer;
}
.btn:hover {
  background: var(--color-primary-hover);
}
.btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.card__version {
  margin: var(--space-4) 0 0;
  text-align: center;
  color: var(--text-tertiary);
  font-size: var(--fs-small);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
</style>
