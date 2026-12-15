/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { api } from './client'
import { toPage, type PageResult, type RawPage } from './types'
import { getTenant, getToken } from '@/utils/token'

/** 元境账号级语音偏好。 */
export interface ChatPreferences {
  autoPlayVoiceSelf: boolean
  autoPlayVoicePeer: boolean
  autoReadTextSelf: boolean
  autoReadTextPeer: boolean
  allowDownload: boolean
  ttsVoiceId: string
  ttsSpeed: number
  ttsLanguage: string
  translateTarget?: string
  delegationStyle?: 'CONCISE' | 'PROFESSIONAL' | 'CASUAL'
  delegationPersona?: string
  delegationMaxChars?: number
  nativeLanguage?: string
  secondaryLanguage?: string
  userPersona?: string
  autoTranslate?: boolean
}

/** 读取当前账号语音偏好。 */
export async function getChatPreferences(): Promise<ChatPreferences> {
  return api.get<ChatPreferences>('/chat/preferences')
}

/** 更新当前账号语音偏好。 */
export async function updateChatPreferences(prefs: ChatPreferences): Promise<ChatPreferences> {
  return api.put<ChatPreferences>('/chat/preferences', prefs)
}

/** 内置角色卡。 */
export interface ChatRole {
  participantId: string
  code: string
  name: string
  avatarUrl?: string
  greeting?: string
}

/** 会话。 */
export interface ChatConversation {
  id: string
  kind: 'BOT' | 'HUMAN'
  title: string
  botParticipantId?: string
  botCode?: string
  botName: string
  avatarUrl?: string
  peerParticipantId?: string
  peerName?: string
  viewerUserId: string
  viewerParticipantId?: string
  peerOnline: boolean
  unreadCount: number
  lastMessageSeq: number
  lastReadSeq: number
  peerLastReadSeq: number
  voicePlayedSeq: number
  peerVoicePlayedSeq: number
  lastMessageAt?: string
  msgCount: number
  lastEventSeq: number
  autoTranslate: boolean
  autoSpeak: boolean
  botAvatarUrl?: string
  peerAvatarUrl?: string
  viewerAvatarUrl?: string
  createdAt?: string
}

/** 附件。 */
export interface ChatAttachment {
  id: string
  kind: 'AUDIO_ORIGINAL' | 'TTS_AUDIO' | 'IMAGE'
  segmentIndex: number
  contentType?: string
  bytes?: number
  hasThumbnail?: boolean
}

/** 消息。 */
export interface ChatMessage {
  id: string
  seq: number
  senderParticipantId: string
  role: 'user' | 'assistant' | 'system'
  content: string
  language?: string
  translations?: ChatMessageTranslation[]
  status: 'streaming' | 'completed' | 'failed'
  model?: string
  success?: boolean
  errorMessage?: string
  createdAt?: string
  attachments?: ChatAttachment[]
  imageTaskId?: string
  imageStatus?: 'queued' | 'running' | 'succeeded' | 'failed' | 'cancelled'
  imageProgress?: number
  deliveryStatus?: 'sent' | 'draft' | 'discarded'
  generatedBy?: 'HUMAN' | 'AI'
  approvedBy?: string
  delegationId?: string
  approvalMode?: 'AUTO' | 'MANUAL'
  draftExpiresAt?: string
}

/** 消息译文。 */
export interface ChatMessageTranslation {
  targetLanguage: string
  content: string
  status: 'PENDING' | 'READY' | 'FAILED'
  engine?: string
  errorMessage?: string
}

/** AI 托管授权。 */
export interface ChatDelegation {
  id: string
  status: 'ACTIVE' | 'EXPIRED' | 'REVOKED' | 'EXHAUSTED' | 'FAILED'
  mode: 'AUTO' | 'SUGGEST'
  maxTurns: number
  usedTurns: number
  expiresAt: string
  startedAt?: string
  endedAt?: string
  lastError?: string
  endReason?: string
  startSeq?: string | number
  endSeq?: string | number
  conversationKind?: 'HUMAN' | 'BOT'
  mine: boolean
}

/** 查询当前会话托管。 */
export async function getDelegation(conversationId: string): Promise<ChatDelegation | null> {
  const raw = await api.get<ChatDelegation | null>(
    `/chat/conversations/${conversationId}/delegation`
  )
  return raw == null ? null : { ...raw, id: String(raw.id) }
}

