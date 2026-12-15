/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { normalizeNode, toPage, type PageParams, type PageResult, type RawPage, type RawRuntimeNode, type RuntimeNode } from './types'

export type { RuntimeNode, RuntimeNodeType } from './types'

/**
 * 计算节点 API —— node-service（/api/v1/nodes）。
 *
 * 节点由 maas-node-agent 注册；组件状态与日志经管理面中转。
 */

/** 节点环境中的单卡信息。 */
export interface NodeGpu {
  index: number
  vendor: string
  name: string
  driverVersion?: string
  uuid?: string
  memoryTotalBytes?: number
  memoryUsedBytes?: number
  utilPercent?: number
  tempC?: number
  powerW?: number
  rocmVersion?: string
  cudaVersion?: string
  /** 统一内存（iGPU/Jetson，与系统 RAM 共享） */
  unifiedMemory?: boolean
}

/** 节点环境快照。 */
export interface NodeEnv {
  gpus?: NodeGpu[]
  driverVersion?: string
  rocmVersion?: string
  cudaVersion?: string
  /** 昇腾 CANN 版本 */
  cannVersion?: string
  pythonVersion?: string
  os?: string
  kernel?: string
  cpuCores?: number
  cpuModel?: string
  diskTotalBytes?: number
  diskFreeBytes?: number
  memTotalBytes?: number
  memFreeBytes?: number
  dockerVersion?: string
  /** CPU 架构（platform.machine，如 x86_64/aarch64） */
  arch?: string
}

/** 单个镜像制品引用（当前/目标）。 */
export interface AgentArtifactRef {
  image?: string
  version?: string
  digest?: string
}

/** 节点代理更新对比。 */
export interface AgentUpdateInfo {
  updateAvailable: boolean
  /** 更新原因：version/digest/registry_unreachable/no_arch_image/none */
  reason: string
  current?: AgentArtifactRef
  target?: AgentArtifactRef
  /** 节点架构（arm64/amd64） */
  nodeArch?: string
  /** 目标镜像可用平台（linux/amd64 等） */
  targetPlatforms?: string[]
}

/** 节点。 */
export interface Node {
  nodeId: string
  hostname?: string
  ipAddress?: string
  architecture?: string
  status: string
  agentVersion?: string
  agentImage?: string
  agentDigest?: string
  agentUpdatedAt?: string
  updateAvailable?: boolean
  agentUpdate?: AgentUpdateInfo
  vendor?: string
  gpuCount: number
  componentCount: number
  disabled: boolean
  env?: NodeEnv
  lastHeartbeatAt?: string
  registeredAt?: string
}

/** 组件实例。 */
export interface NodeComponent {
  componentId: string
  nodeId: string
  role: string
  /** 控制面是否识别该组件类型（未知角色仍纳管，仅提示）。 */
  roleKnown?: boolean
  name: string
  status: string
  image?: string
  tag?: string
  replicas: number
  ports?: Array<{ name: string; containerPort: number; hostPort?: number | null; protocol?: string }>
  resources?: { cpu?: number; memory?: number; gpuCount?: number }
  env?: Record<string, string>
  containerId?: string
  logLevel?: string
  errorMessage?: string
  deployedAt?: string
  nodeHostname?: string
  nodeArchitecture?: string
  imageRef?: string
  createdAt?: string
  updatedAt?: string
  prevImage?: string
  prevTag?: string
  volumes?: string[]
  restartPolicy?: string
  imageDigest?: string
  imagePlatform?: string
  lastStartedAt?: string
  health?: string
  /** 组件形态：service/job */
  kind?: 'service' | 'job'
  /** 作业对应的训练任务 ID */
  jobId?: string
  /** 是否平台预置组件 */
  builtin?: boolean
  /** 所属节点状态 */
  nodeStatus?: string
  /** 所属节点是否禁用 */
  nodeDisabled?: boolean
  /** 服务端计算的可执行动作 */
  allowedActions?: string[]
  /** 归档时间；非空表示仅保留历史记录 */
  archivedAt?: string
}

/** 部署请求。 */
export interface ComponentDeployBody {
  role: string
  name: string
  image: string
  tag: string
  replicas?: number
  env?: Record<string, string>
  ports?: Array<{ name: string; containerPort: number; hostPort?: number | null; protocol?: string }>
  resources?: { cpu?: number; memory?: number; gpuCount?: number }
  volumes?: string[]
  restartPolicy?: string
  logLevel?: string
}

/** 单个引擎的兼容结论（P1：仅按硬件能力）。 */
export interface EngineCompatibility {
  engine: string
  displayName: string
  /** recommended / compatible / experimental */
  status: string
  supportLevel: string
  reasons: string[]
  notes?: string
}

/** 节点可用引擎响应。 */
export interface NodeEngines {
  vendor: string
  arch: string
  runtime: string
  recommendedEngine?: string | null
  engines: EngineCompatibility[]
}

