<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  CUSTOM_LICENSE, INTERNAL_LICENSE_VALUES, PUBLIC_LICENSE_VALUES, isPresetLicense, licenseScope
} from '@/views/artifacts/modelCardLicenses'
import { tt } from '@/utils/i18nText'

const props = defineProps<{ modelValue?: string; publicOnly?: boolean; testId?: string }>()
const emit = defineEmits<{ (e: 'update:modelValue', value: string): void }>()

const customMode = ref(Boolean(props.modelValue) && !isPresetLicense(props.modelValue))
const selected = ref(customMode.value ? CUSTOM_LICENSE : (props.modelValue || ''))
const customValue = ref(customMode.value ? (props.modelValue || '') : '')

watch(() => props.modelValue, (value) => {
  if (isPresetLicense(value)) {
    customMode.value = false
    selected.value = value || ''
    customValue.value = ''
  } else if (customMode.value) {
    selected.value = CUSTOM_LICENSE
    customValue.value = value || ''
  } else {
    selected.value = ''
    customValue.value = ''
  }
}, { immediate: true })

const scope = computed(() => licenseScope(props.modelValue))
const statusText = computed(() => {
  if (!props.modelValue) {
    return props.publicOnly
      ? tt('modelCard.licensePublicMissingHint', '请选择公开许可证。')
      : tt('modelCard.licenseMissingHint', '请选择内部或公开许可证；不确定时先选 Internal-Only。')
  }
  if (scope.value === 'internal') {
    return tt('modelCard.licenseInternalHint', '仅限内部使用，不能直接发布到 Hugging Face / ModelScope。')
  }
  if (scope.value === 'public') {
    return tt('modelCard.licensePublicHint', '公开许可证；发布前仍需确认基座模型许可证允许衍生分发。')
  }
  return tt('modelCard.licenseCustomHint', '自定义许可证需人工确认是否允许公开发布。')
})

/** 选择预置许可证或进入自定义输入。 */
function onSelect(): void {
  if (selected.value === CUSTOM_LICENSE) {
    customMode.value = true
    emit('update:modelValue', customValue.value)
    return
  }
  customMode.value = false
  emit('update:modelValue', selected.value)
}

/** 自定义许可证输入。 */
function onCustomInput(): void {
  if (selected.value === CUSTOM_LICENSE) emit('update:modelValue', customValue.value)
}
</script>

<template>
  <div class="license-control" :data-testid="testId || 'model-card-license'">
    <select v-model="selected" class="control" @change="onSelect">
      <option value="" disabled>{{ tt('modelCard.licensePlaceholder', '请选择许可证') }}</option>
      <optgroup v-if="!publicOnly" :label="tt('modelCard.licenseInternalGroup', '内部许可')">
        <option v-for="value in INTERNAL_LICENSE_VALUES" :key="value" :value="value">{{ value }}</option>
      </optgroup>
      <optgroup :label="tt('modelCard.licensePublicGroup', '公开/开源许可')">
        <option v-for="value in PUBLIC_LICENSE_VALUES" :key="value" :value="value">{{ value }}</option>
      </optgroup>
      <option :value="CUSTOM_LICENSE">{{ tt('modelCard.licenseCustom', '其他（手动输入）') }}</option>
    </select>
    <input
      v-if="selected === CUSTOM_LICENSE"
      v-model="customValue"
      class="control"
      type="text"
      :placeholder="tt('modelCard.licenseCustomPlaceholder', '例如：Apache-2.0 WITH LLVM-exception')"
      @input="onCustomInput"
    />
    <span :class="['license-status', `is-${scope}`]">{{ statusText }}</span>
  </div>
</template>

<style scoped>
.license-control {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.license-status {
  font-size: var(--fs-small);
  line-height: 1.5;
}
.license-status.is-internal { color: var(--color-warning); }
.license-status.is-public { color: var(--color-success); }
.license-status.is-custom { color: var(--color-warning); }
</style>