/** 开启 AI 托管。 */
export async function startDelegation(
  conversationId: string,
  durationMinutes: number,
  maxTurns: number
): Promise<ChatDelegation> {
  const raw = await api.post<ChatDelegation>(
    `/chat/conversations/${conversationId}/delegation`,
    { durationMinutes, maxTurns }
  )
  return { ...raw, id: String(raw.id) }
}

/** 查询会话托管历史。 */
export async function getDelegationHistory(
  conversationId: string
): Promise<ChatDelegation[]> {
  const rows = await api.get<ChatDelegation[]>(
    `/chat/conversations/${conversationId}/delegations`
  )
  return rows.map((row) => ({ ...row, id: String(row.id) }))
}

/** 更新会话自动翻译/播报开关。 */
export async function updateLanguageSettings(
  conversationId: string,
  autoTranslate: boolean,
  autoSpeak: boolean
): Promise<ChatConversation> {
  const raw = await api.put<ChatConversation>(
    `/chat/conversations/${conversationId}/language-settings`,
    { autoTranslate, autoSpeak }
  )
  return normalizeConversation(raw)
}

/** 手动翻译消息。 */
export async function translateMessage(
  conversationId: string,
  messageId: string
): Promise<void> {
  await api.post<null>(
    `/chat/conversations/${conversationId}/messages/${messageId}/translation`
  )
}

/** 结束 AI 托管。 */
export async function stopDelegation(conversationId: string): Promise<void> {
  await api.delete<null>(`/chat/conversations/${conversationId}/delegation`)
}

/** 提交 turn 的响应。 */
export interface ChatTurn {
  turnId: string
  userMessageId: string
  assistantMessageId: string
}

/** 提交语音 turn 的响应。 */
export interface VoiceTurn extends ChatTurn {
  transcript: string
  audioAttachmentId: string
}

/** 图片任务 202 响应。 */
export interface ChatImageTask {
  taskId: string
  messageId: string
}

/** SSE 事件信封。 */
export interface ChatEventEnvelope {
  schemaVersion: number
  eventId?: string
  seq?: number
  type: string
  conversationId: string
  turnId?: string
  messageId?: string
  stage?: string
  at: string
  data?: Record<string, unknown>
}


/** 单个能力状态。 */
export interface ChatCapability {
  status: 'available' | 'degraded' | 'unavailable'
  reason: string
  workerCount?: number
  queueDepth?: number
}

/** 能力快照。 */
export interface ChatCapabilities {
  app: string
  phase: string
  enabled: boolean
  demoEnabled: boolean
  llmProvider: string
  asr: ChatCapability
  tts: ChatCapability
  imagegen: ChatCapability
  checkedAt: string
}

/** 角色列表。 */
export async function listRoles(): Promise<ChatRole[]> {
  return api.get<ChatRole[]>('/chat/roles')
}

/** 能力快照。 */
export async function getCapabilities(): Promise<ChatCapabilities> {
  const raw = await api.get<ChatCapabilities>('/chat/capabilities')
  return {
    ...raw,
    asr: normalizeCapability(raw.asr),
    tts: normalizeCapability(raw.tts),
    imagegen: normalizeCapability(raw.imagegen)
  }
}

function normalizeCapability(item: ChatCapability): ChatCapability {
  return { ...item, queueDepth: item.queueDepth == null ? undefined : Number(item.queueDepth) }
}

/** 会话分页。 */
export async function listConversations(page = 1, size = 20): Promise<PageResult<ChatConversation>> {
  const raw = await api.get<RawPage<ChatConversation>>('/chat/conversations', {
    params: { page, size }
  })
  const result = toPage(raw)
  return {
    ...result,
    items: result.items.map((item) => ({
      ...item,
      id: String(item.id),
      lastEventSeq: Number(item.lastEventSeq ?? 0),
      lastMessageSeq: Number(item.lastMessageSeq ?? 0),
      lastReadSeq: Number(item.lastReadSeq ?? 0),
      peerLastReadSeq: Number(item.peerLastReadSeq ?? 0),
      voicePlayedSeq: Number(item.voicePlayedSeq ?? 0),
      peerVoicePlayedSeq: Number(item.peerVoicePlayedSeq ?? 0),
      viewerUserId: String(item.viewerUserId ?? ''),
      viewerParticipantId: item.viewerParticipantId == null ? undefined : String(item.viewerParticipantId)
    }))
  }
}

