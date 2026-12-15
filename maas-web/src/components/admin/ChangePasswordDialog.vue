<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * ChangePasswordDialog 修改密码（支持强制模式：不可关闭，成功后需重新登录）。
 */
import { ref } from 'vue'
import { changeMyPassword } from '@/api/admin'
import { useToast } from '@/composables/useToast'
import { useAuthStore } from '@/stores/auth'
import { useRouter } from 'vue-router'
import { tt } from '@/utils/i18nText'

const props = withDefaults(defineProps<{ visible: boolean; forced?: boolean }>(), { forced: false })
const emit = defineEmits<{ (e: 'update:visible', v: boolean): void; (e: 'saved'): void }>()

const toast = useToast()
const auth = useAuthStore()
const router = useRouter()
const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const saving = ref(false)

function close(): void {
  if (props.forced) return
  emit('update:visible', false)
}

async function submit(): Promise<void> {
  if (newPassword.value.length < 6) {
    toast.error(tt('account.tooShort', '新密码至少 6 位'))
    return
  }
  if (newPassword.value !== confirmPassword.value) {
    toast.error(tt('account.mismatch', '两次输入不一致'))
    return
  }
  saving.value = true
  try {
    await changeMyPassword(oldPassword.value, newPassword.value)
    toast.success(tt('account.changed', '密码已修改'))
    emit('saved')
    if (props.forced) {
      auth.logout()
      void router.push('/login')
    } else {
      emit('update:visible', false)
    }
  } catch (e) {
    toast.error((e as Error).message)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <div v-if="visible" class="overlay" @mousedown.self="close">
      <div class="dialog">
        <h3 class="dialog__title">{{ tt('account.title', '修改密码') }}</h3>
        <p v-if="forced" class="dialog__hint">{{ tt('account.forcedHint', '首次登录需修改初始密码后才能继续。') }}</p>
        <label class="field"><span>{{ tt('account.old', '旧密码') }}</span><input v-model="oldPassword" type="password" class="control" /></label>
        <label class="field"><span>{{ tt('account.new', '新密码') }}</span><input v-model="newPassword" type="password" class="control" /></label>
        <label class="field"><span>{{ tt('account.confirm', '确认新密码') }}</span><input v-model="confirmPassword" type="password" class="control" /></label>
        <div class="dialog__footer">
          <button v-if="!forced" class="btn" type="button" @click="close">{{ tt('common.cancel', '取消') }}</button>
          <button class="btn btn--primary" type="button" :disabled="saving" @click="submit">{{ tt('common.save', '保存') }}</button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.overlay { position: fixed; inset: 0; z-index: 1200; display: flex; align-items: center; justify-content: center; background: var(--overlay); }
.dialog { width: 420px; background: var(--bg-elevated); border: 1px solid var(--border); border-radius: var(--radius-lg); padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-3); }
.dialog__title { margin: 0; font-size: var(--fs-h3); }
.dialog__hint { margin: 0; font-size: var(--fs-small); color: var(--color-warning); }
.dialog__footer { display: flex; justify-content: flex-end; gap: var(--space-2); }
.field { display: flex; flex-direction: column; gap: var(--space-1); font-size: var(--fs-small); color: var(--text-secondary); }
.control { height: var(--control-height); padding: 0 var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.btn { height: var(--control-height); padding: 0 var(--space-4); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); cursor: pointer; }
.btn--primary { background: var(--color-primary); border-color: var(--color-primary); color: var(--color-text-inverse); }
</style>