/** 查询节点可用引擎（推荐/可用/实验）。 */
export async function getNodeEngines(nodeId: string): Promise<NodeEngines> {
  return api.get<NodeEngines>(`/nodes/${nodeId}/engines`)
}

/** 模型适配替代方案（re-plan）。 */
export interface FitAlternative {
  engine: string
  displayName: string
  status: string
  /** 是否需要模型重新格式化（如 safetensors→GGUF） */
  requiresReformat: boolean
}

/** 节点模型适配结果（P2）。 */
export interface NodeFit {
  fits: boolean
  requiredBytes: number
  budgetBytes: number
  /** unified / discrete / cpu */
  memoryKind: string
  contextLength: number
  batch: number
  recommendedEngine?: string | null
  reasons: string[]
  alternatives: FitAlternative[]
}

/** 评估模型在节点上的可行性。 */
export async function getNodeFit(
  nodeId: string,
  params: { modelId: string; contextLength?: number; batch?: number }
): Promise<NodeFit> {
  return api.get<NodeFit>(`/nodes/${nodeId}/fit`, { params })
}

/** 一键接入命令。 */
export interface JoinCommand {
  command: string
  windowsCommand?: string
  host?: string
  registryHost?: string
  installScriptBase?: string
  tokenConfigured?: boolean
  expiresAt?: number
}

export async function listNodes(
  params: { status?: string; keyword?: string; includeDecommissioned?: boolean } = {}
): Promise<Node[]> {
  return (await api.get<Node[]>('/nodes', { params })) ?? []
}

/** 节点分页列表（异步列表）。 */
export async function listNodesPage(
  params: PageParams & { status?: string; includeDecommissioned?: boolean } = {}
): Promise<PageResult<Node>> {
  return toPage(await api.get<RawPage<Node>>('/nodes/page', { params }))
}

/** 移除节点（排空组件 + 墓碑）。 */
export async function decommissionNode(nodeId: string): Promise<Node> {
  return api.post<Node>(`/nodes/${nodeId}/decommission`)
}

/** 触发节点代理自更新。 */
export async function updateNodeAgent(nodeId: string): Promise<void> {
  await api.post<null>(`/nodes/${nodeId}/update-agent`)
}

/** 刷新更新检测（清除缓存实时比对）。 */
export async function checkNodeUpdate(nodeId: string): Promise<AgentUpdateInfo> {
  return api.get<AgentUpdateInfo>(`/nodes/${nodeId}/check-update`)
}

/** 节点生命周期事件。 */
export interface NodeEvent {
  type: string
  detail?: string
  actor?: string
  createdAt?: string
}

/** 查询节点生命周期事件。 */
export async function getNodeEvents(nodeId: string): Promise<NodeEvent[]> {
  return (await api.get<NodeEvent[]>(`/nodes/${nodeId}/events`)) ?? []
}

/** 彻底删除节点（仅已移除）。 */
export async function purgeNode(nodeId: string): Promise<void> {
  await api.post<null>(`/nodes/${nodeId}/purge`)
}

export async function getNode(nodeId: string): Promise<Node> {
  return api.get<Node>(`/nodes/${nodeId}`)
}

export async function renameNode(nodeId: string, name: string): Promise<Node> {
  return api.put<Node>(`/nodes/${nodeId}`, { name })
}

export async function setNodeStatus(nodeId: string, status: string): Promise<Node> {
  return api.put<Node>(`/nodes/${nodeId}/status`, undefined, { params: { status } })
}

export async function deleteNode(nodeId: string): Promise<void> {
  await api.delete<null>(`/nodes/${nodeId}`)
}

export async function getJoinCommand(): Promise<JoinCommand> {
  return api.get<JoinCommand>('/nodes/join-command')
}

// ---------------- 兼容：旧「运行时节点」聚合（仪表盘使用） ----------------

const NODE_ENDPOINTS = [
  '/runtime/nodes',
  '/serving-runtime/nodes',
  '/training-runtime/nodes',
  '/compress-runtime/nodes',
  '/dataset-runtime/nodes'
] as const

/** 查询压缩运行时节点（含 backends）。 */
export async function listCompressRuntimeNodes(): Promise<RuntimeNode[]> {
  const raw = await api.get<RawRuntimeNode[]>('/compress-runtime/nodes')
  return (raw ?? []).map(normalizeNode)
}

/** 聚合查询全部运行时节点（各服务只读接口）。 */
export async function listAllNodes(): Promise<RuntimeNode[]> {
  const results = await Promise.allSettled(
    NODE_ENDPOINTS.map((endpoint) => api.get<RawRuntimeNode[]>(endpoint))
  )
  const nodes: RuntimeNode[] = []
  for (const result of results) {
    if (result.status === 'fulfilled') {
      nodes.push(...(result.value ?? []).map(normalizeNode))
    }
  }
  return nodes
}