/** 创建会话。 */
export async function createConversation(body: {
  title?: string
  roleCode: string
}): Promise<ChatConversation> {
  const raw = await api.post<ChatConversation>('/chat/conversations', body)
  return {
    ...raw,
    id: String(raw.id),
    lastEventSeq: Number(raw.lastEventSeq ?? 0),
    lastMessageSeq: Number(raw.lastMessageSeq ?? 0),
    lastReadSeq: Number(raw.lastReadSeq ?? 0),
    peerLastReadSeq: Number(raw.peerLastReadSeq ?? 0),
    voicePlayedSeq: Number(raw.voicePlayedSeq ?? 0),
    peerVoicePlayedSeq: Number(raw.peerVoicePlayedSeq ?? 0),
    viewerUserId: String(raw.viewerUserId ?? ''),
    viewerParticipantId: raw.viewerParticipantId == null ? undefined : String(raw.viewerParticipantId)
  }
}

/** 会话详情。 */
export async function getConversation(id: string): Promise<ChatConversation> {
  const raw = await api.get<ChatConversation>(`/chat/conversations/${id}`)
  return {
    ...raw,
    id: String(raw.id),
    lastEventSeq: Number(raw.lastEventSeq ?? 0),
    lastMessageSeq: Number(raw.lastMessageSeq ?? 0),
    lastReadSeq: Number(raw.lastReadSeq ?? 0),
    peerLastReadSeq: Number(raw.peerLastReadSeq ?? 0),
    voicePlayedSeq: Number(raw.voicePlayedSeq ?? 0),
    peerVoicePlayedSeq: Number(raw.peerVoicePlayedSeq ?? 0),
    viewerUserId: String(raw.viewerUserId ?? ''),
    viewerParticipantId: raw.viewerParticipantId == null ? undefined : String(raw.viewerParticipantId)
  }
}

/** 最近删除的机器人会话。 */
export interface DeletedConversation {
  id: string
  title: string
  msgCount: number
  deletedAt?: string
}

/** 会话消息（升序）。 */
export async function listMessages(
  id: string,
  beforeSeq?: number,
  size = 30
): Promise<ChatMessage[]> {
  const raw = await api.get<ChatMessage[]>(`/chat/conversations/${id}/messages`, {
    params: { beforeSeq, size }
  })
  return (raw ?? []).map((message) => ({
    ...message,
    id: String(message.id),
    seq: Number(message.seq),
    senderParticipantId: String(message.senderParticipantId),
    attachments: (message.attachments ?? []).map((attachment) => ({
      ...attachment,
      id: String(attachment.id),
      segmentIndex: Number(attachment.segmentIndex),
      bytes: attachment.bytes == null ? undefined : Number(attachment.bytes)
    })),
    imageTaskId: message.imageTaskId == null ? undefined : String(message.imageTaskId),
    imageProgress: message.imageProgress == null ? undefined : Number(message.imageProgress),
    approvedBy: message.approvedBy == null ? undefined : String(message.approvedBy),
    delegationId: message.delegationId == null ? undefined : String(message.delegationId)
  }))
}

/** 删除机器人会话（软删除）。 */
export async function deleteConversation(id: string): Promise<void> {
  await api.delete<null>(`/chat/conversations/${id}`)
}

/** 最近删除的机器人会话。 */
export async function listDeletedConversations(): Promise<DeletedConversation[]> {
  const raw = await api.get<DeletedConversation[]>('/chat/conversations/deleted')
  return (raw ?? []).map((item) => ({
    ...item,
    id: String(item.id),
    msgCount: Number(item.msgCount ?? 0)
  }))
}

/** 清理没有用户发言的机器人会话。 */
export async function deleteEmptyConversations(): Promise<{ count: number; ids: string[] }> {
  const raw = await api.delete<{ count: number; ids: string[] }>('/chat/conversations/empty')
  return { count: Number(raw?.count ?? 0), ids: (raw?.ids ?? []).map(String) }
}

/** 恢复软删除的机器人会话。 */
export async function restoreConversation(id: string): Promise<ChatConversation> {
  const raw = await api.post<ChatConversation>(`/chat/conversations/${id}/restore`)
  return normalizeConversation(raw)
}

