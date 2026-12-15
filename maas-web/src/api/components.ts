/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { toPage, type RawPage } from './types'
import type { ComponentDeployBody, NodeComponent } from './nodes'

/**
 * 运行时组件 API —— node-service（/api/v1/components 与 /api/v1/nodes/{id}/components）。
 */

/** 组件日志。 */
export interface ComponentLog {
  lines: string[]
  total?: number
}

/** 某节点的组件列表。 */
export async function listNodeComponents(nodeId: string): Promise<NodeComponent[]> {
  return (await api.get<NodeComponent[]>(`/nodes/${nodeId}/components`)) ?? []
}

/** 组件总览（跨节点）。 */
export async function listComponents(): Promise<NodeComponent[]> {
  return (await api.get<NodeComponent[]>('/components')) ?? []
}

/** 组件分页列表（异步列表）。 */
export interface ComponentPageParams {
  page?: number
  size?: number
  keyword?: string
  role?: string
  nodeId?: string
  status?: string
  kind?: 'service' | 'job'
  archived?: 'active' | 'archived' | 'all'
  includeRemoved?: boolean
}

export async function listComponentsPage(
  params: ComponentPageParams = {}
): Promise<import('./types').PageResult<NodeComponent>> {
  return toPage(await api.get<RawPage<NodeComponent>>('/components/page', { params }))
}

/** 组件角色目录项（来自 components.yaml）。 */
export interface ComponentRole {
  role: string
  nameZh?: string
  nameEn?: string
  alias?: string
  description?: string
  required?: boolean
  deprecatedAliases?: string[]
  groupCode?: string
  groupNameZh?: string
  groupNameEn?: string
  groupOrder?: number
  order?: number
}

/** 全量组件角色目录。 */
export async function listComponentRoles(): Promise<ComponentRole[]> {
  return (await api.get<ComponentRole[]>('/components/roles')) ?? []
}

/** 组件角色全局聚合项。 */
export interface ComponentRoleSummary {
  role: string
  nameZh?: string
  nameEn?: string
  description?: string
  total: number
  running: number
  stopped: number
  failed: number
  unknown: number
}

/** 全局角色聚合（服务/作业分开）。 */
export async function listComponentRoleSummary(
  params: Omit<ComponentPageParams, 'page' | 'size'> = {}
): Promise<ComponentRoleSummary[]> {
  return (await api.get<ComponentRoleSummary[]>('/components/role-summary', { params })) ?? []
}

/** 清理失败组件预览。 */
export interface CleanupPreview {
  total: number
  online: number
  offline: number
}

export async function previewComponentCleanup(): Promise<CleanupPreview> {
  return api.get<CleanupPreview>('/components/cleanup/preview')
}

/** 部署组件（wait=true 等待至终态）。 */
/** 彻底删除组件（僵尸清理；预置组件会被后端拒绝）。 */
export async function removeComponent(componentId: string): Promise<void> {
  await api.delete(`/components/${componentId}`)
}

export async function deployComponent(nodeId: string, body: ComponentDeployBody, wait = false): Promise<NodeComponent> {
  return api.post<NodeComponent>(`/nodes/${nodeId}/components?wait=${wait}`, body)
}

/** 组件镜像目录项。 */
export interface ComponentCatalogItem {
  role: string
  nameZh?: string
  nameEn?: string
  alias?: string
  repository: string
  defaultTag?: string
  versions: string[]
  description?: string
}

/** 组件镜像目录（角色 + 本地仓全路径 + 可用版本）。 */
export async function listComponentImageCatalog(): Promise<ComponentCatalogItem[]> {
  return (await api.get<ComponentCatalogItem[]>('/components/image-catalog')) ?? []
}

/** 组件操作：start/stop/restart/uninstall。 */
export async function componentAction(componentId: string, action: string): Promise<NodeComponent> {
  return api.post<NodeComponent>(`/components/${componentId}/${action}`)
}

/** 组件重试（自愈）：按已落库规格重建容器（不存在则重建、存在则替换）。 */
export async function retryComponent(componentId: string): Promise<NodeComponent> {
  return api.post<NodeComponent>(`/components/${componentId}/retry`)
}

/** 节点侧容器诊断实况。 */
export interface ComponentContainerDiagnose {
  exists?: boolean
  status?: string
  running?: boolean
  exitCode?: number
  oomKilled?: boolean
  error?: string | null
  health?: string | null
  restartCount?: number
  startedAt?: string
  finishedAt?: string
  image?: string
  imageId?: string
  privileged?: boolean
  entrypoint?: string[]
  cmd?: string[]
  binds?: string[]
  logs?: string[]
}

/** 组件诊断结果（DB 元数据 + 节点侧容器实况）。 */
export interface ComponentDiagnose {
  componentId: string
  nodeId?: string
  role?: string
  name?: string
  status?: string
  image?: string
  tag?: string
  containerId?: string
  privileged?: boolean
  errorMessage?: string | null
  volumes?: string[]
  container?: ComponentContainerDiagnose
  containerError?: string
}

/** 组件诊断：停止态/退出容器同样可取（返回状态、退出码、OOM、挂载与日志尾部）。 */
export async function diagnoseComponent(componentId: string, tail = 120): Promise<ComponentDiagnose> {
  return api.get<ComponentDiagnose>(`/components/${componentId}/diagnose`, { params: { tail } })
}

