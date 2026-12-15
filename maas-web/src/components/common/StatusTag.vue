<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/**
 * StatusTag 状态标签 —— 对照规划文档 §4 状态模型（颜色 + 图标 + 文字）
 *
 * 用法：<StatusTag status="available" type="base-model" />
 * 文案走 i18n（`status.*`），第五步补齐 messages；当前回退为中文。
 */
import { computed, type Component } from 'vue'
import {
  PhQuestion,
  PhCheckCircle,
  PhCircle,
  PhClock,
  PhCpu,
  PhMinusCircle,
  PhMoon,
  PhPause,
  PhSpinnerGap,
  PhWarningCircle,
  PhXCircle,
  PhMagnifyingGlass,
  PhTimer
} from '@phosphor-icons/vue'
import { tt } from '@/utils/i18nText'

type Tone = 'neutral' | 'primary' | 'success' | 'warning' | 'danger' | 'info'

interface StatusMeta {
  /** i18n key */
  key: string
  /** 回退中文 */
  label: string
  tone: Tone
  icon: Component
}

const BASE_MODEL_STATUS_MAP: Record<string, StatusMeta> = {
  registered: { key: 'baseModel.status.registered', label: '已注册', tone: 'neutral', icon: PhCircle },
  available: { key: 'baseModel.status.available', label: '已就绪', tone: 'success', icon: PhCheckCircle },
  offline: { key: 'baseModel.status.offline', label: '离线', tone: 'warning', icon: PhMinusCircle },
  deprecated: { key: 'baseModel.status.deprecated', label: '已废弃', tone: 'danger', icon: PhXCircle }
}