function normalizeConversation(raw: ChatConversation): ChatConversation {
  return {
    ...raw,
    id: String(raw.id),
    lastEventSeq: Number(raw.lastEventSeq ?? 0),
    lastMessageSeq: Number(raw.lastMessageSeq ?? 0),
    lastReadSeq: Number(raw.lastReadSeq ?? 0),
    peerLastReadSeq: Number(raw.peerLastReadSeq ?? 0),
    voicePlayedSeq: Number(raw.voicePlayedSeq ?? 0),
    peerVoicePlayedSeq: Number(raw.peerVoicePlayedSeq ?? 0),
    viewerUserId: String(raw.viewerUserId ?? ''),
    viewerParticipantId: raw.viewerParticipantId == null
      ? undefined : String(raw.viewerParticipantId)
  }
}

/** 上传我的头像。 */
export async function uploadAvatar(file: File): Promise<{ avatarUrl?: string }> {
  const form = new FormData()
  form.append('file', file)
  return api.post<{ avatarUrl?: string }>('/chat/profile/avatar', form, {
    headers: { 'Content-Type': 'multipart/form-data' }, timeout: 60000
  })
}

/** 设置我的头像 URL。 */
export async function updateAvatarUrl(avatarUrl: string): Promise<{ avatarUrl?: string }> {
  return api.put<{ avatarUrl?: string }>('/chat/profile/avatar-url', { avatarUrl })
}

/** 鉴权读取参与者头像。 */
export async function fetchAvatarBlob(participantId: string): Promise<Blob> {
  const base = import.meta.env.VITE_API_BASE || '/api/v1'
  const response = await fetch(
    `${base}/chat/participants/${encodeURIComponent(participantId)}/avatar`,
    {
      headers: {
        Authorization: `Bearer ${getToken()}`,
        'X-Tenant-Id': getTenant()
      }
    }
  )
  if (!response.ok) throw new Error(`头像加载失败 (${response.status})`)
  return response.blob()
}

/** 提交一轮文本对话。 */
export async function sendTurn(
  id: string,
  content: string,
  clientMsgId: string,
  language = 'zh-CN'
): Promise<ChatTurn> {
  return api.post<ChatTurn>(`/chat/conversations/${id}/turns`,
    { content, clientMsgId, language })
}

/** 重试失败的 assistant 回复；复用原用户消息，不新增用户消息。 */
export async function retryAssistantMessage(
  conversationId: string,
  messageId: string
): Promise<ChatTurn> {
  return api.post<ChatTurn>(
    `/chat/conversations/${conversationId}/messages/${messageId}/retry`
  )
}

/** 提交语音消息。 */
export async function sendVoiceTurn(
  id: string,
  blob: Blob,
  filename: string,
  voiceReply: boolean,
  clientMsgId: string,
  language = 'zh-CN'
): Promise<VoiceTurn> {
  const form = new FormData()
  form.append('file', blob, filename)
  form.append('voiceReply', String(voiceReply))
  form.append('clientMsgId', clientMsgId)
  form.append('language', language)
  return api.post<VoiceTurn>(`/chat/conversations/${id}/voice-turns`, form, {
    headers: { 'Content-Type': 'multipart/form-data' }, timeout: 90000
  })
}

/** 鉴权获取附件 Blob（audio 元素不能带 Authorization 头）。 */
export async function fetchMediaBlob(id: string, thumbnail = false): Promise<Blob> {
  const base = import.meta.env.VITE_API_BASE || '/api/v1'
  const query = thumbnail ? '?thumbnail=true' : ''
  const response = await fetch(`${base}/chat/media/${encodeURIComponent(id)}${query}`, {
    headers: {
      Authorization: `Bearer ${getToken()}`,
      'X-Tenant-Id': getTenant()
    }
  })
  if (!response.ok) {
    throw new Error(`附件加载失败 (${response.status})`)
  }
  return response.blob()
}

/** 请求图片 prompt 建议。 */
export async function suggestImagePrompt(id: string, hint?: string): Promise<string> {
  const result = await api.post<{ prompt: string }>(
    `/chat/conversations/${id}/image-prompt`, { hint }
  )
  return result.prompt
}

/** 创建图片卡片。 */
export async function createChatImage(
  id: string,
  prompt: string,
  negativePrompt?: string
): Promise<ChatImageTask> {
  return api.post<ChatImageTask>(`/chat/conversations/${id}/images`, {
    prompt,
    negativePrompt
  })
}