/** 升级组件。 */
export async function upgradeComponent(
  componentId: string,
  body: { image: string; tag: string }
): Promise<NodeComponent> {
  return api.post<NodeComponent>(`/components/${componentId}/upgrade`, body)
}

/** 组件日志（tail 或检索）。 */
export async function getComponentLogs(
  componentId: string,
  params: { tail?: number; keyword?: string; level?: string; page?: number; size?: number } = {}
): Promise<ComponentLog> {
  const raw = await api.get<ComponentLog>(`/components/${componentId}/logs`, { params })
  return { lines: raw?.lines ?? [], total: raw?.total }
}

/** 组件角色预设。 */
export interface ComponentPreset {
  role: string
  image: string
  tag: string
  env?: Record<string, string>
  volumes?: string[]
  resources?: { cpu?: number; memoryMib?: number; gpuCount?: number }
}

/** 组件角色预设。 */
export async function listComponentPresets(): Promise<ComponentPreset[]> {
  return (await api.get<ComponentPreset[]>('/components/presets')) ?? []
}

/** 清理失败组件（卸载并标记）。 */
export async function cleanupComponents(): Promise<number> {
  return api.post<number>('/components/cleanup')
}

/** 回收某节点失效组件容器。 */
export async function pruneNodeComponents(nodeId: string): Promise<void> {
  await api.post(`/nodes/${nodeId}/components/prune`)
}

/** 按组件 ID 回收失效容器（后端解析节点）。 */
export async function pruneComponents(componentIds: string[]): Promise<ComponentBatchResult[]> {
  return (await api.post<ComponentBatchResult[]>('/components/prune', { componentIds })) ?? []
}

/** 批量删除组件记录（作业/僵尸清理）。 */
export async function batchRemoveComponents(componentIds: string[]): Promise<ComponentBatchResult[]> {
  return (await api.post<ComponentBatchResult[]>('/components/batch-remove', { componentIds })) ?? []
}

/** 组件事件。 */
export interface ComponentEvent {
  type: string
  detail?: string
  actor?: string
  reason?: string
  createdAt: string
}

/** 组件详情（含事件时间线）。 */
export interface ComponentDetail {
  component: NodeComponent
  events: ComponentEvent[]
}

/** 组件详情。 */
export async function getComponent(componentId: string): Promise<ComponentDetail> {
  return api.get<ComponentDetail>(`/components/${componentId}`)
}

/** 组件事件时间线。 */
export async function listComponentEvents(componentId: string): Promise<ComponentEvent[]> {
  return (await api.get<ComponentEvent[]>(`/components/${componentId}/events`)) ?? []
}

/** 批量操作结果。 */
export interface ComponentBatchResult {
  componentId: string
  success: boolean
  status?: string
  message?: string
}

/** 组件批量操作。 */
export async function batchComponents(action: string, componentIds: string[]): Promise<ComponentBatchResult[]> {
  return (await api.post<ComponentBatchResult[]>('/components/batch', { action, componentIds })) ?? []
}

/** 组件实时指标。 */
export interface ComponentMetrics {
  cpuPercent: number
  memUsedBytes: number
  memLimitBytes: number
  memPercent: number
}

/** 镜像预览。 */
export interface ImagePreview {
  image: string
  digest?: string
  platforms: string[]
  reachable: boolean
}

/** 组件实时指标。 */
export async function getComponentMetrics(componentId: string): Promise<ComponentMetrics> {
  return api.get<ComponentMetrics>(`/components/${componentId}/metrics`)
}

/** 升级前镜像预览。 */
export async function previewComponentImage(image: string, tag?: string): Promise<ImagePreview> {
  return api.get<ImagePreview>('/components/image-preview', { params: { image, tag } })
}

/** 回滚到上一版本。 */
export async function rollbackComponent(componentId: string): Promise<NodeComponent> {
  return api.post<NodeComponent>(`/components/${componentId}/rollback`)
}

/** 容器实例检视。 */
export interface ContainerInspect {
  status?: string
  containerId?: string
  imageDigest?: string
  imagePlatform?: string
  startedAt?: string
  restartPolicy?: string
  health?: string
}

/** 容器实例检视（按需）。 */
export async function inspectComponent(componentId: string): Promise<ContainerInspect> {
  return api.get<ContainerInspect>(`/components/${componentId}/inspect`)
}

/** 容器命令执行结果。 */
export interface ExecResult {
  command: string
  stdout: string
  stderr: string
  exitCode: number
}

/** 容器命令执行（一次性）。 */
export async function execComponent(componentId: string, command: string, timeoutSeconds = 15): Promise<ExecResult> {
  return api.post<ExecResult>(`/components/${componentId}/exec`, { command, timeoutSeconds })
}

/** 组件配置在线编辑请求体。 */
export interface ComponentConfigBody {
  env?: Record<string, string | null>
  resources?: { cpu?: number | null; memory?: number | null; gpuCount?: number | null }
  logLevel?: string
}

/** 在线编辑组件配置（重建容器生效）。 */
export async function updateComponentConfig(componentId: string, body: ComponentConfigBody): Promise<NodeComponent> {
  return api.put<NodeComponent>(`/components/${componentId}/config`, body)
}

/** 组件镜像可用版本（升级/降级选择）。 */
export interface ComponentImageVersions {
  image: string
  current: string
  versions: string[]
}

/** 组件当前镜像的可用版本。 */
export async function getComponentImageVersions(componentId: string): Promise<ComponentImageVersions> {
  return api.get<ComponentImageVersions>(`/components/${componentId}/image-versions`)
}
