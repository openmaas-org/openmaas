/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 组件角色图标与展示名（canonical + 旧 wire 名）。 */
import type { Component } from 'vue'
import { tt } from '@/utils/i18nText'
import {
  PhArrowsClockwise, PhArrowsIn, PhBrain, PhCloudArrowDown, PhCube, PhDatabase,
  PhFingerprint, PhImage, PhLightning, PhMagnifyingGlass, PhRobot, PhScan,
  PhShieldCheck, PhShieldWarning, PhTreeStructure
} from '@phosphor-icons/vue'

const ICONS: Record<string, Component> = {
  buildkit: PhArrowsIn,
  'image-builder': PhCube,
  'image-scanner': PhShieldCheck,
  'model-server': PhRobot,
  'model-trainer': PhBrain,
  'model-puller': PhCloudArrowDown,
  'model-scanner': PhScan,
  'model-compressor': PhArrowsIn,
  'model-inference-worker': PhLightning,
  'inference-worker': PhLightning,
  'dataset-importer': PhDatabase,
  'dataset-scanner': PhMagnifyingGlass,
  'dataset-transformer': PhArrowsClockwise,
  'dataset-indexer': PhTreeStructure,
  'security-clamd': PhShieldWarning,
  clamd: PhShieldWarning,
  'model-provenance': PhFingerprint,
  provenance: PhFingerprint,
  'imagegen-worker': PhImage,
  scanner: PhShieldCheck
}

const TONES: Record<string, string> = {
  buildkit: 'neutral',
  'image-builder': 'primary',
  'image-scanner': 'info',
  'model-server': 'primary',
  'model-trainer': 'primary',
  'model-puller': 'info',
  'model-scanner': 'info',
  'model-compressor': 'primary',
  'model-inference-worker': 'success',
  'inference-worker': 'success',
  'dataset-importer': 'info',
  'dataset-scanner': 'info',
  'dataset-transformer': 'info',
  'dataset-indexer': 'info',
  'security-clamd': 'warning',
  clamd: 'warning',
  'model-provenance': 'info',
  provenance: 'info',
  'imagegen-worker': 'success',
  scanner: 'info'
}

const LABELS_EN: Record<string, string> = {
  buildkit: 'BuildKit',
  'image-builder': 'Image Builder',
  'image-scanner': 'Image Scanner',
  'model-server': 'Model Server',
  'model-trainer': 'Trainer',
  'model-puller': 'Model Puller',
  'model-scanner': 'Model Scanner',
  'model-compressor': 'Compressor',
  'model-inference-worker': 'Inference Worker',
  'inference-worker': 'Inference Worker',
  'dataset-importer': 'Dataset Importer',
  'dataset-scanner': 'Dataset Scanner',
  'dataset-transformer': 'Dataset Transformer',
  'dataset-indexer': 'Dataset Indexer',
  'security-clamd': 'ClamAV Sandbox',
  clamd: 'ClamAV Sandbox',
  'model-provenance': 'Provenance',
  provenance: 'Provenance',
  'imagegen-worker': 'ImageGen Worker',
  scanner: 'Image Scanner'
}

const ALIAS: Record<string, string> = {
  buildkit: 'buildkit',
  'image-builder': 'builder',
  'image-scanner': 'scanner',
  'model-server': 'server',
  'model-trainer': 'trainer',
  'model-puller': 'puller',
  'model-scanner': 'model-scanner',
  'model-compressor': 'compressor',
  'model-inference-worker': 'worker',
  'inference-worker': 'worker',
  'dataset-importer': 'dataset',
  'dataset-scanner': 'dataset-scanner',
  'dataset-transformer': 'dataset-transformer',
  'dataset-indexer': 'dataset-indexer',
  'security-clamd': 'clamd',
  'model-provenance': 'provenance',
  'imagegen-worker': 'imagegen',
  scanner: 'scanner'
}

const LABELS: Record<string, string> = {
  buildkit: '镜像构建引擎',
  'image-builder': '镜像构建器',
  'image-scanner': '镜像扫描器',
  'model-server': '推理服务',
  'model-trainer': '训练执行',
  'model-puller': '模型拉取',
  'model-scanner': '基模扫描',
  'model-compressor': '模型压缩',
  'model-inference-worker': '推理执行',
  'inference-worker': '推理执行',
  'dataset-importer': '数据导入',
  'dataset-scanner': '数据扫描',
  'dataset-transformer': '数据转换',
  'dataset-indexer': '数据索引',
  'security-clamd': 'ClamAV 沙箱',
  clamd: 'ClamAV 沙箱',
  'model-provenance': '模型溯源',
  provenance: '模型溯源',
  'imagegen-worker': '图像生成执行',
  scanner: '镜像扫描器'
}

/** 角色图标组件。 */
export function roleIcon(role?: string): Component {
  return (role && ICONS[role]) || PhCube
}

/** 角色语义色。 */
export function roleTone(role?: string): string {
  return (role && TONES[role]) || 'neutral'
}

/** 角色展示名（随语言本地化，中文为回退）。 */
export function roleLabel(role?: string): string {
  if (role && LABELS[role]) return tt(`componentRole.${role}`, LABELS[role])
  return role || '—'
}

/** 角色英文名。 */
export function roleLabelEn(role?: string): string {
  return (role && LABELS_EN[role]) || role || ''
}

/** 角色实例名简写。 */
export function roleAlias(role?: string): string {
  return (role && ALIAS[role]) || (role ? role.replace(/[^a-z0-9]/gi, '') : 'comp')
}