/** 取消图片任务。 */
export async function cancelChatImage(id: string, taskId: string): Promise<void> {
  await api.post<null>(`/chat/conversations/${id}/images/${taskId}/cancel`)
}

/** AI 代写草稿。 */
export interface ChatDraft {
  id: string
  content: string
  style: 'CONCISE' | 'FORMAL' | 'CASUAL'
  status: string
  expiresAt?: string
}

/** 生成草稿。 */
export async function createDraft(
  conversationId: string,
  intent: string,
  style: 'CONCISE' | 'FORMAL' | 'CASUAL'
): Promise<ChatDraft> {
  const raw = await api.post<ChatDraft>(`/chat/conversations/${conversationId}/drafts`, {
    intent,
    style
  })
  return { ...raw, id: String(raw.id) }
}

/** 更新草稿。 */
export async function updateDraft(
  conversationId: string,
  draftId: string,
  content: string
): Promise<ChatDraft> {
  const raw = await api.put<ChatDraft>(
    `/chat/conversations/${conversationId}/drafts/${draftId}`, { content }
  )
  return { ...raw, id: String(raw.id) }
}

/** 发送草稿。 */
export async function sendDraft(
  conversationId: string,
  draftId: string
): Promise<ChatTurn> {
  return api.post<ChatTurn>(`/chat/conversations/${conversationId}/drafts/${draftId}/send`)
}

/** 丢弃草稿。 */
export async function discardDraft(conversationId: string, draftId: string): Promise<void> {
  await api.post<null>(`/chat/conversations/${conversationId}/drafts/${draftId}/discard`)
}

/** 可聊天用户。 */
export interface ChatUser {
  id: string
  username: string
  displayName: string
}

/** 搜索同租户用户。 */
export async function searchChatUsers(q: string): Promise<ChatUser[]> {
  const rows = await api.get<ChatUser[]>('/chat/users/search', { params: { q } })
  return (rows ?? []).map((user) => ({ ...user, id: String(user.id) }))
}

/** 创建真人会话。 */
export async function createHumanConversation(peerUserId: string): Promise<ChatConversation> {
  const raw = await api.post<ChatConversation>('/chat/conversations/human', { peerUserId })
  return {
    ...raw,
    id: String(raw.id),
    lastEventSeq: Number(raw.lastEventSeq ?? 0),
    lastMessageSeq: Number(raw.lastMessageSeq ?? 0),
    lastReadSeq: Number(raw.lastReadSeq ?? 0),
    peerLastReadSeq: Number(raw.peerLastReadSeq ?? 0),
    voicePlayedSeq: Number(raw.voicePlayedSeq ?? 0),
    peerVoicePlayedSeq: Number(raw.peerVoicePlayedSeq ?? 0),
    viewerUserId: String(raw.viewerUserId ?? ''),
    viewerParticipantId: raw.viewerParticipantId == null ? undefined : String(raw.viewerParticipantId)
  }
}

/** 发送真人消息。 */
export async function sendHumanMessage(
  conversationId: string,
  content: string,
  clientMsgId: string
): Promise<ChatMessage> {
  const raw = await api.post<ChatMessage>(`/chat/conversations/${conversationId}/messages`, {
    content,
    clientMsgId
  })
  return {
    ...raw,
    id: String(raw.id),
    seq: Number(raw.seq),
    senderParticipantId: String(raw.senderParticipantId)
  }
}

/** 发送真人图片。 */
export async function sendHumanImage(
  conversationId: string,
  file: File,
  caption: string
): Promise<ChatMessage> {
  const form = new FormData()
  form.append('file', file)
  if (caption) form.append('caption', caption)
  const raw = await api.post<ChatMessage>(
    `/chat/conversations/${conversationId}/image-messages`, form, {
      headers: { 'Content-Type': 'multipart/form-data' }, timeout: 60000
    }
  )
  return {
    ...raw,
    id: String(raw.id),
    seq: Number(raw.seq),
    senderParticipantId: String(raw.senderParticipantId),
    attachments: (raw.attachments ?? []).map((attachment) => ({
      ...attachment,
      id: String(attachment.id),
      bytes: attachment.bytes == null ? undefined : Number(attachment.bytes)
    }))
  }
}

