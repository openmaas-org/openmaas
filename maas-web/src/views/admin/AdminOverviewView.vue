<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * AdminOverviewView 管理概览。
 */
import { onMounted, ref } from 'vue'
import { StatCard } from '@/components/common'
import { getAdminOverview, type AdminOverview } from '@/api/admin'
import { tt } from '@/utils/i18nText'

const data = ref<AdminOverview | null>(null)

onMounted(async () => {
  data.value = await getAdminOverview().catch(() => null)
})
</script>

<template>
  <div class="stat-row">
    <StatCard :label="tt('admin.overview.tenants', '租户数')" :value="data?.tenantCount ?? '—'" />
    <StatCard :label="tt('admin.overview.users', '用户数')" :value="data?.userCount ?? '—'" />
    <StatCard :label="tt('admin.overview.roles', '角色数')" :value="data?.roleCount ?? '—'" />
    <StatCard :label="tt('admin.overview.audit24h', '近 24h 审计')" :value="data?.auditLast24h ?? '—'" />
  </div>
</template>

<style scoped>
.stat-row { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: var(--space-3); }
</style>