const PULL_TASK_STATUS_MAP: Record<string, StatusMeta> = {
  pending: { key: 'pullTask.status.pending', label: '等待中', tone: 'neutral', icon: PhClock },
  running: { key: 'pullTask.status.running', label: '下载中', tone: 'primary', icon: PhSpinnerGap },
  succeeded: { key: 'pullTask.status.succeeded', label: '成功', tone: 'success', icon: PhCheckCircle },
  failed: { key: 'pullTask.status.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  cancelled: { key: 'pullTask.status.cancelled', label: '已取消', tone: 'neutral', icon: PhXCircle },
  paused: { key: 'pullTask.status.paused', label: '已暂停', tone: 'warning', icon: PhPause },
  abandoned: { key: 'pullTask.status.abandoned', label: '已放弃', tone: 'neutral', icon: PhXCircle }
}

/** 数据集 UI 状态（归一化后）。 */
const DATASET_STATUS_MAP: Record<string, StatusMeta> = {
  registered: { key: 'datasetStatus.registered', label: '已注册', tone: 'neutral', icon: PhCircle },
  syncing: { key: 'datasetStatus.syncing', label: '导入中', tone: 'warning', icon: PhSpinnerGap },
  ready: { key: 'datasetStatus.ready', label: '可用', tone: 'success', icon: PhCheckCircle },
  failed: { key: 'datasetStatus.failed', label: '导入失败', tone: 'danger', icon: PhWarningCircle },
  archived: { key: 'datasetStatus.archived', label: '已归档', tone: 'neutral', icon: PhXCircle }
}

/** 训练任务状态。 */
const TRAINING_STATUS_MAP: Record<string, StatusMeta> = {
  pending: { key: 'trainingStatus.pending', label: '等待中', tone: 'neutral', icon: PhClock },
  queued: { key: 'trainingStatus.queued', label: '排队中', tone: 'neutral', icon: PhClock },
  running: { key: 'trainingStatus.running', label: '训练中', tone: 'warning', icon: PhSpinnerGap },
  paused: { key: 'trainingStatus.paused', label: '已暂停', tone: 'neutral', icon: PhPause },
  succeeded: { key: 'trainingStatus.succeeded', label: '成功', tone: 'success', icon: PhCheckCircle },
  failed: { key: 'trainingStatus.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  cancelled: { key: 'trainingStatus.cancelled', label: '已取消', tone: 'neutral', icon: PhXCircle },
  abandoned: { key: 'trainingStatus.abandoned', label: '已放弃', tone: 'neutral', icon: PhXCircle }
}

/** 镜像构建状态。 */
const IMAGE_BUILD_STATUS_MAP: Record<string, StatusMeta> = {
  pending: { key: 'buildStatus.pending', label: '等待中', tone: 'neutral', icon: PhClock },
  queued: { key: 'buildStatus.queued', label: '排队中', tone: 'info', icon: PhClock },
  running: { key: 'buildStatus.running', label: '构建中', tone: 'warning', icon: PhSpinnerGap },
  paused: { key: 'buildStatus.paused', label: '已暂停', tone: 'warning', icon: PhPause },
  cancelling: { key: 'buildStatus.cancelling', label: '取消中', tone: 'warning', icon: PhSpinnerGap },
  succeeded: { key: 'buildStatus.succeeded', label: '成功', tone: 'success', icon: PhCheckCircle },
  failed: { key: 'buildStatus.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  abandoned: { key: 'buildStatus.abandoned', label: '已放弃', tone: 'neutral', icon: PhXCircle },
  cancelled: { key: 'buildStatus.cancelled', label: '已取消', tone: 'neutral', icon: PhXCircle }
}

/** 制品状态。 */
const ARTIFACT_STATUS_MAP: Record<string, StatusMeta> = {
  registered: { key: 'artifactStatus.registered', label: '已注册', tone: 'neutral', icon: PhCircle },
  available: { key: 'artifactStatus.available', label: '可用', tone: 'success', icon: PhCheckCircle },
  deprecated: { key: 'artifactStatus.deprecated', label: '已废弃', tone: 'warning', icon: PhMinusCircle },
  deleted: { key: 'artifactStatus.deleted', label: '已删除', tone: 'danger', icon: PhXCircle }
}

/** 制品阶段（DEV/STAGING/PROD）。 */
const ARTIFACT_STAGE_MAP: Record<string, StatusMeta> = {
  DEV: { key: 'artifactStage.DEV', label: 'DEV', tone: 'neutral', icon: PhCircle },
  STAGING: { key: 'artifactStage.STAGING', label: 'STAGING', tone: 'info', icon: PhCircle },
  PROD: { key: 'artifactStage.PROD', label: 'PROD', tone: 'success', icon: PhCheckCircle }
}

/** 图像生成任务状态（ADR-0018）。 */
const IMAGEGEN_STATUS_MAP: Record<string, StatusMeta> = {
  queued: { key: 'imagegen.status.queued', label: '排队中', tone: 'neutral', icon: PhClock },
  leased: { key: 'imagegen.status.leased', label: '已分配', tone: 'info', icon: PhClock },
  loading: { key: 'imagegen.status.loading', label: '加载中', tone: 'warning', icon: PhSpinnerGap },
  running: { key: 'imagegen.status.running', label: '生成中', tone: 'warning', icon: PhSpinnerGap },
  cancelling: { key: 'imagegen.status.cancelling', label: '取消中', tone: 'warning', icon: PhSpinnerGap },
  postprocessing: { key: 'imagegen.status.postprocessing', label: '后处理', tone: 'warning', icon: PhSpinnerGap },
  succeeded: { key: 'imagegen.status.succeeded', label: '成功', tone: 'success', icon: PhCheckCircle },
  failed: { key: 'imagegen.status.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  cancelled: { key: 'imagegen.status.cancelled', label: '已取消', tone: 'neutral', icon: PhXCircle }
}

/** 推理灰度路由状态。 */
const ROUTE_STATUS_MAP: Record<string, StatusMeta> = {
  draft: { key: 'routeStatus.draft', label: '草稿', tone: 'neutral', icon: PhCircle },
  canary: { key: 'routeStatus.canary', label: '灰度中', tone: 'warning', icon: PhSpinnerGap },
  production: { key: 'routeStatus.production', label: '全量', tone: 'success', icon: PhCheckCircle },
  rolled_back: { key: 'routeStatus.rolled_back', label: '已回滚', tone: 'danger', icon: PhXCircle }
}

/** 推理实例状态。 */
const INFERENCE_STATUS_MAP: Record<string, StatusMeta> = {
  creating: { key: 'inferenceStatus.creating', label: '创建中', tone: 'neutral', icon: PhClock },
  deploying: { key: 'inferenceStatus.deploying', label: '部署中', tone: 'warning', icon: PhSpinnerGap },
  running: { key: 'inferenceStatus.running', label: '运行中', tone: 'success', icon: PhCheckCircle },
  upgrading: { key: 'inferenceStatus.upgrading', label: '升级中', tone: 'warning', icon: PhSpinnerGap },
  degraded: { key: 'inferenceStatus.degraded', label: '降级', tone: 'warning', icon: PhWarningCircle },
  failed: { key: 'inferenceStatus.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  stopped: { key: 'inferenceStatus.stopped', label: '已停止', tone: 'neutral', icon: PhXCircle },
  cold: { key: 'inferenceStatus.cold', label: '已休眠', tone: 'info', icon: PhMoon }
}

/** 基础镜像拉取/本地状态。 */
const BASE_IMAGE_STATUS_MAP: Record<string, StatusMeta> = {
  registered: { key: 'imageStatus.registered', label: '已注册', tone: 'neutral', icon: PhCircle },
  queued: { key: 'imageStatus.queued', label: '排队中', tone: 'info', icon: PhClock },
  pulling: { key: 'imageStatus.pulling', label: '拉取中', tone: 'warning', icon: PhSpinnerGap },
  mirrored: { key: 'imageStatus.mirrored', label: '已就绪', tone: 'success', icon: PhCheckCircle },
  paused: { key: 'imageStatus.paused', label: '已暂停', tone: 'warning', icon: PhPause },
  failed: { key: 'imageStatus.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  cancelled: { key: 'imageStatus.cancelled', label: '已取消', tone: 'neutral', icon: PhXCircle }
}

/** 镜像扫描状态（结构/安全）。 */
const IMAGE_SCAN_STATUS_MAP: Record<string, StatusMeta> = {
  none: { key: 'imageScan.none', label: '未扫描', tone: 'neutral', icon: PhCircle },
  pending: { key: 'imageScan.pending', label: '待执行', tone: 'info', icon: PhClock },
  running: { key: 'imageScan.running', label: '扫描中', tone: 'warning', icon: PhSpinnerGap },
  succeeded: { key: 'imageScan.succeeded', label: '已完成', tone: 'success', icon: PhCheckCircle },
  failed: { key: 'imageScan.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  scanned: { key: 'imageScan.scanned', label: '通过', tone: 'success', icon: PhCheckCircle },
  flagged: { key: 'imageScan.flagged', label: '风险', tone: 'danger', icon: PhWarningCircle }
}

/** 基模变体资产状态（收尾扫描）。 */
const ASSET_VARIANT_STATUS_MAP: Record<string, StatusMeta> = {
  pulled: { key: 'scan.variantStatus.pulled', label: '已拉取', tone: 'neutral', icon: PhCircle },
  verifying: { key: 'scan.variantStatus.verifying', label: '校验中', tone: 'primary', icon: PhSpinnerGap },
  scanning: { key: 'scan.variantStatus.scanning', label: '扫描中', tone: 'primary', icon: PhSpinnerGap },
  metadata_extracting: { key: 'scan.variantStatus.metadata_extracting', label: '元数据提取', tone: 'primary', icon: PhSpinnerGap },
  compliance_checking: { key: 'scan.variantStatus.compliance_checking', label: '合规检查', tone: 'primary', icon: PhSpinnerGap },
  failed: { key: 'scan.variantStatus.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  ready: { key: 'scan.variantStatus.ready', label: '就绪', tone: 'success', icon: PhCheckCircle },
  warn: { key: 'scan.variantStatus.warn', label: '待确认', tone: 'warning', icon: PhWarningCircle },
  blocked: { key: 'scan.variantStatus.blocked', label: '已阻止', tone: 'danger', icon: PhXCircle },
  quarantined: { key: 'scan.variantStatus.quarantined', label: '已隔离', tone: 'danger', icon: PhWarningCircle },
  abandoned: { key: 'scan.variantStatus.abandoned', label: '已放弃', tone: 'neutral', icon: PhXCircle }
}

/** 收尾扫描任务状态。 */
const ASSET_SCAN_STATUS_MAP: Record<string, StatusMeta> = {
  pending: { key: 'scan.taskStatus.pending', label: '等待中', tone: 'neutral', icon: PhClock },
  running: { key: 'scan.taskStatus.running', label: '分析中', tone: 'primary', icon: PhSpinnerGap },
  succeeded: { key: 'scan.taskStatus.succeeded', label: '成功', tone: 'success', icon: PhCheckCircle },
  failed: { key: 'scan.taskStatus.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  cancelled: { key: 'scan.taskStatus.cancelled', label: '已取消', tone: 'neutral', icon: PhXCircle },
  abandoned: { key: 'scan.taskStatus.abandoned', label: '已放弃', tone: 'neutral', icon: PhXCircle }
}

/** 构建内部阶段（phase）。 */
const BUILD_PHASE_MAP: Record<string, StatusMeta> = {
  validating: { key: 'buildPhase.validating', label: '校验中', tone: 'info', icon: PhMagnifyingGlass },
  planning: { key: 'buildPhase.planning', label: '规划中', tone: 'info', icon: PhTimer },
  building: { key: 'buildPhase.building', label: '构建中', tone: 'primary', icon: PhSpinnerGap },
  pushing: { key: 'buildPhase.pushing', label: '推送中', tone: 'primary', icon: PhSpinnerGap }
}

/** GPU 物理卡状态（含 cold：已卸载但保留可唤醒记录）。 */
const GPU_STATUS_MAP: Record<string, StatusMeta> = {
  active: { key: 'gpu.state.active', label: '使用中', tone: 'primary', icon: PhCircle },
  idle: { key: 'gpu.state.idle', label: '空闲', tone: 'success', icon: PhCheckCircle },
  busy: { key: 'gpu.state.busy', label: '繁忙', tone: 'primary', icon: PhSpinnerGap },
  unloaded: { key: 'gpu.state.unloaded', label: '未加载', tone: 'neutral', icon: PhMinusCircle },
  offline: { key: 'gpu.state.offline', label: '离线', tone: 'danger', icon: PhWarningCircle },
  cold: { key: 'gpu.status.cold', label: '已休眠', tone: 'info', icon: PhMoon }
}

/** 推理引擎（非状态，仅着色标签）。 */
const ENGINE_MAP: Record<string, StatusMeta> = {
  vllm: { key: 'inferenceEngine.vllm', label: 'vLLM', tone: 'info', icon: PhCpu },
  tgi: { key: 'inferenceEngine.tgi', label: 'TGI', tone: 'info', icon: PhCpu },
  ollama: { key: 'inferenceEngine.ollama', label: 'Ollama', tone: 'neutral', icon: PhCpu }
}

/** 评测任务状态。 */
const EVAL_STATUS_MAP: Record<string, StatusMeta> = {
  pending: { key: 'evalStatus.pending', label: '等待中', tone: 'neutral', icon: PhClock },
  running: { key: 'evalStatus.running', label: '评测中', tone: 'warning', icon: PhSpinnerGap },
  succeeded: { key: 'evalStatus.succeeded', label: '成功', tone: 'success', icon: PhCheckCircle },
  failed: { key: 'evalStatus.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  cancelled: { key: 'evalStatus.cancelled', label: '已取消', tone: 'neutral', icon: PhXCircle }
}

/** 金标集状态。 */
const EVAL_SET_STATUS_MAP: Record<string, StatusMeta> = {
  active: { key: 'evalSetStatus.active', label: '启用', tone: 'success', icon: PhCheckCircle },
  archived: { key: 'evalSetStatus.archived', label: '已归档', tone: 'neutral', icon: PhMinusCircle }
}

/** 压缩任务状态。 */
const COMPRESS_STATUS_MAP: Record<string, StatusMeta> = {
  pending: { key: 'compressStatus.pending', label: '等待中', tone: 'neutral', icon: PhClock },
  queued: { key: 'compressStatus.queued', label: '排队中', tone: 'info', icon: PhClock },
  running: { key: 'compressStatus.running', label: '压缩中', tone: 'warning', icon: PhSpinnerGap },
  succeeded: { key: 'compressStatus.succeeded', label: '成功', tone: 'success', icon: PhCheckCircle },
  failed: { key: 'compressStatus.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  cancelled: { key: 'compressStatus.cancelled', label: '已取消', tone: 'neutral', icon: PhXCircle }
}

/** 账号状态（租户/用户）。 */
const ACCOUNT_STATUS_MAP: Record<string, StatusMeta> = {
  active: { key: 'accountStatus.active', label: '已启用', tone: 'success', icon: PhCheckCircle },
  disabled: { key: 'accountStatus.disabled', label: '已停用', tone: 'neutral', icon: PhXCircle }
}

/** 节点状态。 */
const NODE_STATUS_MAP: Record<string, StatusMeta> = {
  online: { key: 'node.status.online', label: '在线', tone: 'success', icon: PhCheckCircle },
  offline: { key: 'node.status.offline', label: '离线', tone: 'neutral', icon: PhXCircle },
  disabled: { key: 'node.status.disabled', label: '已禁用', tone: 'warning', icon: PhPause },
  decommissioning: { key: 'node.status.decommissioning', label: '移除中', tone: 'warning', icon: PhSpinnerGap },
  decommissioned: { key: 'node.status.decommissioned', label: '已移除', tone: 'neutral', icon: PhXCircle }
}

/** 组件状态。 */
const COMPONENT_STATUS_MAP: Record<string, StatusMeta> = {
  pending: { key: 'node.compStatus.pending', label: '待部署', tone: 'neutral', icon: PhClock },
  deploying: { key: 'node.compStatus.deploying', label: '部署中', tone: 'warning', icon: PhSpinnerGap },
  running: { key: 'node.compStatus.running', label: '运行中', tone: 'success', icon: PhCheckCircle },
  stopping: { key: 'node.compStatus.stopping', label: '停止中', tone: 'warning', icon: PhSpinnerGap },
  stopped: { key: 'node.compStatus.stopped', label: '已停止', tone: 'neutral', icon: PhXCircle },
  failed: { key: 'node.compStatus.failed', label: '失败', tone: 'danger', icon: PhWarningCircle },
  upgrading: { key: 'node.compStatus.upgrading', label: '升级中', tone: 'warning', icon: PhSpinnerGap },
  uninstalling: { key: 'node.compStatus.uninstalling', label: '卸载中', tone: 'warning', icon: PhXCircle },
  unknown: { key: 'node.compStatus.unknown', label: '未知', tone: 'neutral', icon: PhQuestion },
  removed: { key: 'node.compStatus.removed', label: '已移除', tone: 'neutral', icon: PhXCircle }
}

const props = withDefaults(
  defineProps<{
    status: string
    type?:
      | 'base-model'
      | 'pull-task'
      | 'dataset'
      | 'training'
      | 'artifact'
      | 'stage'
      | 'inference'
      | 'route'
      | 'imagegen'
      | 'engine'
      | 'eval'
      | 'eval-set'
      | 'image-build'
      | 'compress'
      | 'gpu'
      | 'account'
      | 'node'
      | 'component'
      | 'image-status'
      | 'image-scan'
      | 'build-phase'
      | 'asset-variant'
      | 'asset-scan'
  }>(),
  { type: 'base-model' }
)

const meta = computed<StatusMeta>(() => {
  const maps: Record<string, Record<string, StatusMeta>> = {
    'pull-task': PULL_TASK_STATUS_MAP,
    dataset: DATASET_STATUS_MAP,
    training: TRAINING_STATUS_MAP,
    artifact: ARTIFACT_STATUS_MAP,
    stage: ARTIFACT_STAGE_MAP,
    inference: INFERENCE_STATUS_MAP,
    route: ROUTE_STATUS_MAP,
    imagegen: IMAGEGEN_STATUS_MAP,
    engine: ENGINE_MAP,
    eval: EVAL_STATUS_MAP,
    'eval-set': EVAL_SET_STATUS_MAP,
    compress: COMPRESS_STATUS_MAP,
    gpu: GPU_STATUS_MAP,
    account: ACCOUNT_STATUS_MAP,
    node: NODE_STATUS_MAP,
    component: COMPONENT_STATUS_MAP,
    'base-model': BASE_MODEL_STATUS_MAP,
    'image-build': IMAGE_BUILD_STATUS_MAP,
    'image-status': BASE_IMAGE_STATUS_MAP,
    'image-scan': IMAGE_SCAN_STATUS_MAP,
    'build-phase': BUILD_PHASE_MAP,
    'asset-variant': ASSET_VARIANT_STATUS_MAP,
    'asset-scan': ASSET_SCAN_STATUS_MAP
  }
  const map = maps[props.type] ?? BASE_MODEL_STATUS_MAP
  return (
    map[props.status] ?? {
      key: `status.unknown.${props.status}`,
      label: props.status || '-',
      tone: 'neutral' as Tone,
      icon: PhCircle
    }
  )
})

const label = computed(() => tt(meta.value.key, meta.value.label))

const style = computed(() => ({
  color: `var(--color-${meta.value.tone})`,
  background: `var(--color-${meta.value.tone}-soft)`
}))
</script>

<template>
  <span class="status-tag" :class="{ 'is-running': status === 'running' }" :style="style">
    <component :is="meta.icon" :size="14" weight="fill" class="status-tag__icon" />
    <span>{{ label }}</span>
  </span>
</template>

<style scoped>
.status-tag {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  height: 24px;
  padding: 0 var(--space-2);
  border-radius: var(--radius-sm);
  font-size: var(--fs-small);
  line-height: 1;
  white-space: nowrap;
}
.status-tag__icon {
  flex: none;
}
/* 运行中图标旋转，强化“进行中”语义 */
.is-running .status-tag__icon {
  animation: status-spin 1s linear infinite;
}
@keyframes status-spin {
  to {
    transform: rotate(360deg);
  }
}
@media (prefers-reduced-motion: reduce) {
  .is-running .status-tag__icon {
    animation: none;
  }
}
</style>