/** 发送真人语音（服务端自动 ASR）。 */
export async function sendHumanVoice(
  conversationId: string,
  blob: Blob,
  filename: string,
  language = 'zh-CN'
): Promise<ChatMessage> {
  const form = new FormData()
  form.append('file', blob, filename)
  form.append('language', language)
  const raw = await api.post<ChatMessage>(
    `/chat/conversations/${conversationId}/voice-messages`, form, {
      headers: { 'Content-Type': 'multipart/form-data' }, timeout: 90000
    }
  )
  return {
    ...raw,
    id: String(raw.id),
    seq: Number(raw.seq),
    senderParticipantId: String(raw.senderParticipantId),
    attachments: (raw.attachments ?? []).map((attachment) => ({
      ...attachment,
      id: String(attachment.id),
      bytes: attachment.bytes == null ? undefined : Number(attachment.bytes)
    }))
  }
}

/** 朗读消息；服务端持久化当前用户私有 TTS 音频。 */
export async function readMessageTts(
  conversationId: string,
  messageId: string,
  text: string,
  voiceId: string,
  speed: number
): Promise<ChatAttachment[]> {
  const raw = await api.post<ChatAttachment[]>(
    `/chat/conversations/${conversationId}/messages/${messageId}/tts`,
    { text, voiceId, speed },
    { timeout: 180000 }
  )
  return (raw ?? []).map((attachment) => ({
    ...attachment,
    id: String(attachment.id),
    bytes: attachment.bytes == null ? undefined : Number(attachment.bytes)
  }))
}

/** TTS 分段 SSE 事件。 */
export interface TtsSegment extends ChatAttachment {
  index: number
  total: number
}

/** 流式朗读消息：按段返回私有 TTS 附件。 */
export async function streamMessageTts(
  conversationId: string,
  messageId: string,
  text: string,
  voiceId: string,
  speed: number,
  handlers: {
    onSegment: (segment: TtsSegment) => void
    onSegmentFailed?: (index: number, message: string) => void
    onCompleted?: () => void
  },
  signal: AbortSignal
): Promise<void> {
  const base = import.meta.env.VITE_API_BASE || '/api/v1'
  const response = await fetch(
    `${base}/chat/conversations/${encodeURIComponent(conversationId)}/messages/${encodeURIComponent(messageId)}/tts/stream`,
    {
      method: 'POST',
      headers: {
        Accept: 'text/event-stream',
        'Content-Type': 'application/json',
        Authorization: `Bearer ${getToken()}`,
        'X-Tenant-Id': getTenant()
      },
      body: JSON.stringify({ text, voiceId, speed }),
      signal
    }
  )
  if (!response.ok) throw new Error(`朗读连接失败 (${response.status})`)
  const reader = response.body?.getReader()
  if (!reader) return
  const decoder = new TextDecoder()
  let buffer = ''
  for (;;) {
    const { done, value } = await reader.read()
    if (done) return
    buffer += decoder.decode(value, { stream: true })
    const frames = buffer.split(/\r?\n\r?\n/)
    buffer = frames.pop() ?? ''
    for (const frame of frames) {
      const event = frame.split(/\r?\n/).find((line) => line.startsWith('event:'))?.slice(6).trim()
      const dataLine = frame.split(/\r?\n/).filter((line) => line.startsWith('data:'))
        .map((line) => line.slice(5).trim()).join('\n')
      if (!event || !dataLine) continue
      const data = JSON.parse(dataLine) as Record<string, unknown>
      if (event === 'segment') {
        const attachment: TtsSegment = {
          id: String(data.attachmentId),
          kind: String(data.kind) as ChatAttachment['kind'],
          segmentIndex: Number(data.segmentIndex ?? data.index ?? 0),
          contentType: data.contentType == null ? undefined : String(data.contentType),
          bytes: data.bytes == null ? undefined : Number(data.bytes),
          hasThumbnail: false,
          index: Number(data.index ?? 0),
          total: Number(data.total ?? 1)
        }
        handlers.onSegment(attachment)
      } else if (event === 'segment-failed') {
        handlers.onSegmentFailed?.(Number(data.index ?? 0), String(data.message ?? '朗读失败'))
      } else if (event === 'completed') {
        handlers.onCompleted?.()
      } else if (event === 'failed') {
        throw new Error(String(data.message ?? '朗读失败'))
      }
    }
  }
}

/** 标记已读。 */
export async function markConversationRead(conversationId: string, lastSeq: number): Promise<void> {
  await api.post<null>(`/chat/conversations/${conversationId}/read`, { lastSeq })
}

/** 标记语音已播放。 */
export async function markVoicePlayed(conversationId: string, lastSeq: number): Promise<void> {
  await api.post<null>(`/chat/conversations/${conversationId}/voice-played`, { lastSeq })
}

/** SSE 事件回调。 */
export interface ChatEventHandlers {
  onEvent: (event: ChatEventEnvelope) => void
  onOpen?: () => void
  onError?: (error: Error) => void
}

/**
 * 订阅会话 SSE；断线后按 lastEventId 重连。
 *
 * 说明：浏览器 EventSource 不能带鉴权头，因此使用 fetch + ReadableStream。
 */
export async function streamChatEvents(
  id: string,
  initialLastEventId: number,
  handlers: ChatEventHandlers,
  signal: AbortSignal
): Promise<void> {
  let lastEventId = initialLastEventId
  let backoff = 1000
  while (!signal.aborted) {
    try {
      await connect(id, lastEventId, (event) => {
        if (typeof event.seq === 'number') {
          lastEventId = Math.max(lastEventId, event.seq)
        }
        handlers.onEvent(event)
      }, handlers.onOpen, signal)
      backoff = 1000
    } catch (error) {
      if (signal.aborted) return
      handlers.onError?.(error as Error)
    }
    if (signal.aborted) return
    const jitter = 0.8 + Math.random() * 0.4
    await delay(Math.round(backoff * jitter), signal)
    backoff = Math.min(backoff * 2, 15000)
  }
}

async function connect(
  id: string,
  lastEventId: number,
  onEvent: (event: ChatEventEnvelope) => void,
  onOpen: (() => void) | undefined,
  signal: AbortSignal
): Promise<void> {
  const base = import.meta.env.VITE_API_BASE || '/api/v1'
  const headers: Record<string, string> = {
    Accept: 'text/event-stream',
    Authorization: `Bearer ${getToken()}`,
    'X-Tenant-Id': getTenant()
  }
  if (lastEventId >= 0) {
    headers['Last-Event-ID'] = String(lastEventId)
  }
  const response = await fetch(
    `${base}/chat/conversations/${encodeURIComponent(id)}/events`,
    { headers, signal }
  )
  if (!response.ok) {
    throw new Error(`SSE 连接失败 (${response.status})`)
  }
  onOpen?.()
  const reader = response.body?.getReader()
  if (!reader) return
  const decoder = new TextDecoder()
  let buffer = ''
  for (;;) {
    const { done, value } = await reader.read()
    if (done) return
    buffer += decoder.decode(value, { stream: true })
    const frames = buffer.split('\n\n')
    buffer = frames.pop() ?? ''
    for (const frame of frames) {
      const event = parseFrame(frame)
      if (event) onEvent(event)
    }
  }
}

function parseFrame(frame: string): ChatEventEnvelope | null {
  let data = ''
  for (const line of frame.split(/\r?\n/)) {
    if (line.startsWith('data:')) {
      data += line.slice(5).trim()
    }
  }
  if (!data) return null
  try {
    return JSON.parse(data) as ChatEventEnvelope
  } catch {
    return null
  }
}

function delay(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve) => {
    const timer = window.setTimeout(resolve, ms)
    signal.addEventListener('abort', () => {
      window.clearTimeout(timer)
      resolve()
    }, { once: true })
  })
}

/** external LLM 数据出境策略。 */
export interface ChatLlmPolicy {
  externalEnabled: boolean
  egressAckedAt?: string
  ackedBy?: string
}

/** external LLM 配置。 */
export interface ChatModelProfile {
  id: string
  name: string
  provider: string
  baseUrl: string
  model: string
  hasApiKey: boolean
  temperature?: number
  maxTokens?: number
  isDefault: boolean
  updatedAt?: string
}

/** 角色模型选择。 */
export interface ChatRoleModel {
  participantId: string
  code: string
  name: string
  provider: 'PLATFORM' | 'TENANT_DEFAULT' | 'EXTERNAL'
  modelProfileId?: string
  modelProfileName?: string
  systemPrompt?: string
  maxReplyChars?: number
  allowTables?: boolean
  roleSpec?: string
  languagePolicy?: string
}

/** 连通性测试。 */
export interface ChatLlmTestResult {
  ok: boolean
  latencyMs: number
  message: string
}

/** LLM 配置审计。 */
export interface ChatLlmAudit {
  id: string
  actor?: string
  action: string
  detailJson?: string
  createdAt?: string
}

/** 读取数据出境策略。 */
export async function getLlmPolicy(): Promise<ChatLlmPolicy> {
  return api.get<ChatLlmPolicy>('/chat/model-profiles/policy')
}

/** 确认/关闭数据出境。 */
export async function ackLlmPolicy(enabled: boolean): Promise<ChatLlmPolicy> {
  return api.post<ChatLlmPolicy>(`/chat/model-profiles/policy/ack?enabled=${enabled}`)
}

/** external 配置列表。 */
export async function listModelProfiles(): Promise<ChatModelProfile[]> {
  const rows = await api.get<ChatModelProfile[]>('/chat/model-profiles')
  return (rows ?? []).map((row) => ({ ...row, id: String(row.id) }))
}

/** 创建 external 配置。 */
export async function createModelProfile(body: {
  name: string
  baseUrl: string
  model: string
  apiKey?: string
  temperature?: number
  maxTokens?: number
}): Promise<ChatModelProfile> {
  const raw = await api.post<ChatModelProfile>('/chat/model-profiles', body)
  return { ...raw, id: String(raw.id) }
}

/** 更新 external 配置。 */
export async function updateModelProfile(id: string, body: {
  name: string
  baseUrl: string
  model: string
  apiKey?: string
  temperature?: number
  maxTokens?: number
}): Promise<ChatModelProfile> {
  const raw = await api.put<ChatModelProfile>(`/chat/model-profiles/${id}`, body)
  return { ...raw, id: String(raw.id) }
}

/** 删除 external 配置。 */
export async function deleteModelProfile(id: string): Promise<void> {
  await api.delete<null>(`/chat/model-profiles/${id}`)
}

/** 设为默认。 */
export async function setDefaultModelProfile(id: string): Promise<void> {
  await api.post<null>(`/chat/model-profiles/${id}/default`)
}

/** 测试连通性。 */
export async function testModelProfile(id: string): Promise<ChatLlmTestResult> {
  return api.post<ChatLlmTestResult>(`/chat/model-profiles/${id}/test`)
}

/** 角色模型列表。 */
export async function listRoleModels(): Promise<ChatRoleModel[]> {
  const rows = await api.get<ChatRoleModel[]>('/chat/model-profiles/roles')
  return (rows ?? []).map((row) => ({
    ...row,
    participantId: String(row.participantId),
    modelProfileId: row.modelProfileId == null ? undefined : String(row.modelProfileId)
  }))
}

/** 更新角色人设。 */
export async function updateRolePersona(
  participantId: string,
  systemPrompt: string,
  maxReplyChars: number,
  allowTables: boolean,
  roleSpec?: string,
  languagePolicy?: string
): Promise<void> {
  await api.put<null>(`/chat/agent-profiles/${participantId}/persona`, {
    systemPrompt, maxReplyChars, allowTables, roleSpec, languagePolicy
  })
}

/** 设置角色模型。 */
export async function selectRoleModel(
  participantId: string,
  provider: 'PLATFORM' | 'TENANT_DEFAULT' | 'EXTERNAL',
  modelProfileId?: string
): Promise<void> {
  await api.put<null>(`/chat/agent-profiles/${participantId}/model`, {
    provider,
    modelProfileId
  })
}

/** allowlist。 */
export async function listAllowlist(): Promise<string[]> {
  return api.get<string[]>('/chat/external-allowlist')
}

/** 增加 allowlist。 */
export async function addAllowlist(host: string): Promise<void> {
  await api.post<null>('/chat/external-allowlist', { host })
}

/** 删除 allowlist。 */
export async function removeAllowlist(host: string): Promise<void> {
  await api.delete<null>('/chat/external-allowlist', { params: { host } })
}

/** LLM 审计。 */
export async function listLlmAudit(limit = 50): Promise<ChatLlmAudit[]> {
  const rows = await api.get<ChatLlmAudit[]>('/chat/model-profiles/audit', { params: { limit } })
  return (rows ?? []).map((row) => ({ ...row, id: String(row.id) }))
}
