<!--
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0
-->

<script setup lang="ts">
/** 元境对话 M0.0：会话列表 + 文本流式 + 历史恢复。 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { PhArrowDown, PhCheck, PhClockCounterClockwise, PhCopy, PhDotsThree, PhGear, PhMicrophone, PhPaperPlaneTilt, PhPlus, PhRobot, PhUserPlus } from '@phosphor-icons/vue'
import ChatAvatar from '@/components/chat/ChatAvatar.vue'
import ChatImage from '@/components/chat/ChatImage.vue'
import ChatMarkdown from '@/components/chat/ChatMarkdown.vue'
import MarkdownToolbar, { type MarkdownAction } from '@/components/chat/MarkdownToolbar.vue'
import ReadAloudButton from '@/components/chat/ReadAloudButton.vue'
import VoicePlayer from '@/components/chat/VoicePlayer.vue'
import VoiceRecorder from '@/components/chat/VoiceRecorder.vue'
import { canManage } from '@/utils/authRole'
import { markdownToPlain } from '@/utils/textFormat'
import { tt } from '@/utils/i18nText'
import { useReadAloud } from '@/composables/useReadAloud'
import { submitSpeechAsr, waitSpeechJob } from '@/api/speech'
import {
  cancelChatImage,
  createChatImage,
  createConversation,
  createDraft,
  deleteConversation,
  deleteEmptyConversations,
  restoreConversation,
  createHumanConversation,
  discardDraft,
  getCapabilities,
  getChatPreferences,
  getDelegation,
  getDelegationHistory,
  listConversations,
  listDeletedConversations,
  listMessages,
  listRoles,
  markConversationRead,
  markVoicePlayed,
  startDelegation,
  stopDelegation,
  searchChatUsers,
  sendDraft,
  sendHumanImage,
  sendHumanMessage,
  sendHumanVoice,
  sendTurn,
  sendVoiceTurn,
  suggestImagePrompt,
  updateDraft,
  updateChatPreferences,
  updateLanguageSettings,
  translateMessage,
  retryAssistantMessage,
  uploadAvatar,
  updateAvatarUrl,
  streamChatEvents,
  type ChatCapabilities,
  type ChatConversation,
  type ChatEventEnvelope,
  type ChatDelegation,
  type ChatMessage,
  type ChatMessageTranslation,
  type ChatPreferences,
  type ChatRole,
  type ChatUser,
  type DeletedConversation,
  type TtsSegment
} from '@/api/chat'

const roles = ref<ChatRole[]>([])
const capabilities = ref<ChatCapabilities | null>(null)
const conversations = ref<ChatConversation[]>([])
const activeId = ref<string | null>(null)
const activeConversation = ref<ChatConversation | null>(null)
const messages = ref<ChatMessage[]>([])
const input = ref('')
const mode = ref<'text' | 'voice'>('text')
const voiceReply = ref(true)
const voiceUploading = ref(false)
const autoPlayMessageId = ref<string | null>(null)
const imagePromptOpen = ref(false)
const imagePrompt = ref('')
const imageHint = ref('')
const imageLoading = ref(false)
const imageSubmitting = ref(false)
const draftPanelOpen = ref(false)
const draftIntent = ref('')
const draftStyle = ref<'CONCISE' | 'FORMAL' | 'CASUAL'>('CONCISE')
const draftLoading = ref(false)
const draftEditingId = ref<string | null>(null)
const draftEditContent = ref('')
const selectedRole = ref('finance')
const convMenuId = ref<string | null>(null)
const emptyCleanupOpen = ref(false)
const deletedOpen = ref(false)
const deletedItems = ref<DeletedConversation[]>([])
const deletedLoading = ref(false)
const undoDelete = ref<{ ids: string[]; label: string } | null>(null)
let undoDeleteTimer: number | null = null
const humanPanelOpen = ref(false)
const userQuery = ref('')
const userResults = ref<ChatUser[]>([])
const userSearching = ref(false)
const imageUploading = ref(false)
const imageInput = ref<HTMLInputElement | null>(null)
const composerInput = ref<HTMLTextAreaElement | null>(null)
const previewMode = ref(false)
const rawMessageId = ref<string | null>(null)
const copiedMessageId = ref<string | null>(null)
const copiedTranslationKey = ref<string | null>(null)
const expandedTranslations = ref<Set<string>>(new Set())
const dictationOpen = ref(false)
const dictating = ref(false)
const speechSettingsOpen = ref(false)
const speechVoice = ref('zf_001')
const speechSpeed = ref(1)
const autoPlayVoiceSelf = ref(false)
const autoPlayVoicePeer = ref(true)
const autoReadTextSelf = ref(false)
const autoReadTextPeer = ref(false)
const allowVoiceDownload = ref(false)
const autoTranslate = ref(true)
const autoSpeak = ref(false)
const accountAutoTranslate = ref(true)
const messageLanguage = ref<'auto' | 'zh-CN' | 'en-US' | 'ja-JP'>('auto')
const nativeLanguage = ref('zh-CN')
const secondaryLanguage = ref('en-US')
const userPersona = ref('')
const avatarEpoch = ref(0)
const avatarUploading = ref(false)
const avatarUrlInput = ref('')
const avatarInput = ref<HTMLInputElement | null>(null)
const delegationStyle = ref<'CONCISE' | 'PROFESSIONAL' | 'CASUAL'>('CONCISE')
const delegationPersona = ref('')
const delegationMaxChars = ref(80)
const delegation = ref<ChatDelegation | null>(null)
const delegationHistory = ref<ChatDelegation[]>([])
const delegationHistoryOpen = ref(false)
const delegationOpen = ref(false)
const delegationDuration = ref(30)
const delegationMaxTurns = ref(5)
const delegationBusy = ref(false)
const delegationNotice = ref('')
let delegationTimer: number | null = null
const voiceQueue = ref<string[]>([])
const activeAutoVoiceId = ref<string | null>(null)
const pendingAutoRead = ref<Array<{ text: string; voiceId: string; speed: number }>>([])
const CHAT_SIDE_WIDTH_KEY = 'maas.chat.sideWidth'
const sideWidth = ref(clampSideWidth(Number(localStorage.getItem(CHAT_SIDE_WIDTH_KEY)) || 320))
const resizingSide = ref(false)
let stopResizeCleanup: (() => void) | null = null
const ttsStreaming = ref<string[]>([])
const playbackPaused = ref(false)
const manualPlaybackId = ref<string | null>(null)
const suspendedAutoId = ref<string | null>(null)
const voicePlayers = new Map<string, { play: () => void; pause: () => void; stop: () => void }>()
let advanceTimer: number | null = null
const stickToBottom = ref(true)
const newMessages = ref(false)
let copyTimer: ReturnType<typeof setTimeout> | null = null
let pendingImageCaption = ''
let voiceBaselineReady = false
const autoHandled = new Set<string>()
const loading = ref(false)
const busy = ref(false)
const remoteBusy = ref(false)
const queued = ref<{ content: string; clientMsgId: string } | null>(null)
const errorText = ref('')
const turnErrorText = ref('')
const autoReader = useReadAloud((message) => { errorText.value = message })
const autoReaderActive = computed(() => autoReader.state.value !== 'idle')
type ConnectionState = 'connecting' | 'online' | 'reconnecting' | 'offline'
const connectionState = ref<ConnectionState>('connecting')
const connectionNotice = ref('')
const turnRetry = ref<{ messageId: string; attempt: number; maxAttempts: number } | null>(null)
let connectionNoticeTimer: number | null = null
const listEl = ref<HTMLElement | null>(null)

let streamController: AbortController | null = null
let capabilityTimer: ReturnType<typeof setInterval> | null = null
let channel: BroadcastChannel | null = null
const tabId = newClientMsgId()
const manage = canManage()

const canSend = computed(() => !queued.value && input.value.trim().length > 0 && !!activeId.value)
const imageAvailable = computed(() => capabilities.value?.imagegen.status === 'available'
  || capabilities.value?.imagegen.status === 'degraded')
const ttsAvailable = computed(() => capabilities.value?.tts.status === 'available'
  || capabilities.value?.tts.status === 'degraded')
const asrAvailable = computed(() => capabilities.value?.asr.status === 'available'
  || capabilities.value?.asr.status === 'degraded')
const isHuman = computed(() => activeConversation.value?.kind === 'HUMAN')
const connectionLabel = computed(() => {
  if (connectionNotice.value) return connectionNotice.value
  if (connectionState.value === 'online') return tt('chat.connection.online', '实时连接')
  if (connectionState.value === 'offline') return tt('chat.connection.offline', '网络已断开')
  if (connectionState.value === 'reconnecting') return tt('chat.connection.reconnecting', '重连中…')
  return tt('chat.connection.connecting', '连接中…')
})

/** 限制侧栏宽度，保证角色名称和会话列表都有空间。 */
function clampSideWidth(value: number): number {
  return Math.min(420, Math.max(240, Math.round(value)))
}

/** 开始拖动侧栏分隔线。 */
function startSideResize(event: PointerEvent): void {
  event.preventDefault()
  stopSideResize()
  resizingSide.value = true
  const startX = event.clientX
  const startWidth = sideWidth.value
  const move = (moveEvent: PointerEvent): void => {
    sideWidth.value = clampSideWidth(startWidth + moveEvent.clientX - startX)
  }
  const stop = (): void => {
    resizingSide.value = false
    localStorage.setItem(CHAT_SIDE_WIDTH_KEY, String(sideWidth.value))
    stopSideResize()
  }
  window.addEventListener('pointermove', move)
  window.addEventListener('pointerup', stop, { once: true })
  stopResizeCleanup = () => {
    window.removeEventListener('pointermove', move)
    window.removeEventListener('pointerup', stop)
    stopResizeCleanup = null
  }
}

/** 清理侧栏拖动监听。 */
function stopSideResize(): void {
  stopResizeCleanup?.()
  resizingSide.value = false
}

/** 键盘调整侧栏宽度。 */
function onSideResizeKey(event: KeyboardEvent): void {
  if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return
  event.preventDefault()
  sideWidth.value = clampSideWidth(sideWidth.value + (event.key === 'ArrowRight' ? 16 : -16))
  localStorage.setItem(CHAT_SIDE_WIDTH_KEY, String(sideWidth.value))
}

onMounted(async () => {
  await Promise.all([loadRoles(), loadConversations(), loadCapabilities(), loadPreferences()])
  capabilityTimer = setInterval(() => { void loadCapabilities() }, 30000)
  document.addEventListener('visibilitychange', onVisibilityChange)
  document.addEventListener('click', closeConversationMenu)
  window.addEventListener('online', onNetworkOnline)
  window.addEventListener('offline', onNetworkOffline)
})

onBeforeUnmount(() => {
  stopStream()
  closeChannel()
  if (capabilityTimer) clearInterval(capabilityTimer)
  if (copyTimer) clearTimeout(copyTimer)
  if (advanceTimer) clearTimeout(advanceTimer)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  if (delegationTimer) clearTimeout(delegationTimer)
  if (connectionNoticeTimer) clearTimeout(connectionNoticeTimer)
  if (undoDeleteTimer) clearTimeout(undoDeleteTimer)
  window.removeEventListener('online', onNetworkOnline)
  window.removeEventListener('offline', onNetworkOffline)
  stopSideResize()
  autoReader.stop()
})

async function loadRoles(): Promise<void> {
  try {
    roles.value = await listRoles()
    if (!roles.value.some((role) => role.code === selectedRole.value) && roles.value[0]) {
      selectedRole.value = roles.value[0].code
    }
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function loadCapabilities(): Promise<void> {
  try {
    capabilities.value = await getCapabilities()
  } catch {
    // 能力探测失败不阻塞文本对话
  }
}

async function loadConversations(): Promise<void> {
  try {
    const page = await listConversations(1, 50)
    conversations.value = page.items
    if (!activeId.value && conversations.value[0]) {
      await selectConversation(conversations.value[0])
    }
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function selectConversation(conversation: ChatConversation): Promise<void> {
  closeConversationMenu()
  stopStream()
  closeChannel()
  activeId.value = conversation.id
  activeConversation.value = conversation
  messages.value = []
  input.value = ''
  previewMode.value = false
  rawMessageId.value = null
  copiedMessageId.value = null
  copiedTranslationKey.value = null
  expandedTranslations.value = new Set()
  dictationOpen.value = false
  dictating.value = false
  speechSettingsOpen.value = false
  voiceQueue.value = []
  activeAutoVoiceId.value = null
  manualPlaybackId.value = null
  suspendedAutoId.value = null
  playbackPaused.value = false
  ttsStreaming.value = []
  if (advanceTimer) clearTimeout(advanceTimer)
  pendingAutoRead.value = []
  autoHandled.clear()
  autoTranslate.value = conversation.autoTranslate !== false
  autoSpeak.value = !!conversation.autoSpeak
  delegation.value = null
  delegationHistory.value = []
  delegationHistoryOpen.value = false
  delegationOpen.value = false
  delegationNotice.value = ''
  voiceBaselineReady = false
  autoReader.stop()
  stickToBottom.value = true
  newMessages.value = false
  queued.value = null
  remoteBusy.value = false
  autoPlayMessageId.value = null
  voiceUploading.value = false
  imagePromptOpen.value = false
  imagePrompt.value = ''
  imageHint.value = ''
  draftPanelOpen.value = false
  draftIntent.value = ''
  draftEditingId.value = null
  draftEditContent.value = ''
  errorText.value = ''
  turnErrorText.value = ''
  turnRetry.value = null
  clearConnectionNotice()
  busy.value = false
  loading.value = true
  setupChannel(conversation.id)
  try {
    messages.value = await listMessages(conversation.id, undefined, 50)
    voiceBaselineReady = true
    await Promise.all([loadDelegation(), loadDelegationHistory()])
    await scrollBottom(true)
    startStream(conversation)
    await markRead(conversation)
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    loading.value = false
  }
}

function startStream(conversation: ChatConversation, reconnecting = false): void {
  streamController?.abort()
  streamController = new AbortController()
  connectionState.value = reconnecting ? 'reconnecting'
    : navigator.onLine ? 'connecting' : 'offline'
  const lastSeq = Number(conversation.lastEventSeq ?? 0)
  void streamChatEvents(conversation.id, lastSeq, {
    onOpen: () => {
      const reconnected = connectionState.value === 'reconnecting'
        || connectionState.value === 'offline'
      connectionState.value = 'online'
      if (reconnected) {
        showConnectionNotice(tt('chat.notice.connectionRestored', '连接已恢复'))
        void refreshMessages()
        void loadDelegationHistory()
      }
    },
    onEvent: (event) => {
      connectionState.value = 'online'
      handleEvent(event)
    },
    onError: () => {
      connectionState.value = navigator.onLine ? 'reconnecting' : 'offline'
      clearConnectionNotice()
    }
  }, streamController.signal)
}

function stopStream(): void {
  streamController?.abort()
  streamController = null
  connectionState.value = 'connecting'
  turnRetry.value = null
  clearConnectionNotice()
}

function showConnectionNotice(message: string): void {
  connectionNotice.value = message
  if (connectionNoticeTimer) clearTimeout(connectionNoticeTimer)
  connectionNoticeTimer = window.setTimeout(() => {
    connectionNotice.value = ''
    connectionNoticeTimer = null
  }, 5000)
}

function clearConnectionNotice(): void {
  connectionNotice.value = ''
  if (connectionNoticeTimer) {
    clearTimeout(connectionNoticeTimer)
    connectionNoticeTimer = null
  }
}

function onNetworkOnline(): void {
  if (!activeConversation.value || connectionState.value === 'online') return
  showConnectionNotice(tt('chat.notice.connectionRestored', '连接已恢复'))
  startStream(activeConversation.value, true)
}

function onNetworkOffline(): void {
  connectionState.value = 'offline'
  clearConnectionNotice()
}

function handleEvent(event: ChatEventEnvelope): void {
  if (event.conversationId !== activeId.value) return
  if (typeof event.seq === 'number' && activeConversation.value) {
    activeConversation.value.lastEventSeq = Math.max(activeConversation.value.lastEventSeq, event.seq)
    const item = conversations.value.find((c) => c.id === activeId.value)
    if (item) item.lastEventSeq = activeConversation.value.lastEventSeq
  }
  const data = (event.data ?? {}) as Record<string, unknown>
  if (event.type === 'turn.accepted') {
    turnRetry.value = null
    turnErrorText.value = ''
    busy.value = true
    return
  }
  if (event.type === 'stage.changed') {
    busy.value = data.status === 'running'
    return
  }
  if (event.type === 'message.reset') {
    const messageId = String(event.messageId ?? data.messageId ?? '')
    const target = messages.value.find((message) => message.id === messageId)
    if (target) {
      target.content = ''
      target.status = 'streaming'
      target.errorMessage = undefined
    }
    return
  }
  if (event.type === 'turn.retrying') {
    turnRetry.value = {
      messageId: String(event.messageId ?? data.messageId ?? ''),
      attempt: Number(data.attempt ?? 1),
      maxAttempts: Number(data.maxAttempts ?? 3)
    }
    busy.value = true
    return
  }
  if (event.type === 'message.delta') {
    if (turnRetry.value) {
      turnRetry.value = null
      showConnectionNotice(tt('chat.notice.resumeGenerate', '已恢复，继续生成'))
    }
    const messageId = String(event.messageId ?? data.messageId ?? '')
    if (!messageId) return
    const target = messages.value.find((message) => message.id === messageId)
    if (target) {
      target.content += String(data.delta ?? '')
    } else {
      messages.value.push({
        id: messageId,
        seq: Number(data.offset ?? 0),
        senderParticipantId: activeConversation.value?.botParticipantId ?? '',
        role: 'assistant',
        content: String(data.delta ?? ''),
        status: 'streaming'
      })
    }
    busy.value = true
    void scrollBottom()
    return
  }
  if (event.type === 'message.translation') {
    void refreshMessages()
    return
  }
  if (event.type === 'message.completed') {
    turnRetry.value = null
    const messageId = String(event.messageId ?? data.messageId ?? '')
    const target = messages.value.find((message) => message.id === messageId)
    if (target) {
      target.status = 'completed'
      handleIncomingMessage(target)
    } else {
      void refreshMessages()
    }
    return
  }
  if (event.type.startsWith('delegation.')) {
    handleDelegationEvent(event.type, data)
    return
  }
  if (event.type === 'voice.played') {
    if (activeConversation.value && String(data.userId) !== activeConversation.value.viewerUserId) {
      activeConversation.value.peerVoicePlayedSeq = Math.max(
        activeConversation.value.peerVoicePlayedSeq,
        Number(data.lastSeq ?? 0)
      )
    }
    return
  }
  if (event.type === 'read.updated') {
    if (activeConversation.value && String(data.userId) !== activeConversation.value.viewerUserId) {
      activeConversation.value.peerLastReadSeq = Number(data.lastReadSeq ?? 0)
      const item = conversations.value.find((c) => c.id === activeId.value)
      if (item) item.peerLastReadSeq = activeConversation.value.peerLastReadSeq
    }
    return
  }
  if (event.type === 'media.progress' && data.kind === 'image') {
    const messageId = String(event.messageId ?? '')
    const target = messages.value.find((message) => message.id === messageId)
    if (target) {
      target.imageStatus = data.status === 'queued' ? 'queued' : 'running'
      target.imageProgress = Number(data.progress ?? 0)
    }
    return
  }
  if (event.type === 'media.completed' && data.kind === 'image') {
    void refreshMessages()
    return
  }
  if (event.type === 'media.failed' && data.kind === 'image') {
    const messageId = String(event.messageId ?? '')
    const target = messages.value.find((message) => message.id === messageId)
    if (target) {
      target.imageStatus = 'failed'
      target.errorMessage = String(data.message ?? tt('chat.error.imageGenFailed', '图片生成失败'))
      target.status = 'failed'
    }
    return
  }
  if (event.type === 'media.cancelled' && data.kind === 'image') {
    void refreshMessages()
    return
  }
  if (event.type === 'turn.warning') {
    errorText.value = String(data.message ?? tt('chat.error.langOffPolicy', 'AI 回复语言偏离设定'))
    return
  }
  if (event.type === 'turn.completed') {
    turnErrorText.value = ''
    if (turnRetry.value) {
      turnRetry.value = null
      showConnectionNotice(tt('chat.notice.resumeGenerate', '已恢复，继续生成'))
    }
    finishBusy()
    void refreshMessages()
    return
  }
  if (event.type === 'turn.partial') {
    finishBusy()
    errorText.value = tt('chat.error.voiceKeepText', '文字已保留，语音生成失败；可稍后重试')
    void refreshMessages()
    return
  }
  if (event.type === 'turn.failed') {
    turnRetry.value = null
    finishBusy()
    const messageId = String(event.messageId ?? '')
    const friendly = friendlyTurnError(String(data.message ?? tt('chat.error.chatFailed', '对话生成失败')))
    const target = messages.value.find((message) => message.id === messageId)
    if (target) {
      target.status = 'failed'
      target.success = false
      target.errorMessage = friendly
    }
    turnErrorText.value = friendly
    void refreshMessages()
  }
}

async function refreshMessages(): Promise<void> {
  if (!activeId.value) return
  const oldIds = new Set(messages.value.map((message) => message.id))
  const oldAttachments = new Map(messages.value.map((message) => [
    message.id, new Set((message.attachments ?? []).map((attachment) => attachment.id))
  ]))
  try {
    messages.value = await listMessages(activeId.value, undefined, 50)
    if (turnRetry.value) {
      const retryMessage = messages.value.find((message) => message.id === turnRetry.value?.messageId)
      if (retryMessage && retryMessage.status !== 'streaming') {
        turnRetry.value = null
        if (retryMessage.status === 'completed') {
          showConnectionNotice(tt('chat.notice.resumeGenerate', '已恢复，继续生成'))
        } else if (retryMessage.status === 'failed' && retryMessage.errorMessage) {
          turnErrorText.value = retryMessage.errorMessage
        }
      }
    }
    if (voiceBaselineReady) {
      handleNewMessages(oldIds)
      for (const message of messages.value) {
        const known = oldAttachments.get(message.id)
        if (!known) continue
        const addedAudio = audioIds(message).some((id) => !known.has(id))
        if (addedAudio && autoVoiceEnabled(message)
          && manualPlaybackId.value !== message.id) enqueueAutoVoice(message)
      }
    } else {
      voiceBaselineReady = true
    }
    if (activeConversation.value) {
      activeConversation.value.msgCount = messages.value.length
      activeConversation.value.lastMessageSeq = messages.value.reduce(
        (max, message) => Math.max(max, message.seq || 0), activeConversation.value.lastMessageSeq
      )
      const item = conversations.value.find((c) => c.id === activeId.value)
      if (item) {
        item.msgCount = messages.value.length
        item.lastMessageSeq = activeConversation.value.lastMessageSeq
      }
      await markRead(activeConversation.value)
    }
    await scrollBottom()
  } catch {
    // 保留当前已渲染内容
  }
}

function closeConversationMenu(): void {
  convMenuId.value = null
}

function toggleConversationMenu(conversation: ChatConversation, event: MouseEvent): void {
  event.stopPropagation()
  convMenuId.value = convMenuId.value === conversation.id ? null : conversation.id
}

function removeConversations(ids: string[]): void {
  const idSet = new Set(ids)
  const activeIndex = activeId.value
    ? conversations.value.findIndex((item) => item.id === activeId.value) : -1
  conversations.value = conversations.value.filter((item) => !idSet.has(item.id))
  if (activeId.value && idSet.has(activeId.value)) {
    stopStream()
    closeChannel()
    activeId.value = null
    activeConversation.value = null
    messages.value = []
    busy.value = false
    const next = conversations.value[Math.min(Math.max(activeIndex, 0),
      conversations.value.length - 1)]
    if (next) void selectConversation(next)
  }
}

function showUndoDelete(ids: string[], label: string): void {
  undoDelete.value = { ids, label: tt('chat.undo.deleteLabel', '{label}，120 秒内可撤销', { label }) }
  if (undoDeleteTimer) clearTimeout(undoDeleteTimer)
  undoDeleteTimer = window.setTimeout(() => {
    undoDelete.value = null
    undoDeleteTimer = null
  }, 120000)
}

async function openDeletedConversations(): Promise<void> {
  emptyCleanupOpen.value = false
  deletedOpen.value = !deletedOpen.value
  if (!deletedOpen.value) return
  deletedLoading.value = true
  try {
    deletedItems.value = await listDeletedConversations()
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    deletedLoading.value = false
  }
}

async function restoreDeletedConversation(item: DeletedConversation): Promise<void> {
  try {
    await restoreConversation(item.id)
    deletedItems.value = deletedItems.value.filter((row) => row.id !== item.id)
    await loadConversations()
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function deleteOneConversation(conversation: ChatConversation): Promise<void> {
  closeConversationMenu()
  try {
    await deleteConversation(conversation.id)
    removeConversations([conversation.id])
    showUndoDelete([conversation.id], tt('chat.notice.conversationDeleted', '会话已删除'))
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function cleanupEmptyConversations(): Promise<void> {
  emptyCleanupOpen.value = false
  deletedOpen.value = false
  try {
    const result = await deleteEmptyConversations()
    if (!result.count) {
      errorText.value = tt('chat.error.noEmptyConversations', '没有可清理的空会话')
      return
    }
    removeConversations(result.ids)
    showUndoDelete(result.ids, tt('chat.notice.emptied', '已清理 {count} 个空会话', { count: result.count }))
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function undoDeleteConversations(): Promise<void> {
  const current = undoDelete.value
  if (!current) return
  undoDelete.value = null
  if (undoDeleteTimer) {
    clearTimeout(undoDeleteTimer)
    undoDeleteTimer = null
  }
  try {
    for (const id of current.ids) {
      await restoreConversation(id)
    }
    await loadConversations()
    if (deletedOpen.value) deletedItems.value = await listDeletedConversations()
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function newConversation(): Promise<void> {
  if (!selectedRole.value) return
  loading.value = true
  errorText.value = ''
  try {
    const conversation = await createConversation({ roleCode: selectedRole.value })
    conversations.value = [conversation, ...conversations.value]
    await selectConversation(conversation)
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    loading.value = false
  }
}

async function send(): Promise<void> {
  if (!canSend.value || !activeId.value || !activeConversation.value) return
  const content = input.value.trim()
  input.value = ''
  previewMode.value = false
  const clientMsgId = newClientMsgId()
  if (isHuman.value) {
    const localId = `local-${clientMsgId}`
    messages.value.push({
      id: localId,
      seq: nextLocalSeq(),
      senderParticipantId: activeConversation.value.viewerParticipantId
        ?? activeConversation.value.viewerUserId,
      role: 'user',
      content,
      status: 'completed',
      success: true,
      deliveryStatus: 'sent',
      generatedBy: 'HUMAN'
    })
    await scrollBottom(true)
    try {
      const saved = await sendHumanMessage(activeId.value, content, clientMsgId)
      const local = messages.value.find((message) => message.id === localId)
      if (local) local.id = String(saved.id)
      await refreshMessages()
    } catch (error) {
      messages.value = messages.value.filter((message) => message.id !== localId)
      errorText.value = messageOf(error)
    }
    return
  }
  if (busy.value || remoteBusy.value) {
    queued.value = { content, clientMsgId }
    errorText.value = tt('chat.error.queuedOne', '已排队一条，当前回复结束后自动发送')
    return
  }
  await submitMessage(content, clientMsgId)
}

async function submitMessage(content: string, clientMsgId: string): Promise<void> {
  if (!activeId.value || !activeConversation.value) return
  const localId = `local-${clientMsgId}`
  messages.value.push({
    id: localId,
    seq: nextLocalSeq(),
    senderParticipantId: activeConversation.value.viewerParticipantId
      ?? activeConversation.value.botParticipantId ?? '',
    role: 'user',
    content,
    status: 'completed',
    success: true
  })
  busy.value = true
  errorText.value = ''
  broadcast('busy')
  await scrollBottom(true)
  try {
    const turn = await sendTurn(activeId.value, content, clientMsgId, messageLanguage.value)
    const userMessage = messages.value.find((message) => message.id === localId)
    if (userMessage) userMessage.id = String(turn.userMessageId)
    messages.value.push({
      id: String(turn.assistantMessageId),
      seq: nextLocalSeq(),
      senderParticipantId: activeConversation.value.botParticipantId ?? '',
      role: 'assistant',
      content: '',
      status: 'streaming'
    })
    await scrollBottom(true)
  } catch (error) {
    busy.value = false
    errorText.value = messageOf(error)
    messages.value = messages.value.filter((message) => message.id !== localId)
    broadcast('idle')
    flushQueue()
  }
}

async function retryAssistant(message: ChatMessage): Promise<void> {
  if (busy.value || remoteBusy.value || !activeId.value) return
  busy.value = true
  errorText.value = ''
  broadcast('busy')
  try {
    await retryAssistantMessage(activeId.value, message.id)
    await refreshMessages()
  } catch (error) {
    busy.value = false
    errorText.value = messageOf(error)
    broadcast('idle')
  }
}

function finishBusy(): void {
  busy.value = false
  broadcast('idle')
  window.setTimeout(flushQueue, 120)
}

function flushQueue(): void {
  if (!queued.value || busy.value || remoteBusy.value || !activeId.value) return
  const next = queued.value
  queued.value = null
  void submitMessage(next.content, next.clientMsgId)
}

function setupChannel(conversationId: string): void {
  if (typeof BroadcastChannel === 'undefined') return
  channel = new BroadcastChannel(`maas-chat-${conversationId}`)
  channel.onmessage = (event: MessageEvent) => {
    const payload = event.data as { type?: string; tabId?: string }
    if (!payload || payload.tabId === tabId) return
    if (payload.type === 'busy') {
      remoteBusy.value = true
    } else if (payload.type === 'idle') {
      remoteBusy.value = false
      flushQueue()
    }
  }
}

function closeChannel(): void {
  if (channel) {
    broadcast('idle')
    channel.close()
    channel = null
  }
}

function broadcast(type: 'busy' | 'idle'): void {
  channel?.postMessage({ type, tabId })
}

async function openImagePanel(): Promise<void> {
  if (!activeId.value || !imageAvailable.value) return
  imagePromptOpen.value = true
  imagePrompt.value = ''
  imageHint.value = ''
  errorText.value = ''
  imageLoading.value = true
  try {
    imagePrompt.value = await suggestImagePrompt(activeId.value)
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    imageLoading.value = false
  }
}

async function refreshImagePrompt(): Promise<void> {
  if (!activeId.value) return
  imageLoading.value = true
  errorText.value = ''
  try {
    imagePrompt.value = await suggestImagePrompt(activeId.value, imageHint.value)
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    imageLoading.value = false
  }
}

async function submitImage(): Promise<void> {
  if (!activeId.value || !imagePrompt.value.trim() || imageSubmitting.value) return
  imageSubmitting.value = true
  errorText.value = ''
  try {
    await createChatImage(activeId.value, imagePrompt.value.trim())
    imagePromptOpen.value = false
    await refreshMessages()
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    imageSubmitting.value = false
  }
}

async function cancelImage(message: ChatMessage): Promise<void> {
  if (!activeId.value || !message.imageTaskId) return
  try {
    await cancelChatImage(activeId.value, message.imageTaskId)
    await refreshMessages()
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

function regenerateImage(message: ChatMessage): void {
  imagePrompt.value = message.content
  imageHint.value = ''
  imagePromptOpen.value = true
  errorText.value = ''
}

function isImageMessage(message: ChatMessage): boolean {
  return !!message.imageTaskId || (message.attachments ?? []).some((item) => item.kind === 'IMAGE')
}

function imageAttachment(message: ChatMessage): string | undefined {
  return (message.attachments ?? []).find((item) => item.kind === 'IMAGE')?.id
}

async function generateDraft(): Promise<void> {
  if (!activeId.value || !draftIntent.value.trim()) return
  draftLoading.value = true
  errorText.value = ''
  try {
    await createDraft(activeId.value, draftIntent.value.trim(), draftStyle.value)
    draftPanelOpen.value = false
    draftIntent.value = ''
    await refreshMessages()
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    draftLoading.value = false
  }
}

function startEditDraft(message: ChatMessage): void {
  draftEditingId.value = message.id
  draftEditContent.value = message.content
}

async function saveDraft(message: ChatMessage): Promise<void> {
  if (!activeId.value || !draftEditContent.value.trim()) return
  try {
    await updateDraft(activeId.value, message.id, draftEditContent.value.trim())
    draftEditingId.value = null
    draftEditContent.value = ''
    await refreshMessages()
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function sendDraftMessage(message: ChatMessage): Promise<void> {
  if (!activeId.value || busy.value || remoteBusy.value) {
    errorText.value = tt('chat.error.replyingDraft', '当前回复中，请稍后再发送草稿')
    return
  }
  busy.value = true
  errorText.value = ''
  broadcast('busy')
  try {
    await sendDraft(activeId.value, message.id)
    draftEditingId.value = null
    await refreshMessages()
  } catch (error) {
    busy.value = false
    errorText.value = messageOf(error)
    broadcast('idle')
  }
}

async function discardDraftMessage(message: ChatMessage): Promise<void> {
  if (!activeId.value) return
  try {
    await discardDraft(activeId.value, message.id)
    draftEditingId.value = null
    await refreshMessages()
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

function pickImage(): void {
  pendingImageCaption = input.value.trim()
  imageInput.value?.click()
}

async function onImageSelected(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || !activeId.value || !isHuman.value) return
  if (file.size > 10 * 1024 * 1024) {
    errorText.value = tt('chat.error.imageTooLarge', '图片不能超过 10MB')
    return
  }
  if (!['image/jpeg', 'image/png'].includes(file.type)) {
    errorText.value = tt('chat.error.imageType', '仅支持 JPEG/PNG 图片')
    return
  }
  imageUploading.value = true
  errorText.value = ''
  try {
    await sendHumanImage(activeId.value, file, pendingImageCaption)
    input.value = ''
    pendingImageCaption = ''
    await refreshMessages()
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    imageUploading.value = false
  }
}

async function searchUsers(): Promise<void> {
  userSearching.value = true
  errorText.value = ''
  try {
    userResults.value = await searchChatUsers(userQuery.value.trim())
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    userSearching.value = false
  }
}

async function startHumanConversation(user: ChatUser): Promise<void> {
  try {
    const conversation = await createHumanConversation(user.id)
    const exists = conversations.value.find((item) => item.id === conversation.id)
    if (!exists) conversations.value = [conversation, ...conversations.value]
    humanPanelOpen.value = false
    userQuery.value = ''
    userResults.value = []
    await selectConversation(conversation)
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function markRead(conversation: ChatConversation): Promise<void> {
  if (conversation.lastMessageSeq <= conversation.lastReadSeq) return
  try {
    await markConversationRead(conversation.id, conversation.lastMessageSeq)
    conversation.lastReadSeq = conversation.lastMessageSeq
    conversation.unreadCount = 0
    const item = conversations.value.find((c) => c.id === conversation.id)
    if (item) {
      item.lastReadSeq = conversation.lastReadSeq
      item.unreadCount = 0
    }
  } catch {
    // 已读回执失败不阻塞聊天
  }
}

function isMine(message: ChatMessage): boolean {
  if (activeConversation.value?.viewerParticipantId) {
    return message.senderParticipantId === activeConversation.value.viewerParticipantId
  }
  if (isHuman.value && activeConversation.value) {
    return message.senderParticipantId !== activeConversation.value.peerParticipantId
  }
  return message.role === 'user'
}

async function onVoiceRecorded(payload: { blob: Blob; filename: string; duration: number }): Promise<void> {
  if (!activeId.value || !activeConversation.value) return
  if (busy.value || remoteBusy.value) {
    errorText.value = tt('chat.error.replyingVoice', '当前回复中，请稍后再录语音')
    return
  }
  const human = isHuman.value
  const clientMsgId = newClientMsgId()
  busy.value = true
  voiceUploading.value = true
  errorText.value = ''
  broadcast('busy')
  try {
    if (human) {
      await sendHumanVoice(activeId.value, payload.blob, payload.filename, voiceLanguage())
      await refreshMessages()
      busy.value = false
      broadcast('idle')
    } else {
      const turn = await sendVoiceTurn(activeId.value, payload.blob, payload.filename,
        voiceReply.value, clientMsgId, voiceLanguage())
      autoPlayMessageId.value = voiceReply.value ? String(turn.assistantMessageId) : null
      await refreshMessages()
    }
  } catch (error) {
    errorText.value = messageOf(error)
    busy.value = false
    broadcast('idle')
    flushQueue()
  } finally {
    voiceUploading.value = false
  }
}

function voiceLanguage(): string {
  return messageLanguage.value
}

function canRead(message: ChatMessage): boolean {
  return !!message.content && message.status === 'completed' && ttsAvailable.value
    && !!voiceFor(message)
    && (ttsStreaming.value.includes(message.id) || audioIds(message).length === 0)
}

async function loadPreferences(): Promise<void> {
  try {
    applyPreferences(await getChatPreferences())
  } catch {
    // 偏好读取失败时使用默认值，不阻塞聊天
  }
}

function applyPreferences(prefs: ChatPreferences): void {
  speechVoice.value = prefs.ttsVoiceId || 'zf_001'
  speechSpeed.value = Number(prefs.ttsSpeed ?? 1)
  autoPlayVoiceSelf.value = !!prefs.autoPlayVoiceSelf
  autoPlayVoicePeer.value = prefs.autoPlayVoicePeer !== false
  autoReadTextSelf.value = !!prefs.autoReadTextSelf
  autoReadTextPeer.value = !!prefs.autoReadTextPeer
  allowVoiceDownload.value = !!prefs.allowDownload
  delegationStyle.value = prefs.delegationStyle ?? 'CONCISE'
  delegationPersona.value = prefs.delegationPersona ?? ''
  delegationMaxChars.value = Number(prefs.delegationMaxChars ?? 80)
  accountAutoTranslate.value = prefs.autoTranslate !== false
  nativeLanguage.value = prefs.nativeLanguage ?? 'zh-CN'
  secondaryLanguage.value = prefs.secondaryLanguage ?? 'en-US'
  userPersona.value = prefs.userPersona ?? ''
  messageLanguage.value = 'auto'
  avatarUrlInput.value = ''
}

function roleAvatar(code?: string): string | undefined {
  if (code === 'legal') return '/avatars/luzheng.svg'
  if (code === 'finance') return '/avatars/jinheng.svg'
  if (code === 'english') return '/avatars/amy.svg'
  if (code === 'tourist') return '/avatars/anna.svg'
  if (code === 'tourist-fr') return '/avatars/sophie.svg'
  if (code === 'singer-ru') return '/avatars/popova.svg'
  if (code === 'merchant-pt') return '/avatars/kaka.svg'
  if (code === 'expert-ar') return '/avatars/hassan.svg'
  if (code === 'engineer-de') return '/avatars/hans.svg'
  if (code === 'dancer-es') return '/avatars/luna.svg'
  if (code === 'actor-ko') return '/avatars/mina.svg'
  if (code === 'tourist-ja') return '/avatars/yumi.svg'
  if (code === 'restorer-it') return '/avatars/giulia.svg'
  if (code === 'water-nl') return '/avatars/daan.svg'
  if (code === 'pianist-pl') return '/avatars/zofia.svg'
  if (code === 'curator-tr') return '/avatars/emre.svg'
  if (code === 'roaster-vi') return '/avatars/linh.svg'
  if (code === 'glass-cz') return '/avatars/jakub.svg'
  if (code === 'mobility-se') return '/avatars/elin.svg'
  if (code === 'furniture-dk') return '/avatars/freja.svg'
  if (code === 'marine-no') return '/avatars/ingrid.svg'
  if (code === 'culture-fa') return '/avatars/reza.svg'
  if (code === 'choir-ua') return '/avatars/olena.svg'
  if (code === 'museum-el') return '/avatars/eleni.svg'
  if (code === 'botanist-bg') return '/avatars/georgi.svg'
  if (code === 'editor-cy') return '/avatars/carys.svg'
  if (code === 'digital-et') return '/avatars/kadi.svg'
  if (code === 'food-eu') return '/avatars/maialen.svg'
  if (code === 'ecology-kk') return '/avatars/aigerim.svg'
  if (code === 'architect-lv') return '/avatars/rihards.svg'
  if (code === 'textile-bn') return '/avatars/nusrat.svg'
  if (code === 'architect-ca') return '/avatars/laia.svg'
  if (code === 'forest-fi') return '/avatars/eino.svg'
  if (code === 'heritage-hu') return '/avatars/boglarka.svg'
  if (code === 'ecology-ro') return '/avatars/andrei.svg'
  if (code === 'folk-sk') return '/avatars/zuzana.svg'
  if (code === 'outdoor-sl') return '/avatars/luka.svg'
  if (code === 'mountain-sq') return '/avatars/ardit.svg'
  if (code === 'editor-ur') return '/avatars/ayesha.svg'
  if (code === 'himalaya-ne') return '/avatars/sushma.svg'
  if (code === 'agri-mr') return '/avatars/aditi.svg'
  if (code === 'cinema-te') return '/avatars/sahiti.svg'
  if (code === 'museum-he') return '/avatars/noa.svg'
  if (code === 'craft-hi') return '/avatars/ananya.svg'
  if (code === 'food-th') return '/avatars/pim.svg'
  if (code === 'textile-ku') return '/avatars/rojin.svg'
  if (code === 'publishing-lb') return '/avatars/claire.svg'
  if (code === 'wine-sr') return '/avatars/nikola.svg'
  return undefined
}

function externalAvatar(url?: string): string | undefined {
  return url && !url.startsWith('/api/v1/chat/participants/') ? url : undefined
}

function localAvatarId(url?: string, participantId?: string): string | undefined {
  return url?.startsWith('/api/v1/chat/participants/') ? participantId : undefined
}

function conversationAvatarSrc(conversation: ChatConversation): string | undefined {
  return conversation.kind === 'HUMAN'
    ? externalAvatar(conversation.peerAvatarUrl)
    : conversation.botAvatarUrl || roleAvatar(conversation.botCode)
}

function conversationAvatarId(conversation: ChatConversation): string | undefined {
  return conversation.kind === 'HUMAN'
    ? localAvatarId(conversation.peerAvatarUrl, conversation.peerParticipantId)
    : undefined
}

function messageAvatarSrc(message: ChatMessage): string | undefined {
  if (!activeConversation.value) return undefined
  if (isMine(message)) return externalAvatar(activeConversation.value.viewerAvatarUrl)
  return isHuman.value
    ? externalAvatar(activeConversation.value.peerAvatarUrl)
    : roleAvatar(activeConversation.value.botCode)
}

function messageAvatarId(message: ChatMessage): string | undefined {
  if (!activeConversation.value) return undefined
  if (isMine(message)) {
    return localAvatarId(activeConversation.value.viewerAvatarUrl,
      activeConversation.value.viewerParticipantId)
  }
  return isHuman.value
    ? localAvatarId(activeConversation.value.peerAvatarUrl,
      activeConversation.value.peerParticipantId)
    : undefined
}

function openAvatarPicker(): void {
  avatarInput.value?.click()
}

async function onAvatarSelected(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  if (!['image/jpeg', 'image/png'].includes(file.type)) {
    errorText.value = tt('chat.error.avatarType', '仅支持 JPEG/PNG 头像')
    return
  }
  avatarUploading.value = true
  try {
    const result = await uploadAvatar(file)
    if (activeConversation.value && result.avatarUrl) {
      activeConversation.value.viewerAvatarUrl = result.avatarUrl
    }
    avatarEpoch.value += 1
    errorText.value = ''
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    avatarUploading.value = false
  }
}

async function saveAvatarUrl(): Promise<void> {
  try {
    const result = await updateAvatarUrl(avatarUrlInput.value.trim())
    if (activeConversation.value) {
      activeConversation.value.viewerAvatarUrl = result.avatarUrl
    }
    avatarEpoch.value += 1
    errorText.value = ''
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function saveSpeechPrefs(): Promise<void> {
  const prefs: ChatPreferences = {
    autoPlayVoiceSelf: autoPlayVoiceSelf.value,
    autoPlayVoicePeer: autoPlayVoicePeer.value,
    autoReadTextSelf: autoReadTextSelf.value,
    autoReadTextPeer: autoReadTextPeer.value,
    allowDownload: allowVoiceDownload.value,
    ttsVoiceId: speechVoice.value,
    ttsSpeed: speechSpeed.value,
    ttsLanguage: 'zh-CN',
    delegationStyle: delegationStyle.value,
    delegationPersona: delegationPersona.value,
    delegationMaxChars: delegationMaxChars.value,
    nativeLanguage: nativeLanguage.value,
    secondaryLanguage: secondaryLanguage.value,
    userPersona: userPersona.value,
    autoTranslate: accountAutoTranslate.value
  }
  try {
    applyPreferences(await updateChatPreferences(prefs))
  } catch (error) {
    errorText.value = messageOf(error)
  }
  if (!autoPlayVoiceSelf.value && !autoPlayVoicePeer.value) {
    voiceQueue.value = []
    activeAutoVoiceId.value = null
    autoPlayMessageId.value = null
  }
  if (!autoReadTextSelf.value && !autoReadTextPeer.value) {
    pendingAutoRead.value = []
  }
}

/** 新消息：语音入播放队列，文字按偏好自动朗读。 */
function handleNewMessages(oldIds: Set<string>): void {
  if (!activeConversation.value) return
  const added = messages.value.filter((message) => !oldIds.has(message.id))
  for (const message of added) handleIncomingMessage(message)
}

/** 收到新消息：语音优先自动播放，文字按开关自动朗读；自己的消息不自动播放。 */
function handleIncomingMessage(message: ChatMessage): void {
  if (message.status !== 'completed' || autoHandled.has(message.id)) return
  if ((message.attachments ?? []).some((attachment) => attachment.kind === 'IMAGE')
    || message.imageTaskId) return
  autoHandled.add(message.id)
  const mine = isMine(message)
  const voiceEnabled = mine ? autoPlayVoiceSelf.value : autoSpeak.value
  const readEnabled = mine ? autoReadTextSelf.value : autoSpeak.value
  if (audioIds(message).length) {
    if (voiceEnabled) enqueueAutoVoice(message)
  } else if (readEnabled && message.content && !message.delegationId) {
    queueAutoRead(readableText(message), voiceFor(message))
  }
}

function autoVoiceEnabled(message: ChatMessage): boolean {
  return isMine(message) ? autoPlayVoiceSelf.value : autoPlayVoicePeer.value
}

function hasVoice(message: ChatMessage): boolean {
  return (message.attachments ?? []).some((attachment) => attachment.kind === 'AUDIO_ORIGINAL')
}

function voicePlayed(message: ChatMessage): boolean {
  if (!isHuman.value || !activeConversation.value) return true
  const cursor = isMine(message)
    ? activeConversation.value.peerVoicePlayedSeq
    : activeConversation.value.voicePlayedSeq
  return cursor >= message.seq
}

function enqueueAutoVoice(message: ChatMessage): void {
  if (!autoVoiceEnabled(message) || voiceQueue.value.includes(message.id)
    || activeAutoVoiceId.value === message.id) return
  autoReader.stop()
  pendingAutoRead.value = []
  voiceQueue.value.push(message.id)
  voiceQueue.value.sort((a, b) => seqOf(a) - seqOf(b))
  playNextAutoVoice()
}

function setVoicePlayerRef(id: string, instance: unknown): void {
  if (instance && typeof instance === 'object') {
    voicePlayers.set(id, instance as { play: () => void; pause: () => void; stop: () => void })
  } else {
    voicePlayers.delete(id)
  }
}

function seqOf(messageId: string): number {
  return messages.value.find((message) => message.id === messageId)?.seq ?? Number.MAX_SAFE_INTEGER
}

function playNextAutoVoice(): void {
  if (activeAutoVoiceId.value || manualPlaybackId.value || playbackPaused.value || document.hidden) {
    return
  }
  const id = voiceQueue.value[0]
  if (!id) return
  const message = messages.value.find((item) => item.id === id)
  if (!message || !autoVoiceEnabled(message)) {
    voiceQueue.value.shift()
    playNextAutoVoice()
    return
  }
  activeAutoVoiceId.value = id
  autoPlayMessageId.value = id
}

async function loadDelegation(): Promise<void> {
  if (!activeId.value) {
    delegation.value = null
    return
  }
  try {
    delegation.value = await getDelegation(activeId.value)
  } catch {
    delegation.value = null
  }
}

async function openDelegationHistory(): Promise<void> {
  delegationHistoryOpen.value = true
  await loadDelegationHistory()
}

async function loadDelegationHistory(): Promise<void> {
  if (!activeId.value) {
    delegationHistory.value = []
    return
  }
  try {
    delegationHistory.value = await getDelegationHistory(activeId.value)
  } catch {
    delegationHistory.value = []
  }
}

interface DelegationMarker {
  key: string
  kind: 'start' | 'end'
  row: ChatDelegation
  seq: number
}

const delegationById = computed(() => {
  const map = new Map<string, ChatDelegation>()
  for (const row of delegationHistory.value) map.set(String(row.id), row)
  return map
})

const delegationMarkers = computed<DelegationMarker[]>(() => {
  const markers: DelegationMarker[] = []
  for (const row of delegationHistory.value) {
    markers.push({
      key: `start-${row.id}`,
      kind: 'start',
      row,
      seq: Number(row.startSeq ?? 0)
    })
    if (row.endedAt) {
      markers.push({
        key: `end-${row.id}`,
        kind: 'end',
        row,
        seq: Number(row.endSeq ?? row.startSeq ?? 0)
      })
    }
  }
  return markers.sort((a, b) => {
    if (a.seq !== b.seq) return a.seq - b.seq
    const left = Date.parse((a.kind === 'start' ? a.row.startedAt : a.row.endedAt) ?? '') || 0
    const right = Date.parse((b.kind === 'start' ? b.row.startedAt : b.row.endedAt) ?? '') || 0
    return left - right || (a.kind === 'start' ? -1 : 1)
  })
})

const markersAtZero = computed(() => delegationMarkers.value.filter((marker) => marker.seq <= 0))

function markersAfter(seq: string | number): DelegationMarker[] {
  const value = Number(seq)
  return delegationMarkers.value.filter((marker) => marker.seq === value && marker.seq > 0)
}

function delegationModeLabel(row: ChatDelegation): string {
  const kind = row.conversationKind ?? activeConversation.value?.kind
  return kind === 'BOT' ? tt('chat.delegation.botDemo', 'AI 演示托管') : tt('chat.delegation.ai', 'AI 托管')
}

function delegationStatusText(row: ChatDelegation): string {
  if (row.endReason) return row.endReason
  if (row.status === 'FAILED') return row.lastError || tt('chat.delegation.failed', '托管失败')
  if (row.status === 'EXHAUSTED') return tt('chat.delegation.exhausted', '轮次已用完')
  if (row.status === 'EXPIRED') return tt('chat.delegation.expired', '已到期')
  if (row.status === 'REVOKED') return tt('chat.delegation.revoked', '已接管会话')
  return tt('chat.delegation.inProgress', '进行中')
}

function markerTitle(marker: DelegationMarker): string {
  return `${delegationModeLabel(marker.row)}${marker.kind === 'start' ? tt('chat.delegation.started', '开始') : tt('chat.delegation.ended', '结束')}`
}

function markerMeta(marker: DelegationMarker): string {
  const row = marker.row
  if (marker.kind === 'start') {
    return tt('chat.delegation.openedLine', '{who}开启 · 最多 {turns} 轮 · {time}', { who: row.mine ? tt('chat.delegation.me', '我') : tt('chat.delegation.other', '对方'), turns: row.maxTurns, time: formatTime(row.startedAt) })
  }
  return tt('chat.delegation.statusLine', '{status} · {used}/{max} 轮 · {time}', { status: delegationStatusText(row), used: row.usedTurns, max: row.maxTurns, time: formatTime(row.endedAt) })
}

function markerClass(marker: DelegationMarker): Record<string, boolean> {
  return {
    start: marker.kind === 'start',
    end: marker.kind === 'end',
    active: marker.kind === 'start' && marker.row.status === 'ACTIVE',
    failed: marker.kind === 'end' && marker.row.status === 'FAILED'
  }
}

function delegationBadgeTitle(message: ChatMessage): string {
  const row = message.delegationId
    ? delegationById.value.get(String(message.delegationId))
    : undefined
  if (!row) return tt('chat.delegation.autoSent', 'AI 托管自动发送')
  return tt('chat.delegation.delegated', '{who}委托，{mode}（{used}/{max} 轮）', { who: row.mine ? tt('chat.delegation.me', '我') : tt('chat.delegation.other', '对方'), mode: delegationModeLabel(row), used: row.usedTurns, max: row.maxTurns })
}

function openDelegation(): void {
  if (isHuman.value) {
    delegationDuration.value = 30
    delegationMaxTurns.value = 5
  } else {
    delegationDuration.value = 30
    delegationMaxTurns.value = 10
  }
  delegationOpen.value = true
}

function handleDelegationEvent(type: string, data: Record<string, unknown>): void {
  if (type === 'delegation.replied') {
    showDelegationNotice(tt('chat.delegation.answered', 'AI 已代答 {used}/{max}', { used: data.usedTurns ?? '', max: data.maxTurns ?? '' }))
    void refreshMessages()
  } else if (type === 'delegation.revoked') {
    showDelegationNotice(tt('chat.delegation.takenOver', 'AI 托管已被接管'))
  } else if (type === 'delegation.expired') {
    showDelegationNotice(tt('chat.delegation.expiredNotice', 'AI 托管已到期'))
  } else if (type === 'delegation.exhausted') {
    showDelegationNotice(tt('chat.delegation.exhaustedNotice', 'AI 托管轮次已用完'))
  } else if (type === 'delegation.failed') {
    showDelegationNotice(tt('chat.delegation.failedNotice', 'AI 托管失败：{reason}', { reason: data.reason ?? data.message ?? tt('chat.delegation.answerFailed', '代答失败') }))
  } else if (type === 'delegation.waiting') {
    showDelegationNotice(tt('chat.delegation.handoff', '已让位给用户，机器人回复后继续'))
  } else if (type === 'delegation.started') {
    showDelegationNotice(isHuman.value ? tt('chat.delegation.enabled', 'AI 托管已开启') : tt('chat.delegation.standby', 'AI 托管待命，请发送一条消息开始'))
  }
  void loadDelegation()
  if (type === 'delegation.started' || type === 'delegation.revoked'
    || type === 'delegation.expired' || type === 'delegation.exhausted'
    || type === 'delegation.failed') {
    void loadDelegationHistory()
  }
}

function showDelegationNotice(message: string): void {
  delegationNotice.value = message
  if (delegationTimer) clearTimeout(delegationTimer)
  delegationTimer = window.setTimeout(() => { delegationNotice.value = '' }, 5000)
}

async function beginDelegation(): Promise<void> {
  if (!activeId.value || delegationBusy.value) return
  delegationBusy.value = true
  errorText.value = ''
  try {
    await saveSpeechPrefs()
    delegation.value = await startDelegation(activeId.value,
      delegationDuration.value, delegationMaxTurns.value)
    delegationOpen.value = false
    await loadDelegationHistory()
    showDelegationNotice(isHuman.value ? tt('chat.delegation.enabled', 'AI 托管已开启') : tt('chat.delegation.standby', 'AI 托管待命，请发送一条消息开始'))
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    delegationBusy.value = false
  }
}

async function endDelegation(): Promise<void> {
  if (!activeId.value || !delegation.value?.mine) return
  try {
    await stopDelegation(activeId.value)
    delegation.value = null
    await loadDelegationHistory()
    showDelegationNotice(tt('chat.delegation.takeOver', '已接管会话'))
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

function onReadStart(message: ChatMessage): void {
  autoReader.stop()
  if (!ttsStreaming.value.includes(message.id)) ttsStreaming.value.push(message.id)
  if (activeAutoVoiceId.value) {
    voicePlayers.get(activeAutoVoiceId.value)?.pause()
    suspendedAutoId.value = activeAutoVoiceId.value
    activeAutoVoiceId.value = null
  }
  manualPlaybackId.value = message.id
  autoPlayMessageId.value = message.id
}

function onReadSegment(message: ChatMessage, segment: TtsSegment): void {
  const target = messages.value.find((item) => item.id === message.id)
  if (!target) return
  if (!target.attachments) target.attachments = []
  if (!target.attachments.some((item) => item.id === segment.id)) {
    target.attachments.push(segment)
    target.attachments.sort((a, b) => a.segmentIndex - b.segmentIndex)
  }
  if (ttsStreaming.value.includes(message.id)) {
    manualPlaybackId.value = message.id
    autoPlayMessageId.value = message.id
  }
}

function onReadFinished(message: ChatMessage): void {
  ttsStreaming.value = ttsStreaming.value.filter((id) => id !== message.id)
  if (!audioIds(message).length) {
    if (manualPlaybackId.value === message.id) manualPlaybackId.value = null
    autoPlayMessageId.value = null
    scheduleNext(350)
  }
}

function onVoiceEnded(message: ChatMessage): void {
  if (autoPlayMessageId.value === message.id) autoPlayMessageId.value = null
  if (isHuman.value && hasVoice(message)) {
    const mine = isMine(message)
    if (activeConversation.value) {
      if (mine) {
        activeConversation.value.peerVoicePlayedSeq = Math.max(
          activeConversation.value.peerVoicePlayedSeq, message.seq)
      } else {
        activeConversation.value.voicePlayedSeq = Math.max(
          activeConversation.value.voicePlayedSeq, message.seq)
      }
    }
    if (activeId.value) void markVoicePlayed(activeId.value, message.seq).catch(() => undefined)
  }
  if (activeAutoVoiceId.value === message.id) {
    activeAutoVoiceId.value = null
    autoPlayMessageId.value = null
    voiceQueue.value.shift()
    scheduleNext(350)
  }
  if (manualPlaybackId.value === message.id) {
    manualPlaybackId.value = null
    scheduleNext(350)
  }
  if (!activeAutoVoiceId.value && !manualPlaybackId.value && !voiceQueue.value.length) {
    flushAutoRead()
  }
}

function scheduleNext(delay: number): void {
  if (advanceTimer) clearTimeout(advanceTimer)
  advanceTimer = window.setTimeout(() => {
    advanceTimer = null
    if (playbackPaused.value) return
    if (suspendedAutoId.value) {
      const id = suspendedAutoId.value
      suspendedAutoId.value = null
      const player = voicePlayers.get(id)
      if (player) {
        activeAutoVoiceId.value = id
        autoPlayMessageId.value = id
        player.play()
        return
      }
    }
    playNextAutoVoice()
  }, delay)
}

function pausePlayback(): void {
  playbackPaused.value = true
  if (autoReader.state.value === 'playing') autoReader.pause()
  if (manualPlaybackId.value) voicePlayers.get(manualPlaybackId.value)?.pause()
  else if (activeAutoVoiceId.value) voicePlayers.get(activeAutoVoiceId.value)?.pause()
}

function resumePlayback(): void {
  playbackPaused.value = false
  if (autoReader.state.value === 'paused') {
    autoReader.resume()
    return
  }
  if (manualPlaybackId.value) {
    voicePlayers.get(manualPlaybackId.value)?.play()
  } else if (activeAutoVoiceId.value) {
    voicePlayers.get(activeAutoVoiceId.value)?.play()
  } else if (suspendedAutoId.value) {
    const id = suspendedAutoId.value
    suspendedAutoId.value = null
    activeAutoVoiceId.value = id
    autoPlayMessageId.value = id
    voicePlayers.get(id)?.play()
  } else {
    playNextAutoVoice()
  }
}

function stopCurrentPlayback(): void {
  if (autoReaderActive.value) {
    autoReader.stop()
    if (!activeAutoVoiceId.value && !manualPlaybackId.value) return
  }
  if (manualPlaybackId.value) {
    voicePlayers.get(manualPlaybackId.value)?.stop()
    manualPlaybackId.value = null
    autoPlayMessageId.value = null
    scheduleNext(350)
    return
  }
  if (activeAutoVoiceId.value) {
    voicePlayers.get(activeAutoVoiceId.value)?.stop()
    activeAutoVoiceId.value = null
    autoPlayMessageId.value = null
    voiceQueue.value.shift()
    scheduleNext(350)
  }
}

function stopAllPlayback(): void {
  if (advanceTimer) clearTimeout(advanceTimer)
  advanceTimer = null
  voicePlayers.forEach((player) => player.stop())
  autoReader.stop()
  voiceQueue.value = []
  activeAutoVoiceId.value = null
  manualPlaybackId.value = null
  suspendedAutoId.value = null
  autoPlayMessageId.value = null
  playbackPaused.value = false
}

function onVoiceAutoplayBlocked(): void {
  stopAllPlayback()
  errorText.value = tt('chat.error.autoplayBlocked', '浏览器阻止了自动播放，请点击语音播放')
}

function onVoiceInteracted(message: ChatMessage): void {
  autoReader.stop()
  if (activeAutoVoiceId.value && activeAutoVoiceId.value !== message.id) {
    voicePlayers.get(activeAutoVoiceId.value)?.pause()
    suspendedAutoId.value = activeAutoVoiceId.value
    activeAutoVoiceId.value = null
    autoPlayMessageId.value = null
  }
  if (manualPlaybackId.value && manualPlaybackId.value !== message.id) {
    voicePlayers.get(manualPlaybackId.value)?.pause()
  }
  voiceQueue.value = voiceQueue.value.filter((id) => id !== message.id)
  manualPlaybackId.value = message.id
  playbackPaused.value = false
}

function queueAutoRead(text: string, voiceId?: string): void {
  if (!text) return
  const voice = voiceId ?? speechVoice.value
  if (!voice) {
    errorText.value = tt('chat.error.noVoice', '该语言暂无朗读音色')
    return
  }
  if (activeAutoVoiceId.value || voiceQueue.value.length) {
    pendingAutoRead.value.push({ text, voiceId: voice, speed: speechSpeed.value })
    return
  }
  autoReader.enqueue(text, { voiceId: voice, speed: speechSpeed.value, source: 'chat' })
}

/** 按消息语言选择音色；所有语言统一走 ttsVoiceForLanguage，禁止错误回退中文。 */
function voiceFor(message: ChatMessage): string {
  return ttsVoiceForLanguage(message.language ?? '')
}

function translationOf(message: ChatMessage): ChatMessageTranslation | undefined {
  return (message.translations ?? []).find((item) => item.targetLanguage !== message.language)
    ?? (message.translations ?? [])[0]
}

function translationLabel(lang: string): string {
  const labels: Record<string, string> = {
    en: 'English', fr: 'Français', de: 'Deutsch', ja: '日本語', 'pt-BR': 'Português',
    ru: 'Русский', ar: 'العربية', ko: '한국어', it: 'Italiano', nl: 'Nederlands',
    pl: 'Polski', tr: 'Türkçe', vi: 'Tiếng Việt', fa: 'فارسی', id: 'Bahasa Indonesia',
    ms: 'Bahasa Melayu', cs: 'Čeština', sv: 'Svenska', da: 'Dansk', nb: 'Norsk',
    uk: 'Українська', hi: 'हिन्दी', he: 'עברית', th: 'ไทย', el: 'Ελληνικά', bg: 'Български',
    cy: 'Cymraeg', et: 'Eesti', eu: 'Euskara', kk: 'Қазақша', lv: 'Latviešu'
  }
  return labels[lang] ?? (lang.startsWith('zh') ? tt('chat.lang.zh', '中文') : lang)
}

/** 目标语言对应的默认朗读音色。 */
function ttsVoiceForLanguage(lang: string): string {
  const voices: Record<string, string> = {
    en: 'en_US-amy-medium',
    ja: 'ja_JP-hi_fi_captain-medium', ko: 'ko_KR-kss-medium',
    es: 'es_ES-sharvard-medium', de: 'de_DE-thorsten-medium',
    ar: 'ar_JO-kareem-medium', pt: 'pt_BR-faber-medium',
    ru: 'ru_RU-irina-medium', fr: 'fr_FR-siwis-medium',
    it: 'it_IT-serena-medium', nl: 'nl_NL-alex-medium', pl: 'pl_PL-gosia-medium',
    tr: 'tr_TR-dfki-medium', vi: 'vi_VN-vais1000-medium', cs: 'cs_CZ-jirka-medium',
    sv: 'sv_SE-alma-medium', da: 'da_DK-talesyntese-medium', nb: 'no_NO-talesyntese-medium',
    fa: 'fa_IR-amir-medium', uk: 'uk_UA-tetiana-high', el: 'el_GR-rapunzelina-medium',
    bg: 'bg_BG-dimitar-medium',
    cy: 'cy_GB-bu_tts-medium', et: 'et_EE-news-medium', eu: 'eu_ES-maider-medium',
    kk: 'kk_KZ-issai-high', lv: 'lv_LV-aivars-medium',
    bn: 'bn_BD-google-medium', ca: 'ca_ES-upc_ona-medium', fi: 'fi_FI-harri-medium',
    hu: 'hu_HU-anna-medium', ro: 'ro_RO-mihai-medium', sk: 'sk_SK-lili-medium',
    sl: 'sl_SI-artur-medium', sq: 'sq_AL-edon-medium', ur: 'ur_PK-aegis_female-medium',
    ne: 'ne_NP-chitwan-medium', mr: 'mr_IN-google-medium', te: 'te_IN-padmavathi-medium',
    he: 'he_IL-saspeech-medium', hi: 'hi_IN-priyamvada-medium', th: 'th_TH-tsync2-medium',
    ku: 'ku_TR-berfin_renas-medium', lb: 'lb_LU-marylux-medium', sr: 'sr_RS-serbski_institut-medium'
  }
  const base = lang.replace('_', '-').split('-')[0].toLowerCase()
  // auto/未识别语言没有固定音色：回退用户选择的朗读音色，避免自动朗读直接报错。
  if (!base || base === 'auto' || base === 'und' || base === 'unknown') {
    return speechVoice.value
  }
  return voices[base] ?? (base === 'zh' ? speechVoice.value : '')
}

function translationExpanded(message: ChatMessage): boolean {
  return !isMine(message) || expandedTranslations.value.has(message.id)
}

function toggleTranslation(message: ChatMessage): void {
  const next = new Set(expandedTranslations.value)
  if (next.has(message.id)) next.delete(message.id)
  else next.add(message.id)
  expandedTranslations.value = next
}

function readTranslation(message: ChatMessage): void {
  const translation = translationOf(message)
  if (!translation || translation.status !== 'READY') return
  const voice = ttsVoiceForLanguage(translation.targetLanguage)
  if (!voice) {
    errorText.value = tt('chat.error.noVoice', '该语言暂无朗读音色')
    return
  }
  autoReader.playNow(translation.content, {
    voiceId: voice,
    speed: speechSpeed.value,
    source: 'chat'
  })
}

async function retryTranslation(message: ChatMessage): Promise<void> {
  if (!activeId.value) return
  try {
    await translateMessage(activeId.value, message.id)
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function saveLanguageSettings(): Promise<void> {
  if (!activeId.value || !activeConversation.value) return
  try {
    const updated = await updateLanguageSettings(activeId.value,
      autoTranslate.value, autoSpeak.value)
    activeConversation.value.autoTranslate = updated.autoTranslate
    activeConversation.value.autoSpeak = updated.autoSpeak
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

function flushAutoRead(): void {
  if (!pendingAutoRead.value.length) return
  const items = pendingAutoRead.value
  pendingAutoRead.value = []
  for (const item of items) {
    autoReader.enqueue(item.text, { voiceId: item.voiceId, speed: item.speed, source: 'chat' })
  }
}

function onVisibilityChange(): void {
  if (document.hidden) return
  playNextAutoVoice()
  if (activeConversation.value && connectionState.value === 'reconnecting') {
    startStream(activeConversation.value, true)
  }
}

function openDictation(): void {
  mode.value = 'text'
  dictationOpen.value = true
}

/** 听写：录音/上传 → ASR → 插入输入框，不自动发送。 */
async function onDictationRecorded(payload: { blob: Blob; filename: string }): Promise<void> {
  if (dictating.value) return
  dictating.value = true
  errorText.value = ''
  try {
    const file = payload.blob instanceof File
      ? payload.blob
      : new File([payload.blob], payload.filename, { type: payload.blob.type || 'audio/webm' })
    const job = await submitSpeechAsr(file, voiceLanguage(), newClientMsgId(), 'chat')
    const done = await waitSpeechJob(job.jobId, 90000)
    const text = done.result?.transcript?.trim()
    if (!text) throw new Error(tt('chat.error.noSpeech', '未识别到有效语音'))
    input.value = input.value ? `${input.value}\n${text}` : text
    dictationOpen.value = false
    await nextTick()
    composerInput.value?.focus()
  } catch (error) {
    errorText.value = messageOf(error)
  } finally {
    dictating.value = false
  }
}

function audioIds(message: ChatMessage): string[] {
  return (message.attachments ?? [])
    .filter((attachment) => attachment.kind === 'AUDIO_ORIGINAL' || attachment.kind === 'TTS_AUDIO')
    .sort((a, b) => a.segmentIndex - b.segmentIndex)
    .map((attachment) => attachment.id)
}

function toggleMode(next: 'text' | 'voice'): void {
  if (busy.value && next === 'voice') {
    errorText.value = tt('chat.error.replyingVoice', '当前回复中，请稍后再录语音')
    return
  }
  mode.value = next
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    void send()
  }
}

function nextLocalSeq(): number {
  return messages.value.reduce((max, message) => Math.max(max, message.seq || 0), 0) + 1
}

function newClientMsgId(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) {
    return crypto.randomUUID()
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`
}

function onMessagesScroll(): void {
  const element = listEl.value
  if (!element) return
  const distance = element.scrollHeight - element.scrollTop - element.clientHeight
  stickToBottom.value = distance < 72
  if (stickToBottom.value) newMessages.value = false
}

async function scrollBottom(force = false): Promise<void> {
  await nextTick()
  const element = listEl.value
  if (!element) return
  if (!force && !stickToBottom.value) {
    newMessages.value = true
    return
  }
  element.scrollTop = element.scrollHeight
  newMessages.value = false
  stickToBottom.value = true
}

function jumpToLatest(): void {
  void scrollBottom(true)
}

/** 朗读前剥离 Markdown 标记。 */
function readableText(message: ChatMessage): string {
  return markdownToPlain(message.content) || message.content
}

function toggleRaw(message: ChatMessage): void {
  rawMessageId.value = rawMessageId.value === message.id ? null : message.id
}

/** 复制消息原始 Markdown。 */
async function copyMessage(message: ChatMessage): Promise<void> {
  try {
    await copyText(message.content)
    copiedMessageId.value = message.id
    copiedTranslationKey.value = null
    if (copyTimer) clearTimeout(copyTimer)
    copyTimer = setTimeout(() => { copiedMessageId.value = null }, 1500)
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function copyTranslation(message: ChatMessage): Promise<void> {
  const translation = translationOf(message)
  if (!translation || translation.status !== 'READY') return
  const key = `${message.id}:${translation.targetLanguage}`
  try {
    await copyText(translation.content)
    copiedTranslationKey.value = key
    copiedMessageId.value = null
    if (copyTimer) clearTimeout(copyTimer)
    copyTimer = setTimeout(() => { copiedTranslationKey.value = null }, 1500)
  } catch (error) {
    errorText.value = messageOf(error)
  }
}

async function copyText(text: string): Promise<void> {
  if (window.isSecureContext && navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(text)
    return
  }
  const area = document.createElement('textarea')
  area.value = text
  area.style.position = 'fixed'
  area.style.opacity = '0'
  document.body.appendChild(area)
  area.select()
  const ok = document.execCommand('copy')
  area.remove()
  if (!ok) throw new Error(tt('chat.error.copyFailed', '复制失败'))
}

function togglePreview(): void {
  previewMode.value = !previewMode.value
  if (!previewMode.value) {
    nextTick(() => composerInput.value?.focus())
  }
}

/** 插入 Markdown 语法。 */
function insertMarkdown(action: MarkdownAction): void {
  if (previewMode.value) {
    previewMode.value = false
    nextTick(() => insertMarkdown(action))
    return
  }
  const element = composerInput.value
  const start = element?.selectionStart ?? input.value.length
  const end = element?.selectionEnd ?? input.value.length
  if (action === 'quote' || action === 'list') {
    prefixLines(action === 'quote' ? '> ' : '- ')
    return
  }
  const marks: Record<Exclude<MarkdownAction, 'quote' | 'list'>, [string, string, string]> = {
    bold: ['**', '**', tt('chat.toolbar.bold', '粗体')],
    italic: ['*', '*', tt('chat.toolbar.italic', '斜体')],
    code: ['`', '`', tt('chat.toolbar.code', '代码')],
    link: ['[', '](https://)', tt('chat.toolbar.linkText', '链接文字')]
  }
  const [before, after, placeholder] = marks[action]
  const selected = input.value.slice(start, end) || placeholder
  input.value = input.value.slice(0, start) + before + selected + after + input.value.slice(end)
  nextTick(() => {
    composerInput.value?.focus()
    const cursor = start + before.length + selected.length
    composerInput.value?.setSelectionRange(cursor, cursor)
  })
}

/** 给当前行或选区加前缀。 */
function prefixLines(prefix: string): void {
  const element = composerInput.value
  const start = element?.selectionStart ?? input.value.length
  const end = element?.selectionEnd ?? input.value.length
  const lineStart = start === 0 ? 0 : input.value.lastIndexOf('\n', start - 1) + 1
  const nextBreak = input.value.indexOf('\n', end)
  const lineEnd = nextBreak < 0 ? input.value.length : nextBreak
  const block = input.value.slice(lineStart, lineEnd)
  const replaced = block.split('\n').map((line) => prefix + line).join('\n')
  input.value = input.value.slice(0, lineStart) + replaced + input.value.slice(lineEnd)
  nextTick(() => {
    composerInput.value?.focus()
    composerInput.value?.setSelectionRange(lineStart, lineStart + replaced.length)
  })
}

function formatTime(value?: string): string {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
}

function messageOf(error: unknown): string {
  return error instanceof Error ? error.message : String(error)
}

/** 把底层连接错误转为用户可理解的失败提示。 */
function friendlyTurnError(message: string): string {
  const value = message.toLowerCase()
  if (value.includes('connection reset') || value.includes('connection')
    || value.includes('reset')) {
    return tt('chat.error.networkInterrupted', '网络连接中断，消息已保留，请点击重试继续。')
  }
  if (value.includes('timed out') || value.includes('timeout')) {
    return tt('chat.error.networkTimeout', '网络连接超时，消息已保留。请点击重试继续。')
  }
  return message
}

function capabilityClass(value?: string): string {
  return value === 'available' ? 'is-ok' : value === 'degraded' ? 'is-warn' : 'is-off'
}

function capabilityTitle(key: 'asr' | 'tts' | 'imagegen'): string {
  const item = capabilities.value?.[key]
  return item ? `${item.status} · ${item.reason}` : tt('chat.detect.detecting', '探测中')
}
</script>

<template>
  <section class="chat-page" :class="{ 'is-resizing-side': resizingSide }"
    :style="{ '--chat-side-width': `${sideWidth}px` }">
    <aside class="chat-side">
      <header class="chat-side__head">
        <div>
          <h1 class="chat-side__title">{{ tt('chat.side.title', '元境对话') }}</h1>
          <p class="chat-side__sub">{{ tt('chat.side.subtitle', 'M0a 文本 + 语音') }}</p>
        </div>
        <div class="head-actions">
          <button class="icon-btn" type="button" :title="tt('chat.side.findSomeone', '找人聊天')" @click="humanPanelOpen = !humanPanelOpen">
            <PhUserPlus :size="18" />
          </button>
          <RouterLink v-if="manage" class="icon-btn" to="/apps/chat/settings" :title="tt('chat.side.modelSettings', '模型设置')">
            <PhGear :size="18" />
          </RouterLink>
        </div>
      </header>

      <div class="chat-side__roles">
        <label class="field-label" for="role-select">{{ tt('chat.side.role', '对话角色') }}</label>
        <div class="role-create-row">
          <select id="role-select" v-model="selectedRole" class="select">
            <option v-for="role in roles" :key="role.code" :value="role.code">{{ role.name }}</option>
          </select>
          <button
            class="icon-btn role-create"
            type="button"
            :title="tt('chat.side.newWithRole', '用当前角色新建会话')"
            :aria-label="tt('chat.side.newWithRole', '用当前角色新建会话')"
            :disabled="!selectedRole || loading"
            @click="newConversation"
          ><PhPlus :size="17" weight="bold" /></button>
        </div>
        <div class="side-links">
          <button
            v-if="conversations.some((item) => item.kind === 'BOT')"
            class="empty-cleanup-link"
            type="button"
            @click.stop="emptyCleanupOpen = !emptyCleanupOpen; deletedOpen = false"
          >{{ tt('chat.side.cleanupEmpty', '清理空会话') }}</button>
          <button
            class="empty-cleanup-link"
            type="button"
            @click.stop="openDeletedConversations"
          >{{ tt('chat.side.recentDeleted', '最近删除') }}</button>
        </div>
        <div v-if="deletedOpen" class="deleted-panel">
          <div class="deleted-panel__head">
            <strong>{{ tt('chat.side.recentDeleted', '最近删除') }}</strong>
            <button class="mini-btn" type="button" @click.stop="deletedOpen = false">{{ tt('chat.common.close', '关闭') }}</button>
          </div>
          <p v-if="deletedLoading" class="muted">{{ tt('chat.common.loading', '加载中…') }}</p>
          <p v-else-if="!deletedItems.length" class="muted">{{ tt('chat.side.noDeleted', '没有最近删除的会话') }}</p>
          <div v-else class="deleted-list">
            <div v-for="item in deletedItems" :key="item.id" class="deleted-item">
              <span class="deleted-item__title">{{ item.title }}</span>
              <span class="deleted-item__meta">{{ tt('chat.side.msgCount', '{count} 条', { count: item.msgCount }) }}</span>
              <button class="mini-btn" type="button" @click.stop="restoreDeletedConversation(item)">{{ tt('chat.side.restore', '恢复') }}</button>
            </div>
          </div>
        </div>
        <div v-if="emptyCleanupOpen" class="empty-cleanup">
          <span>{{ tt('chat.side.confirmCleanupEmpty', '删除没有用户发言的机器人会话？') }}</span>
          <button class="mini-btn" type="button" @click.stop="emptyCleanupOpen = false">{{ tt('chat.common.cancel', '取消') }}</button>
          <button class="mini-btn danger" type="button" @click.stop="cleanupEmptyConversations">{{ tt('chat.side.cleanup', '清理') }}</button>
        </div>
      </div>

      <div v-if="humanPanelOpen" class="human-panel">
        <div class="human-panel__row">
          <input v-model="userQuery" class="input" :placeholder="tt('chat.side.userSearchPlaceholder', '用户名/昵称')" @keyup.enter="searchUsers" />
          <button class="mini-btn" type="button" :disabled="userSearching" @click="searchUsers">
            {{ userSearching ? '…' : tt('chat.common.search', '搜索') }}
          </button>
        </div>
        <button
          v-for="user in userResults"
          :key="user.id"
          class="human-result"
          type="button"
          @click="startHumanConversation(user)"
        >
          <ChatAvatar :name="user.displayName || user.username" size="sm" />
          <span>{{ user.displayName || user.username }}<small>@{{ user.username }}</small></span>
        </button>
        <p v-if="!userSearching && !userResults.length" class="empty">{{ tt('chat.side.userSearchHint', '输入用户名或昵称搜索同租户用户。') }}</p>
      </div>

      <div class="cap-strip">
        <span class="cap" :class="capabilityClass(capabilities?.asr.status)" :title="capabilityTitle('asr')">{{ tt('chat.side.cap.asr', '转写') }}</span>
        <span class="cap" :class="capabilityClass(capabilities?.tts.status)" :title="capabilityTitle('tts')">{{ tt('chat.side.cap.tts', '语音') }}</span>
        <span class="cap" :class="capabilityClass(capabilities?.imagegen.status)" :title="capabilityTitle('imagegen')">{{ tt('chat.side.cap.image', '配图') }}</span>
        <span class="cap-note">{{ capabilities?.demoEnabled ? tt('chat.side.demoMode', '演示模式') : tt('chat.side.standardMode', '标准模式') }}</span>
      </div>

      <div class="chat-side__list">
        <div
          v-for="conversation in conversations"
          :key="conversation.id"
          class="conv-row"
          :class="{ active: conversation.id === activeId, menu: convMenuId === conversation.id }"
        >
          <button
            class="conv"
            type="button"
            @click="selectConversation(conversation)"
          >
            <ChatAvatar
              :src="conversationAvatarSrc(conversation)"
              :participant-id="conversationAvatarId(conversation)"
              :name="conversation.peerName || conversation.botName"
              :reload-key="avatarEpoch"
            />
            <span class="conv__main">
              <span class="conv__title">{{ conversation.title }}</span>
              <span class="conv__meta">
                <span v-if="conversation.kind === 'HUMAN'" class="presence" :class="{ online: conversation.peerOnline }">
                  {{ conversation.peerOnline ? tt('chat.common.online', '在线') : tt('chat.common.offline', '离线') }}
                </span>
                <span v-else>{{ tt('chat.side.bot', '机器人') }}</span>
                · {{ tt('chat.side.msgCount', '{count} 条', { count: conversation.msgCount }) }}
              </span>
            </span>
            <span v-if="conversation.unreadCount > 0" class="unread-badge">{{ conversation.unreadCount }}</span>
            <span v-else-if="conversation.id === activeId && busy" class="dot" />
          </button>
          <button
            v-if="conversation.kind === 'BOT'"
            class="conv-menu-btn"
            type="button"
            :aria-label="tt('chat.side.convActions', '会话操作')"
            :title="tt('chat.side.convActions', '会话操作')"
            @click.stop="toggleConversationMenu(conversation, $event)"
          ><PhDotsThree :size="18" weight="bold" /></button>
          <div v-if="convMenuId === conversation.id" class="conv-menu" @click.stop>
            <button class="conv-menu__item danger" type="button" @click.stop="deleteOneConversation(conversation)">
              {{ tt('chat.side.deleteConv', '删除会话') }}
            </button>
          </div>
        </div>
        <p v-if="!conversations.length" class="empty">{{ tt('chat.side.empty', '还没有会话，选择角色后点 + 新建。') }}</p>

      </div>
      <div v-if="undoDelete" class="undo-toast" role="status">
        <span>{{ undoDelete.label }}</span>
        <button type="button" @click="undoDeleteConversations">{{ tt('chat.common.undo', '撤销') }}</button>
      </div>
    </aside>

    <div
      class="chat-resizer"
      role="separator"
      aria-orientation="vertical"
      :aria-label="tt('chat.side.resizeAria', '调整会话列表宽度')"
      :aria-valuenow="sideWidth"
      aria-valuemin="240"
      aria-valuemax="420"
      tabindex="0"
      @pointerdown="startSideResize"
      @keydown="onSideResizeKey"
    />

    <main class="chat-main">
      <template v-if="activeConversation">
        <header class="chat-head">
          <ChatAvatar
            :src="isHuman ? externalAvatar(activeConversation.peerAvatarUrl) : (activeConversation.botAvatarUrl || roleAvatar(activeConversation.botCode))"
            :participant-id="isHuman ? localAvatarId(activeConversation.peerAvatarUrl, activeConversation.peerParticipantId) : undefined"
            :name="activeConversation.peerName || activeConversation.botName"
            size="lg"
            :reload-key="avatarEpoch"
          />
          <div class="chat-head__text">
            <strong>{{ activeConversation.peerName || activeConversation.botName }}</strong>
            <span class="muted">
              <span v-if="isHuman" class="presence" :class="{ online: activeConversation.peerOnline }">
                {{ activeConversation.peerOnline ? tt('chat.common.online', '在线') : tt('chat.common.offline', '离线') }}
              </span>
              {{ activeConversation.title }}
            </span>
          </div>
          <span
            class="stream-state"
            :class="[connectionState, { notice: connectionNotice }]"
          >{{ connectionLabel }}</span>
          <button
            v-if="capabilities && !ttsAvailable"
            class="cap-alert"
            type="button"
            :title="tt('chat.head.voiceUnavailable', '语音服务暂不可用，点击重试')"
            @click="loadCapabilities"
          >{{ tt('chat.head.voiceUnavailableRetry', '语音服务暂不可用 · 重试') }}</button>
          <label class="lang-toggle">
            <input v-model="autoTranslate" type="checkbox" @change="saveLanguageSettings" />
            {{ tt('chat.head.translate', '翻译') }}
          </label>
          <label class="lang-toggle">
            <input v-model="autoSpeak" type="checkbox" @change="saveLanguageSettings" />
            {{ tt('chat.head.speak', '播报') }}
          </label>
          <button
            v-if="delegationHistory.length"
            class="icon-btn"
            type="button"
            :title="tt('chat.head.delegationHistory', 'AI 托管记录')"
            :aria-label="tt('chat.head.delegationHistory', 'AI 托管记录')"
            @click="openDelegationHistory"
          >
            <PhClockCounterClockwise :size="16" />
          </button>
          <button
            v-if="!delegation"
            class="icon-btn"
            type="button"
            :title="isHuman ? tt('chat.delegation.ai', 'AI 托管') : tt('chat.delegation.autoDemo', 'AI 自动对话演示')"
            :aria-label="isHuman ? tt('chat.delegation.ai', 'AI 托管') : tt('chat.delegation.autoDemo', 'AI 自动对话演示')"
            @click="openDelegation"
          >
            <PhRobot :size="16" />
          </button>
          <div v-if="ttsAvailable" class="speech-settings-wrap">
            <button
              class="icon-btn"
              type="button"
              :title="tt('chat.speech.settings', '语音设置')"
              :aria-label="tt('chat.speech.settings', '语音设置')"
              @click="speechSettingsOpen = !speechSettingsOpen"
            >
              <PhGear :size="16" />
            </button>
            <div v-if="speechSettingsOpen" class="speech-settings">
              <label>
                {{ tt('chat.speech.voice', '音色') }}
                <select v-model="speechVoice" class="select" @change="saveSpeechPrefs">
                  <option value="zf_001">中文女声 001</option>
                  <option value="zm_010">中文男声 010</option>
                  <option value="en_US-lessac-medium">English · Lessac</option>
                  <option value="en_US-amy-medium">English · Amy</option>
                  <option value="en_GB-alba-medium">English · Alba</option>
                  <option value="en_US-ryan-medium">English · Ryan</option>
                  <option value="fr_FR-siwis-medium">Français · Siwis</option>
                  <option value="ru_RU-irina-medium">Русский · Irina</option>
                  <option value="pt_BR-faber-medium">Português · Faber</option>
                  <option value="ar_JO-kareem-medium">العربية · Kareem</option>
                  <option value="de_DE-thorsten-medium">Deutsch · Thorsten</option>
                  <option value="es_ES-sharvard-medium">Español · Sharvard</option>
                  <option value="ja_JP-hi_fi_captain-medium">日本語 · Hi-Fi Captain</option>
                  <option value="ko_KR-kss-medium">한국어 · KSS</option>
                  <option value="it_IT-serena-medium">Italiano · Serena</option>
                  <option value="nl_NL-alex-medium">Nederlands · Alex</option>
                  <option value="pl_PL-gosia-medium">Polski · Gosia</option>
                  <option value="tr_TR-dfki-medium">Türkçe · DFKI</option>
                  <option value="vi_VN-vais1000-medium">Tiếng Việt · VAIS 1000</option>
                  <option value="cs_CZ-jirka-medium">Čeština · Jirka</option>
                  <option value="sv_SE-alma-medium">Svenska · Alma</option>
                  <option value="da_DK-talesyntese-medium">Dansk · Talesyntese</option>
                  <option value="no_NO-talesyntese-medium">Norsk · Talesyntese</option>
                  <option value="fa_IR-amir-medium">فارسی · Amir</option>
                  <option value="uk_UA-tetiana-high">Українська · Tetiana</option>
                  <option value="el_GR-rapunzelina-medium">Ελληνικά · Rapunzelina</option>
                  <option value="bg_BG-dimitar-medium">Български · Dimitar</option>
                  <option value="cy_GB-bu_tts-medium">Cymraeg · Bu TTS</option>
                  <option value="et_EE-news-medium">Eesti · News</option>
                  <option value="eu_ES-maider-medium">Euskara · Maider</option>
                  <option value="kk_KZ-issai-high">Қазақша · ISSAI</option>
                  <option value="lv_LV-aivars-medium">Latviešu · Aivars</option>
                  <option value="bn_BD-google-medium">বাংলা · Google</option>
                  <option value="ca_ES-upc_ona-medium">Català · Ona</option>
                  <option value="fi_FI-harri-medium">Suomi · Harri</option>
                  <option value="hu_HU-anna-medium">Magyar · Anna</option>
                  <option value="ro_RO-mihai-medium">Română · Mihai</option>
                  <option value="sk_SK-lili-medium">Slovenčina · Lili</option>
                  <option value="sl_SI-artur-medium">Slovenščina · Artur</option>
                  <option value="sq_AL-edon-medium">Shqip · Edon</option>
                  <option value="ur_PK-aegis_female-medium">اردو · Aegis</option>
                  <option value="ne_NP-chitwan-medium">नेपाली · Chitwan</option>
                  <option value="mr_IN-google-medium">मराठी · Google</option>
                  <option value="te_IN-padmavathi-medium">తెలుగు · Padmavathi</option>
                  <option value="he_IL-saspeech-medium">עברית · SaSpeech</option>
                  <option value="hi_IN-priyamvada-medium">हिन्दी · Priyamvada</option>
                  <option value="th_TH-tsync2-medium">ไทย · TSync2</option>
                  <option value="ku_TR-berfin_renas-medium">Kurdî · Berfin</option>
                  <option value="lb_LU-marylux-medium">Lëtzebuergesch · Marylux</option>
                  <option value="sr_RS-serbski_institut-medium">Српски · Institut</option>
                </select>
              </label>
              <label>
                {{ tt('chat.speech.speed', '语速') }}
                <input
                  v-model.number="speechSpeed"
                  type="range"
                  min="0.7"
                  max="1.3"
                  step="0.1"
                  @change="saveSpeechPrefs"
                />
                <span class="mono">{{ speechSpeed.toFixed(1) }}x</span>
              </label>
              <label class="speech-toggle">
                <input v-model="autoPlayVoicePeer" type="checkbox" @change="saveSpeechPrefs" />
                {{ tt('chat.speech.autoPlayPeer', '自动播放对方语音') }}
              </label>
              <label class="speech-toggle">
                <input v-model="autoPlayVoiceSelf" type="checkbox" @change="saveSpeechPrefs" />
                {{ tt('chat.speech.autoPlaySelf', '自动播放我的语音') }}
              </label>
              <label class="speech-toggle">
                <input v-model="autoReadTextPeer" type="checkbox" @change="saveSpeechPrefs" />
                {{ tt('chat.speech.autoReadPeer', '自动朗读对方文字') }}
              </label>
              <label class="speech-toggle">
                <input v-model="autoReadTextSelf" type="checkbox" @change="saveSpeechPrefs" />
                {{ tt('chat.speech.autoReadSelf', '自动朗读我的文字') }}
              </label>
              <label class="speech-toggle">
                <input v-model="allowVoiceDownload" type="checkbox" @change="saveSpeechPrefs" />
                {{ tt('chat.speech.allowDownload', '允许下载语音') }}
              </label>
              <label class="speech-toggle">
                {{ tt('chat.speech.nativeLanguage', '我的母语') }}
                <select v-model="nativeLanguage" class="select" @change="saveSpeechPrefs">
                  <option value="zh-CN">{{ tt('chat.lang.zh', '中文') }}</option>
                  <option value="en-US">English</option>
                </select>
              </label>
              <label class="speech-toggle">
                {{ tt('chat.speech.secondaryLanguage', '第二语言') }}
                <select v-model="secondaryLanguage" class="select" @change="saveSpeechPrefs">
                  <option value="en-US">English</option>
                  <option value="zh-CN">{{ tt('chat.lang.zh', '中文') }}</option>
                </select>
              </label>
              <div class="avatar-settings">
                <span>{{ tt('chat.speech.avatar', '我的头像') }}</span>
                <button class="mini-btn" type="button" :disabled="avatarUploading" @click="openAvatarPicker">
                  {{ avatarUploading ? tt('chat.speech.uploading', '上传中…') : tt('chat.speech.uploadImage', '上传图片') }}
                </button>
                <input ref="avatarInput" type="file" accept="image/jpeg,image/png" hidden @change="onAvatarSelected" />
                <input v-model="avatarUrlInput" class="input avatar-url-input" :placeholder="tt('chat.speech.avatarUrlPlaceholder', '或粘贴 http(s) 头像 URL')" />
                <button class="mini-btn" type="button" @click="saveAvatarUrl">{{ tt('chat.speech.useUrl', '使用 URL') }}</button>
              </div>
              <label class="speech-toggle speech-persona">
                {{ tt('chat.speech.persona', '我的人设') }}
                <textarea v-model="userPersona" rows="2" @change="saveSpeechPrefs" />
              </label>
            </div>
          </div>
        </header>

        <div class="messages-wrap">
          <div ref="listEl" class="messages" @scroll.passive="onMessagesScroll">
          <div v-if="loading" class="empty">{{ tt('chat.common.loading', '加载中…') }}</div>
          <div
            v-for="marker in markersAtZero"
            :key="marker.key"
            class="delegation-divider"
            :class="markerClass(marker)"
            role="separator"
          >
            <span class="delegation-divider__line" />
            <span class="delegation-divider__body">
              <strong>{{ markerTitle(marker) }}</strong>
              <span>{{ markerMeta(marker) }}</span>
            </span>
            <span class="delegation-divider__line" />
          </div>
          <template v-for="message in messages" :key="message.id">
          <div
            class="bubble-row"
            :class="isMine(message) ? 'is-user' : 'is-bot'"
          >
            <ChatAvatar
              :src="messageAvatarSrc(message)"
              :participant-id="messageAvatarId(message)"
              :name="isMine(message) ? tt('chat.common.me', '我') : (activeConversation.peerName || activeConversation.botName)"
              :reload-key="avatarEpoch"
            />
            <div v-if="message.deliveryStatus === 'draft'" class="draft-card">
              <div class="draft-card__head">
                <span>{{ tt('chat.draft.pending', 'AI 草稿 · 待确认') }}</span>
                <span v-if="message.draftExpiresAt" class="muted">{{ tt('chat.draft.expires', '{time} 过期', { time: formatTime(message.draftExpiresAt) }) }}</span>
              </div>
              <textarea
                v-if="draftEditingId === message.id"
                v-model="draftEditContent"
                class="draft-card__edit"
                rows="3"
              />
              <p v-else class="draft-card__text">{{ message.content }}</p>
              <div class="draft-card__actions">
                <button v-if="draftEditingId === message.id" class="mini-btn" type="button" @click="saveDraft(message)">{{ tt('chat.common.save', '保存') }}</button>
                <button v-else class="mini-btn" type="button" @click="startEditDraft(message)">{{ tt('chat.common.edit', '编辑') }}</button>
                <button class="send-mini" type="button" :disabled="busy || remoteBusy" @click="sendDraftMessage(message)">{{ tt('chat.common.send', '发送') }}</button>
                <button class="mini-btn" type="button" @click="discardDraftMessage(message)">{{ tt('chat.draft.discard', '丢弃') }}</button>
              </div>
            </div>
            <div v-else-if="isImageMessage(message)" class="image-card">
              <div class="image-card__head">
                <span>{{ message.generatedBy === 'AI' ? tt('chat.image.aiImage', 'AI 配图') : tt('chat.common.image', '图片') }}</span>
                <span v-if="message.generatedBy === 'AI'" class="ai-badge">{{ tt('chat.image.aiGenerated', 'AI 生成') }}</span>
                <span class="image-state">{{ message.imageStatus || (message.status === 'failed' ? 'failed' : 'running') }}</span>
              </div>
              <ChatImage
                v-if="imageAttachment(message)"
                :attachment-id="imageAttachment(message)!"
                :alt="message.content"
              />
              <div v-else class="image-generating">
                <div class="progress"><i :style="{ width: `${message.imageProgress ?? 0}%` }" /></div>
                <span>{{ message.imageProgress ?? 0 }}% · {{ message.imageStatus || 'queued' }}</span>
              </div>
              <p class="image-card__prompt">{{ message.content }}</p>
              <p v-if="message.errorMessage" class="bubble__error">{{ message.errorMessage }}</p>
              <div class="image-card__actions">
                <button
                  v-if="message.imageStatus === 'queued' || message.imageStatus === 'running'"
                  class="mini-btn"
                  type="button"
                  @click="refreshMessages"
                >{{ tt('chat.image.refresh', '刷新状态') }}</button>
                <button
                  v-if="message.imageStatus === 'queued' || message.imageStatus === 'running'"
                  class="mini-btn"
                  type="button"
                  @click="cancelImage(message)"
                >{{ tt('chat.common.cancel', '取消') }}</button>
                <button
                  v-if="message.imageStatus === 'failed' || message.imageStatus === 'cancelled'"
                  class="mini-btn"
                  type="button"
                  @click="regenerateImage(message)"
                >{{ tt('chat.image.regenerate', '重新生成') }}</button>
              </div>
            </div>
            <div v-else class="bubble" :class="{ failed: message.status === 'failed', streaming: message.status === 'streaming' }">
              <VoicePlayer
                v-if="audioIds(message).length"
                :attachment-ids="audioIds(message)"
                :auto-play="autoPlayMessageId === message.id"
                :allow-download="allowVoiceDownload"
                :ref="(instance) => setVoicePlayerRef(message.id, instance)"
                @ended="onVoiceEnded(message)"
                @autoplay-blocked="onVoiceAutoplayBlocked"
                @interacted="onVoiceInteracted(message)"
              />
              <div v-if="message.content && rawMessageId !== message.id" class="message-text" dir="auto">
                <ChatMarkdown
                  :content="message.content"
                  :streaming="message.status === 'streaming'"
                  :tone="isMine(message) ? 'user' : 'assistant'"
                />
              </div>
              <pre v-else-if="message.content" class="bubble__raw" dir="auto">{{ message.content }}</pre>
              <p v-else class="bubble__text">{{ message.status === 'streaming' ? tt('chat.msg.generating', '正在生成…') : '' }}</p>
              <div v-if="translationOf(message)" class="translation-block">
                <div class="translation-label">
                  <span>{{ translationLabel(translationOf(message)!.targetLanguage) }}</span>
                  <span v-if="translationOf(message)!.status === 'PENDING'">{{ tt('chat.translation.pending', '翻译中…') }}</span>
                  <span v-else-if="translationOf(message)!.status === 'FAILED'">{{ tt('chat.translation.failed', '翻译失败') }}</span>
                  <button
                    v-if="isMine(message) || !translationExpanded(message)"
                    class="msg-action"
                    type="button"
                    @click.stop="toggleTranslation(message)"
                  >{{ translationExpanded(message) ? tt('chat.translation.collapse', '收起译文') : tt('chat.translation.expand', '展开译文') }}</button>
                  <button
                    v-if="translationOf(message)!.status === 'READY'"
                    class="msg-action"
                    type="button"
                    @click.stop="readTranslation(message)"
                  >{{ tt('chat.translation.read', '朗读译文') }}</button>
                  <button
                    v-if="translationOf(message)!.status === 'READY'"
                    class="msg-action translation-copy"
                    type="button"
                    :aria-label="copiedTranslationKey === `${message.id}:${translationOf(message)!.targetLanguage}` ? tt('chat.translation.copied', '译文已复制') : tt('chat.translation.copy', '复制译文')"
                    @click.stop="copyTranslation(message)"
                  >
                    <PhCheck v-if="copiedTranslationKey === `${message.id}:${translationOf(message)!.targetLanguage}`" :size="12" />
                    <PhCopy v-else :size="12" />
                    {{ copiedTranslationKey === `${message.id}:${translationOf(message)!.targetLanguage}` ? tt('chat.translation.copied', '译文已复制') : tt('chat.translation.copy', '复制译文') }}
                  </button>
                </div>
                <div
                  v-if="translationOf(message)!.status === 'READY' && translationExpanded(message)"
                  class="translation-text"
                  dir="auto"
                >
                  <ChatMarkdown
                    :content="translationOf(message)!.content"
                    :tone="isMine(message) ? 'user' : 'assistant'"
                  />
                </div>
                <button
                  v-if="translationOf(message)!.status === 'FAILED'"
                  class="mini-btn"
                  type="button"
                  @click="retryTranslation(message)"
                >{{ tt('chat.translation.retry', '重试翻译') }}</button>
              </div>
              <p v-if="message.errorMessage" class="bubble__error">{{ message.errorMessage }}</p>
              <button
                v-if="message.status === 'failed' && message.role === 'assistant'"
                class="mini-btn retry-btn"
                type="button"
                :disabled="busy || remoteBusy"
                @click="retryAssistant(message)"
              >{{ tt('chat.common.retry', '重试') }}</button>
              <p class="bubble__meta">
                {{ isMine(message) ? tt('chat.common.me', '我') : (activeConversation.peerName || activeConversation.botName) }}
                <span v-if="message.language" class="lang-badge">{{ translationLabel(message.language) }}</span>
                <span
                  v-if="message.delegationId"
                  class="ai-badge ai-badge--delegation"
                  :title="delegationBadgeTitle(message)"
                >{{ tt('chat.delegation.ai', 'AI 托管') }}</span>
                <span
                  v-else-if="message.generatedBy === 'AI' && message.deliveryStatus === 'sent'"
                  class="ai-badge"
                >{{ tt('chat.image.aiGenerated', 'AI 生成') }}</span>
                <span v-if="isHuman && isMine(message) && message.role === 'user'">
                  · {{ activeConversation.peerLastReadSeq >= message.seq ? tt('chat.msg.read', '已读') : tt('chat.msg.unread', '未读') }}
                </span>
                <span v-if="isHuman && hasVoice(message)" class="voice-state">
                  · {{ voicePlayed(message) ? tt('chat.voice.played', '已播放') : tt('chat.voice.notPlayed', '未播放') }}
                </span>
                <span v-if="message.model"> · {{ message.model }}</span>
                <span v-if="message.createdAt"> · {{ formatTime(message.createdAt) }}</span>
                <span v-if="message.content && message.status !== 'streaming'" class="msg-actions">
                  <button class="msg-action" type="button" @click.stop="toggleRaw(message)">
                    {{ rawMessageId === message.id ? tt('chat.msg.rendered', '渲染') : tt('chat.msg.raw', '原文') }}
                  </button>
                  <button
                    v-if="!translationOf(message)"
                    class="msg-action"
                    type="button"
                    @click.stop="retryTranslation(message)"
                  >{{ tt('chat.translation.translate', '翻译') }}</button>
                  <button class="msg-action" type="button" @click.stop="copyMessage(message)">
                    <PhCheck v-if="copiedMessageId === message.id" :size="12" />
                    <PhCopy v-else :size="12" />
                    {{ copiedMessageId === message.id ? tt('chat.common.copied', '已复制') : (translationOf(message) ? tt('chat.common.copySource', '复制原文') : tt('chat.common.copy', '复制')) }}
                  </button>
                </span>
                <ReadAloudButton
                  v-if="canRead(message)"
                  :conversation-id="activeId ?? ''"
                  :message-id="message.id"
                  :text="readableText(message)"
                  :voice-id="voiceFor(message)"
                  :speed="speechSpeed"
                  @start="onReadStart(message)"
                  @segment="onReadSegment(message, $event)"
                  @finished="onReadFinished(message)"
                  @error="errorText = $event"
                />
              </p>
            </div>
          </div>
          <div
            v-for="marker in markersAfter(message.seq)"
            :key="marker.key"
            class="delegation-divider"
            :class="markerClass(marker)"
            role="separator"
          >
            <span class="delegation-divider__line" />
            <span class="delegation-divider__body">
              <strong>{{ markerTitle(marker) }}</strong>
              <span>{{ markerMeta(marker) }}</span>
            </span>
            <span class="delegation-divider__line" />
          </div>
          </template>
          <div v-if="voiceUploading" class="typing">
            <PhRobot v-if="!isHuman" :size="16" />
            <span>{{ tt('chat.typing.transcribing', '语音转写中…') }}</span>
          </div>
          <div v-else-if="turnRetry" class="typing typing--retry">
            <PhRobot :size="16" />
            <span>{{ tt('chat.typing.retrying', '网络波动，正在重试 {attempt}/{max}…', { attempt: turnRetry.attempt, max: turnRetry.maxAttempts }) }}</span>
          </div>
          <div v-else-if="busy" class="typing">
            <PhRobot :size="16" />
            <span>{{ tt('chat.typing.thinking', '{name} 正在思考…', { name: activeConversation.botName }) }}</span>
          </div>
          <div v-else-if="remoteBusy" class="typing">
            <PhRobot :size="16" />
            <span>{{ tt('chat.typing.otherTab', '另一个标签页正在回复…') }}</span>
          </div>
          </div>
          <button v-if="newMessages" class="new-messages" type="button" @click="jumpToLatest">
            <PhArrowDown :size="14" weight="bold" />
            {{ tt('chat.newMessages', '有新消息') }}
          </button>
        </div>

        <div v-if="delegation" class="delegation-banner">
          <span>{{ delegation.mine
            ? (isHuman ? tt('chat.delegation.banner.mineActive', 'AI 托管中')
              : delegation.usedTurns === 0 ? tt('chat.delegation.banner.standby', 'AI 托管待命：等待你发送消息') : tt('chat.delegation.banner.demo', 'AI 自动对话演示中'))
            : tt('chat.delegation.banner.peer', '对方已开启 AI 托管') }}</span>
          <span>{{ tt('chat.delegation.banner.remaining', '剩余 {n} 次 · 到期 {time}', { n: Math.max(0, delegation.maxTurns - delegation.usedTurns), time: formatTime(delegation.expiresAt) }) }}</span>
          <button v-if="delegation.mine" class="mini-btn" type="button" @click="endDelegation">{{ tt('chat.delegation.takeOverBtn', '接管') }}</button>
        </div>
        <p v-if="turnErrorText || errorText" class="error-line">{{ turnErrorText || errorText }}</p>
        <p v-if="delegationNotice" class="delegation-notice">{{ delegationNotice }}</p>
        <p v-if="queued" class="queue-line">{{ tt('chat.queue', '已排队：{content}', { content: queued.content }) }}</p>
        <div v-if="manualPlaybackId || activeAutoVoiceId || voiceQueue.length || autoReaderActive" class="playback-bar">
          <span>{{ playbackPaused ? tt('chat.playback.paused', '语音已暂停') : tt('chat.playback.playing', '语音播放中') }}</span>
          <span v-if="voiceQueue.length" class="muted">{{ tt('chat.playback.queue', '队列 {n} 条', { n: voiceQueue.length }) }}</span>
          <button class="mini-btn" type="button" @click="playbackPaused ? resumePlayback() : pausePlayback()">
            {{ playbackPaused ? tt('chat.playback.resume', '继续') : tt('chat.playback.pause', '暂停') }}
          </button>
          <button class="mini-btn" type="button" @click="stopCurrentPlayback">{{ tt('chat.playback.stopCurrent', '停止当前') }}</button>
          <button class="mini-btn" type="button" @click="stopAllPlayback">{{ tt('chat.playback.stopAll', '全部停止') }}</button>
        </div>

        <div v-if="delegationHistoryOpen" class="delegation-modal" @click.self="delegationHistoryOpen = false">
          <div class="delegation-dialog delegation-history-dialog">
            <div class="card__head">
              <h2>{{ tt('chat.delegation.historyTitle', 'AI 托管记录') }}</h2>
              <button class="mini-btn" type="button" @click="delegationHistoryOpen = false">{{ tt('chat.common.close', '关闭') }}</button>
            </div>
            <p v-if="!delegationHistory.length" class="empty">{{ tt('chat.delegation.noHistory', '还没有托管记录') }}</p>
            <div v-else class="delegation-history">
              <div
                v-for="row in delegationHistory"
                :key="row.id"
                class="delegation-history__row"
                :class="{ active: row.status === 'ACTIVE', failed: row.status === 'FAILED' }"
              >
                <div class="delegation-history__title">
                  <strong>{{ row.mine ? tt('chat.delegation.me', '我') : tt('chat.delegation.other', '对方') }} · {{ delegationModeLabel(row) }}</strong>
                  <span>{{ row.status === 'ACTIVE' ? tt('chat.delegation.inProgress', '进行中') : delegationStatusText(row) }}</span>
                </div>
                <div class="delegation-history__meta">
                  {{ formatTime(row.startedAt) }} – {{ row.endedAt ? formatTime(row.endedAt) : tt('chat.delegation.inProgress', '进行中') }}
                  · {{ tt('chat.delegation.turns', '{used}/{max} 轮', { used: row.usedTurns, max: row.maxTurns }) }}
                </div>
                <p v-if="row.endReason || row.lastError" class="delegation-history__reason">
                  {{ row.endReason || row.lastError }}
                </p>
              </div>
            </div>
          </div>
        </div>

        <div v-if="delegationOpen" class="delegation-modal">
          <div class="delegation-dialog">
            <div class="image-panel__head">
              <strong>{{ isHuman ? tt('chat.delegationOpen.title', '开启 AI 托管') : tt('chat.delegationOpen.titleDemo', '开启 AI 自动对话演示') }}</strong>
              <span class="muted">{{ tt('chat.delegationOpen.scope', '仅当前会话 · 仅文本 · 自动发送') }}</span>
            </div>
            <p class="muted">{{ isHuman
              ? tt('chat.delegationOpen.humanHint', '托管期间对方会看到“AI 托管”标识；你发送消息或点击接管会立即停止。')
              : tt('chat.delegationOpen.demoHint', '开启后先发送一条消息开始；之后机器人回复后 AI 自动接续，最多 30 分钟或 10 轮（硬上限 60 分钟/20 轮），可随时停止。') }}</p>
            <label>{{ tt('chat.delegationOpen.duration', '时长') }}
              <select v-model.number="delegationDuration" class="select">
                <option v-if="!isHuman" :value="15">{{ tt('chat.delegationOpen.minutes', '{n} 分钟', { n: 15 }) }}</option>
                <option v-if="!isHuman" :value="30">{{ tt('chat.delegationOpen.minutes', '{n} 分钟', { n: 30 }) }}</option>
                <option v-if="!isHuman" :value="45">{{ tt('chat.delegationOpen.minutes', '{n} 分钟', { n: 45 }) }}</option>
                <option v-if="!isHuman" :value="60">{{ tt('chat.delegationOpen.minutes', '{n} 分钟', { n: 60 }) }}</option>
                <option v-if="isHuman" :value="30">{{ tt('chat.delegationOpen.minutes', '{n} 分钟', { n: 30 }) }}</option>
                <option v-if="isHuman" :value="60">{{ tt('chat.delegationOpen.minutes', '{n} 分钟', { n: 60 }) }}</option>
                <option v-if="isHuman" :value="120">{{ tt('chat.delegationOpen.minutes', '{n} 分钟', { n: 120 }) }}</option>
              </select>
            </label>
            <label>{{ tt('chat.delegationOpen.maxTurns', '最大代答轮次') }}
              <input v-model.number="delegationMaxTurns" type="number" min="1" max="20" />
            </label>
            <label>{{ tt('chat.delegationOpen.style', '托管说话风格') }}
              <select v-model="delegationStyle" class="select">
                <option value="CONCISE">{{ tt('chat.delegationOpen.styleConcise', '简洁直接') }}</option>
                <option value="PROFESSIONAL">{{ tt('chat.delegationOpen.styleProfessional', '专业克制') }}</option>
                <option value="CASUAL">{{ tt('chat.delegationOpen.styleCasual', '轻松口语') }}</option>
              </select>
            </label>
            <label>{{ tt('chat.delegationOpen.maxChars', '单条最大字数') }}
              <input v-model.number="delegationMaxChars" type="number" min="20" max="500" />
            </label>
            <textarea
              v-model="delegationPersona"
              class="delegation-persona"
              rows="3"
              :placeholder="tt('chat.delegationOpen.personaPlaceholder', '托管人设/习惯（可选）：例如 说话简短直接，像同事，不写长报告')"
            />
            <div class="composer__row">
              <button class="send-btn" type="button" :disabled="delegationBusy" @click="beginDelegation">
                {{ delegationBusy ? tt('chat.delegationOpen.opening', '开启中…') : tt('chat.delegationOpen.confirm', '确认开启') }}
              </button>
              <button class="mini-btn" type="button" @click="delegationOpen = false">{{ tt('chat.common.cancel', '取消') }}</button>
            </div>
          </div>
        </div>

        <footer class="composer">
          <div class="composer__main">
            <div v-if="draftPanelOpen" class="draft-panel">
              <div class="image-panel__head">
                <strong>{{ tt('chat.composer.aiDraft', 'AI 代写') }}</strong>
                <span class="muted">{{ tt('chat.composer.aiDraftHint', '生成一条“我”要发送的消息，不会自动发送') }}</span>
              </div>
              <textarea
                v-model="draftIntent"
                class="draft-card__edit"
                rows="2"
                :placeholder="tt('chat.composer.draftPlaceholder', '我想表达：例如 请他给出三条合同风险建议')"
              />
              <div class="image-panel__row">
                <select v-model="draftStyle" class="select draft-style">
                  <option value="CONCISE">{{ tt('chat.composer.styleConcise', '简洁') }}</option>
                  <option value="FORMAL">{{ tt('chat.composer.styleFormal', '正式') }}</option>
                  <option value="CASUAL">{{ tt('chat.composer.styleCasual', '口语') }}</option>
                </select>
                <button class="send-btn" type="button" :disabled="!draftIntent.trim() || draftLoading" @click="generateDraft">
                  {{ draftLoading ? tt('chat.composer.draftLoading', '草稿生成中…') : tt('chat.composer.generateDraft', '生成草稿') }}
                </button>
                <button class="mini-btn" type="button" @click="draftPanelOpen = false">{{ tt('chat.common.cancel', '取消') }}</button>
              </div>
            </div>
            <div v-if="imagePromptOpen" class="image-panel">
              <div class="image-panel__head">
                <strong>{{ tt('chat.composer.generateImage', '生成配图') }}</strong>
                <span class="muted">{{ tt('chat.composer.imageHint', 'AI 建议，可编辑') }}</span>
              </div>
              <textarea
                v-model="imagePrompt"
                class="image-panel__prompt"
                rows="3"
                :placeholder="tt('chat.composer.imagePromptPlaceholder', '图片提示词')"
              />
              <div class="image-panel__row">
                <input v-model="imageHint" class="image-panel__hint" :placeholder="tt('chat.composer.imageExtraPlaceholder', '补充要求（可选）')" />
                <button class="mini-btn" type="button" :disabled="imageLoading" @click="refreshImagePrompt">
                  {{ imageLoading ? tt('chat.composer.generating', '生成中…') : tt('chat.composer.aiRewrite', 'AI 重拟') }}
                </button>
                <button class="send-btn" type="button" :disabled="!imagePrompt.trim() || imageSubmitting" @click="submitImage">
                  {{ imageSubmitting ? tt('chat.composer.submitting', '提交中…') : tt('chat.composer.submitImage', '生成图片') }}
                </button>
                <button class="mini-btn" type="button" @click="imagePromptOpen = false">{{ tt('chat.common.cancel', '取消') }}</button>
              </div>
            </div>
            <div class="composer__modes">
              <select v-model="messageLanguage" class="select lang-select" :title="tt('chat.composer.langTitle', '我使用的语言')">
                <option value="auto">{{ tt('chat.composer.autoDetect', '自动识别') }}</option>
                <option value="zh-CN">{{ tt('chat.lang.zh', '中文') }}</option>
                <option value="en-US">English</option>
                <option value="ja-JP">日本語</option>
              </select>
              <button class="mode-btn" :class="{ active: mode === 'text' }" type="button" @click="toggleMode('text')">{{ tt('chat.composer.text', '文本') }}</button>
              <button class="mode-btn" :class="{ active: mode === 'voice' }" type="button" @click="toggleMode('voice')">{{ tt('chat.composer.voice', '语音') }}</button>
              <label v-if="!isHuman && mode === 'voice'" class="voice-reply">
                <input v-model="voiceReply" type="checkbox" />
                {{ tt('chat.composer.voiceReply', '语音回复') }}
              </label>
              <button v-if="!isHuman" class="mode-btn image-btn" type="button" @click="draftPanelOpen = true">{{ tt('chat.composer.aiDraft', 'AI 代写') }}</button>
              <button
                class="mode-btn image-btn"
                type="button"
                :disabled="!imageAvailable"
                :title="imageAvailable ? tt('chat.composer.generateImage', '生成配图') : capabilityTitle('imagegen')"
                @click="openImagePanel"
              >{{ tt('chat.composer.image', '配图') }}</button>
            </div>
            <div v-if="mode === 'text' && dictationOpen" class="dictation-panel">
              <div class="dictation-panel__head">
                <strong>{{ tt('chat.composer.dictation', '语音听写') }}</strong>
                <span class="muted">{{ tt('chat.composer.dictationHint', '录完转写后插入输入框，不会自动发送') }}</span>
              </div>
              <VoiceRecorder @recorded="onDictationRecorded" @cancelled="dictationOpen = false" />
              <div class="dictation-panel__actions">
                <span v-if="dictating" class="muted">{{ tt('chat.composer.transcribing', '转写中…') }}</span>
                <button v-else class="mini-btn" type="button" @click="dictationOpen = false">{{ tt('chat.common.close', '关闭') }}</button>
              </div>
            </div>
            <MarkdownToolbar
              v-if="mode === 'text'"
              :preview="previewMode"
              @insert="insertMarkdown"
              @toggle-preview="togglePreview"
            />
            <div v-if="mode === 'text'" class="composer__row">
              <div v-if="previewMode" class="composer__preview">
                <ChatMarkdown v-if="input.trim()" :content="input" />
                <p v-else class="muted">{{ tt('chat.composer.previewEmpty', '暂无预览内容') }}</p>
              </div>
              <textarea
                v-else
                ref="composerInput"
                v-model="input"
                class="composer__input"
                rows="2"
                :placeholder="tt('chat.composer.inputPlaceholder', '输入消息，支持 Markdown；Enter 发送，Shift + Enter 换行')"
                @keydown="onKeydown"
              />
              <button v-if="isHuman" class="mini-btn" type="button" :disabled="imageUploading" @click="pickImage">
                {{ imageUploading ? tt('chat.composer.uploading', '上传中…') : tt('chat.composer.image', '图片') }}
              </button>
              <button
                v-if="!dictationOpen"
                class="mini-btn dictation-btn"
                type="button"
                :disabled="dictating || !asrAvailable"
                :title="asrAvailable ? tt('chat.composer.dictation', '语音听写') : tt('chat.composer.asrUnavailable', 'ASR 服务不可用')"
                @click="openDictation"
              >
                <PhMicrophone :size="14" />
                {{ dictating ? tt('chat.composer.transcribing', '转写中…') : tt('chat.composer.dictate', '听写') }}
              </button>
              <input ref="imageInput" type="file" accept="image/jpeg,image/png" hidden @change="onImageSelected" />
              <button class="send-btn" type="button" :disabled="!canSend" @click="send">
                <PhPaperPlaneTilt :size="18" weight="fill" />
                {{ tt('chat.composer.send', '发送') }}
              </button>
            </div>
            <VoiceRecorder v-else hold-to-send @recorded="onVoiceRecorded" @cancelled="errorText = ''" />
          </div>
        </footer>
      </template>

      <div v-else class="welcome">
        <PhChatCircleDots :size="42" weight="duotone" />
        <h2>{{ tt('chat.welcome.title', '开始一段多模态对话') }}</h2>
        <p>{{ tt('chat.welcome.desc', '选择角色后新建会话。M0.0 先跑通文本、流式与历史恢复。') }}</p>
        <button class="send-btn" type="button" @click="newConversation">{{ tt('chat.welcome.new', '新建会话') }}</button>
      </div>
    </main>
  </section>
</template>

<style scoped>
.chat-page {
  display: grid;
  grid-template-columns: var(--chat-side-width, 320px) 5px minmax(0, 1fr);
  height: calc(100vh - var(--header-height) - 48px);
  min-height: 520px;
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  overflow: hidden;
  background: var(--bg-surface);
}
.chat-side {
  display: flex;
  flex-direction: column;
  border-right: 1px solid var(--border);
  background: var(--bg-muted);
  min-height: 0;
  min-width: 0;
  overflow: hidden;
}
.chat-resizer {
  width: 5px;
  cursor: col-resize;
  background: transparent;
  border: 0;
  padding: 0;
  touch-action: none;
  transition: background .15s ease;
}
.chat-resizer:hover, .chat-resizer:focus-visible, .is-resizing-side .chat-resizer {
  background: var(--color-primary);
  outline: none;
}
.chat-side__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4);
  border-bottom: 1px solid var(--border);
}
.chat-side__title {
  margin: 0;
  font-size: var(--fs-h2);
}
.chat-side__sub,
.muted {
  color: var(--text-tertiary);
  font-size: var(--fs-small);
}
.chat-side__roles {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--border);
  min-width: 0;
  overflow: hidden;
}
.role-create-row { display: flex; align-items: center; gap: var(--space-2); min-width: 0; width: 100%; }
.role-create-row .select { flex: 1 1 0; min-width: 0; width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.role-create { flex: 0 0 32px; }
.empty-cleanup-link {
  align-self: flex-end;
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  font-size: 11px;
  cursor: pointer;
  padding: 0;
}
.empty-cleanup-link:hover { color: var(--color-primary); }
.side-links { display: flex; justify-content: flex-end; gap: var(--space-3); }
.deleted-panel {
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-sunken);
  padding: var(--space-2);
}
.deleted-panel__head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); }
.deleted-list { display: flex; flex-direction: column; gap: var(--space-1); margin-top: var(--space-2); max-height: 180px; overflow: auto; }
.deleted-item { display: grid; grid-template-columns: minmax(0, 1fr) auto auto; align-items: center; gap: var(--space-2); font-size: var(--fs-small); }
.deleted-item__title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.deleted-item__meta { color: var(--text-tertiary); font-size: 11px; }
.empty-cleanup { display: flex; align-items: center; flex-wrap: wrap; gap: var(--space-1); font-size: 11px; color: var(--text-secondary); }
.field-label {
  color: var(--text-secondary);
  font-size: var(--fs-small);
  white-space: nowrap;
}
.select {
  flex: 1;
  height: 32px;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
}
.chat-side__list {
  flex: 1;
  overflow: auto;
  padding: var(--space-2);
  min-width: 0;
}
.conv-row { position: relative; }
.conv {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding-right: 26px;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  padding: var(--space-2);
  background: transparent;
  color: var(--text-primary);
  text-align: left;
  cursor: pointer;
}
.conv:hover { background: var(--bg-hover); }
.conv-row.active .conv { background: var(--bg-surface); border-color: var(--border); }
.conv-menu-btn {
  position: absolute;
  right: 4px;
  top: 50%;
  transform: translateY(-50%);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-tertiary);
  cursor: pointer;
  opacity: 0;
}
.conv-row:hover .conv-menu-btn, .conv-menu-btn:focus-visible, .conv-row.menu .conv-menu-btn { opacity: 1; }
.conv-menu-btn:hover { background: var(--bg-hover); color: var(--text-primary); }
.conv-menu {
  position: absolute;
  right: 4px;
  top: 36px;
  z-index: 8;
  min-width: 112px;
  padding: var(--space-1);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  box-shadow: var(--shadow-md, 0 4px 14px rgba(0, 0, 0, 0.12));
}
.conv-menu__item { display: block; width: 100%; border: none; border-radius: var(--radius-sm); padding: 7px 9px; background: transparent; color: var(--text-primary); text-align: left; font-size: var(--fs-small); cursor: pointer; }
.conv-menu__item:hover { background: var(--bg-hover); }
.conv-menu__item.danger, .danger { color: var(--color-danger); }
.undo-toast {
  position: fixed;
  left: 20px;
  bottom: 20px;
  z-index: 20;
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-secondary);
  box-shadow: var(--shadow-md, 0 4px 14px rgba(0, 0, 0, 0.12));
  font-size: var(--fs-small);
}
.undo-toast button { border: none; background: transparent; color: var(--color-primary); font-weight: var(--fw-semibold); cursor: pointer; }
.conv__main { display: flex; flex-direction: column; min-width: 0; flex: 1; }
.conv__title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: var(--fw-medium);
}
.conv__meta { color: var(--text-tertiary); font-size: 11px; }
.avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  flex: 0 0 30px;
  border-radius: 50%;
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-weight: var(--fw-semibold);
}
.avatar--lg { width: 38px; height: 38px; flex-basis: 38px; }
.chat-main { display: flex; flex-direction: column; min-height: 0; }
.chat-head {
  position: relative;
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--border);
}
.chat-head__text { display: flex; flex-direction: column; }
.stream-state {
  margin-left: auto;
  font-size: 11px;
  color: var(--color-warning);
}
.stream-state.online { color: var(--color-success); }
.stream-state.reconnecting { color: var(--color-warning); }
.stream-state.offline { color: var(--text-tertiary); }
.stream-state.notice { color: var(--color-success); }
.speech-settings-wrap { position: relative; }
.speech-settings {
  position: absolute;
  top: 34px;
  right: 0;
  z-index: 5;
  width: 220px;
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  box-shadow: var(--shadow-md, 0 4px 14px rgba(0, 0, 0, 0.12));
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.speech-settings label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: var(--fs-small);
  color: var(--text-secondary);
}
.speech-settings .select { flex: 1; min-width: 0; }
.speech-settings input[type="range"] { flex: 1; min-width: 0; }
.speech-settings .mono { width: 34px; text-align: right; }
.speech-toggle { justify-content: flex-start !important; }
.speech-toggle input { margin: 0; }
.voice-state { color: var(--text-tertiary); }
.delegation-banner { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-2) var(--space-4); border-top: 1px solid var(--border); background: var(--color-primary-soft); color: var(--color-primary); font-size: var(--fs-small); }
.delegation-divider { display: flex; align-items: center; gap: var(--space-2); width: 100%; padding: var(--space-1) 0; color: var(--text-secondary); font-size: var(--fs-tiny); }
.delegation-divider__line { flex: 1; height: 1px; background: var(--border); }
.delegation-divider__body { display: flex; flex-direction: column; align-items: center; gap: 1px; text-align: center; }
.delegation-divider__body strong { color: var(--text-secondary); font-weight: 600; }
.delegation-divider.start .delegation-divider__body strong { color: var(--color-primary); }
.delegation-divider.failed .delegation-divider__body strong { color: var(--color-danger); }
.delegation-history-dialog { width: min(640px, calc(100vw - 32px)); max-height: calc(100vh - 48px); }
.delegation-history { display: flex; flex-direction: column; gap: var(--space-2); overflow: auto; }
.delegation-history__row { padding: var(--space-2) var(--space-3); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); }
.delegation-history__row.active { border-color: var(--color-primary); background: var(--color-primary-soft); }
.delegation-history__row.failed { border-color: var(--color-danger); }
.delegation-history__title { display: flex; justify-content: space-between; gap: var(--space-2); font-size: var(--fs-small); }
.delegation-history__meta { margin-top: 2px; color: var(--text-secondary); font-size: var(--fs-tiny); }
.delegation-history__reason { margin: var(--space-1) 0 0; color: var(--text-secondary); font-size: var(--fs-small); }
.delegation-banner .mini-btn { margin-left: auto; }
.delegation-notice { margin: 0 var(--space-4) var(--space-2); color: var(--color-primary); font-size: var(--fs-small); }
.delegation-modal { position: fixed; inset: 0; z-index: 20; display: flex; align-items: center; justify-content: center; background: rgba(0, 0, 0, .35); }
.delegation-dialog { width: min(420px, calc(100vw - 32px)); display: flex; flex-direction: column; gap: var(--space-2); padding: var(--space-4); border-radius: var(--radius-lg); background: var(--bg-surface); box-shadow: var(--shadow-lg, 0 12px 36px rgba(0,0,0,.2)); }
.delegation-dialog label { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); font-size: var(--fs-small); color: var(--text-secondary); }
.delegation-dialog label input, .delegation-dialog label .select { flex: 1; min-width: 0; height: 32px; padding: 0 var(--space-2); border: 1px solid var(--border); border-radius: var(--radius-md); background: var(--bg-surface); color: var(--text-primary); }
.delegation-persona { width: 100%; resize: vertical; border: 1px solid var(--border); border-radius: var(--radius-md); padding: var(--space-2); font: inherit; color: var(--text-primary); background: var(--bg-surface); }
.playback-bar {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-4);
  border-top: 1px solid var(--border);
  background: var(--bg-muted);
  color: var(--text-secondary);
  font-size: var(--fs-small);
}
.playback-bar .muted { margin-right: auto; }
.messages-wrap { position: relative; flex: 1; min-height: 0; display: flex; }
.messages { flex: 1; overflow: auto; padding: var(--space-5); display: flex; flex-direction: column; gap: var(--space-4); }
.new-messages {
  position: absolute;
  left: 50%;
  bottom: var(--space-3);
  transform: translateX(-50%);
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 30px;
  padding: 0 var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-full);
  background: var(--bg-surface);
  color: var(--color-primary);
  box-shadow: var(--shadow-md, 0 4px 14px rgba(0, 0, 0, 0.12));
  font: inherit;
  font-size: var(--fs-small);
  cursor: pointer;
  z-index: 2;
}
.bubble-row { display: flex; align-items: flex-start; gap: var(--space-2); }
.bubble-row.is-user { flex-direction: row-reverse; }
.bubble {
  max-width: min(680px, 78%);
  padding: var(--space-3) var(--space-4);
  border-radius: var(--radius-lg);
  background: var(--bg-muted);
  border: 1px solid var(--border);
}
.is-user .bubble { background: var(--color-primary); color: var(--color-text-inverse); border-color: transparent; }
.bubble.failed { border-color: var(--color-danger); }
.bubble.streaming { border-style: dashed; }
.retry-btn { margin: 0 0 var(--space-2); }
.lang-toggle { display: inline-flex; align-items: center; gap: 3px; font-size: var(--fs-tiny); color: var(--text-secondary); }
.lang-select { width: 76px; height: 30px; font-size: var(--fs-tiny); }
.translation-block { margin-top: var(--space-2); padding-top: var(--space-2); border-top: 1px dashed var(--border); color: var(--text-secondary); font-size: var(--fs-small); }
.translation-label { display: flex; align-items: center; gap: var(--space-1); margin-bottom: var(--space-1); color: var(--text-tertiary, var(--text-secondary)); font-size: var(--fs-tiny); }
.translation-copy { margin-left: auto; }
.is-user .translation-block { color: rgba(255, 255, 255, 0.94); border-top-color: rgba(255, 255, 255, 0.28); }
.is-user .translation-label { color: rgba(255, 255, 255, 0.78); }
.is-user .translation-block :deep(.md) { color: inherit; }
.is-user .translation-block :deep(.md a) { color: #fff; text-decoration-color: rgba(255,255,255,.7); }
.cap-alert { border: 1px solid var(--color-danger); border-radius: var(--radius-sm); background: transparent; color: var(--color-danger); font-size: var(--fs-tiny); padding: 2px 6px; cursor: pointer; }
.avatar-settings { display: flex; flex-wrap: wrap; align-items: center; gap: var(--space-2); padding: var(--space-2) 0; border-top: 1px solid var(--border); font-size: var(--fs-small); color: var(--text-secondary); }
.avatar-url-input { flex: 1; min-width: 160px; height: 30px; }
.speech-persona { align-items: flex-start !important; }
.speech-persona textarea { width: 100%; min-height: 48px; resize: vertical; border: 1px solid var(--border); border-radius: var(--radius-sm); padding: var(--space-1) var(--space-2); background: var(--bg-surface); color: var(--text-primary); font: inherit; }
.ai-badge--delegation { cursor: help; }
.bubble__text { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; line-height: var(--lh-body); }
.message-text, .translation-text { unicode-bidi: plaintext; text-align: start; }
.bubble__raw {
  margin: 0;
  max-height: 360px;
  overflow: auto;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font-family: var(--font-mono, ui-monospace, SFMono-Regular, Menlo, monospace);
  font-size: 12px;
  line-height: 1.55;
}
.bubble__error { margin: var(--space-2) 0 0; color: var(--color-danger); font-size: var(--fs-small); }
.is-user .bubble__error { color: #fecaca; }
.lang-badge { padding: 0 5px; border-radius: 999px; background: var(--bg-sunken); color: var(--text-secondary); font-size: 10px; }
.is-user .lang-badge { background: rgba(255, 255, 255, 0.18); color: rgba(255, 255, 255, 0.9); }
.bubble__meta { margin: var(--space-2) 0 0; font-size: 11px; color: var(--text-tertiary); display: flex; align-items: center; flex-wrap: wrap; gap: 2px 4px; }
.is-user .bubble__meta { color: rgba(255, 255, 255, 0.75); }
.msg-actions { display: inline-flex; align-items: center; gap: 2px; margin-left: 2px; }
.msg-action {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  height: 20px;
  padding: 0 4px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: inherit;
  font: inherit;
  font-size: 11px;
  cursor: pointer;
}
.msg-action:hover { background: var(--bg-hover); }
.is-user .msg-action:hover { background: rgba(255, 255, 255, 0.16); }
.typing--retry { color: var(--color-warning); }
.typing { display: flex; align-items: center; gap: var(--space-2); color: var(--text-secondary); font-size: var(--fs-small); }
.draft-card {
  max-width: min(680px, 82%);
  padding: var(--space-3);
  border: 1px dashed var(--color-warning);
  border-radius: var(--radius-lg);
  background: var(--color-warning-soft);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.draft-card__head { display: flex; justify-content: space-between; gap: var(--space-2); font-size: var(--fs-small); color: var(--color-warning); }
.draft-card__text { margin: 0; white-space: pre-wrap; line-height: var(--lh-body); }
.draft-card__edit {
  width: 100%;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  padding: var(--space-2);
  font: inherit;
  color: var(--text-primary);
  background: var(--bg-surface);
  resize: vertical;
}
.draft-card__actions { display: flex; gap: var(--space-2); }
.draft-card__actions .send-mini {
  height: 26px;
  padding: 0 var(--space-2);
  border: none;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-text-inverse);
  font-size: var(--fs-small);
  cursor: pointer;
}
.draft-card__actions .send-mini:disabled { opacity: 0.45; cursor: not-allowed; }
.ai-badge { margin-left: 4px; padding: 0 4px; border-radius: var(--radius-sm); background: var(--color-accent-soft); color: var(--color-accent); font-size: 10px; }
.draft-panel {
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  padding: var(--space-3);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  background: var(--bg-muted);
}
.draft-style { flex: 0 0 96px; }
.image-card {
  max-width: min(680px, 82%);
  padding: var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  background: var(--bg-muted);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.image-card__head { display: flex; justify-content: space-between; font-size: var(--fs-small); color: var(--text-secondary); }
.image-state { color: var(--text-tertiary); }
.image-generating { display: flex; flex-direction: column; gap: 4px; min-height: 80px; justify-content: center; color: var(--text-tertiary); font-size: var(--fs-small); }
.progress { height: 6px; border-radius: 3px; background: var(--border); overflow: hidden; }
.progress i { display: block; height: 100%; background: var(--color-primary); transition: width 200ms; }
.image-card__prompt { margin: 0; color: var(--text-secondary); font-size: var(--fs-small); white-space: pre-wrap; }
.image-card__actions { display: flex; gap: var(--space-2); }
.mini-btn {
  height: 26px;
  padding: 0 var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--fs-small);
  cursor: pointer;
}
.image-panel {
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  padding: var(--space-3);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  background: var(--bg-muted);
}
.image-panel__head { display: flex; gap: var(--space-2); align-items: baseline; }
.image-panel__prompt, .image-panel__hint {
  width: 100%;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  padding: var(--space-2);
  font: inherit;
  color: var(--text-primary);
  background: var(--bg-surface);
  resize: vertical;
}
.image-panel__row { display: flex; gap: var(--space-2); align-items: center; }
.image-panel__hint { flex: 1; height: 32px; }
.image-btn { margin-left: var(--space-2); }
.image-btn:disabled { opacity: 0.45; cursor: not-allowed; }
.error-line { margin: 0 var(--space-4) var(--space-2); color: var(--color-danger); font-size: var(--fs-small); }
.queue-line { margin: 0 var(--space-4) var(--space-2); color: var(--color-warning); font-size: var(--fs-small); }
.composer {
  display: flex;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  border-top: 1px solid var(--border);
  background: var(--bg-surface);
}
.composer__main { width: 100%; display: flex; flex-direction: column; gap: var(--space-2); }
.composer__modes { display: flex; align-items: center; gap: var(--space-2); }
.composer__row { display: flex; gap: var(--space-2); min-width: 0; }
.dictation-panel {
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-muted);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.dictation-panel__head { display: flex; align-items: baseline; gap: var(--space-2); font-size: var(--fs-small); }
.dictation-panel__actions { display: flex; justify-content: flex-end; }
.dictation-btn { display: inline-flex; align-items: center; gap: 4px; }
.composer__preview {
  flex: 1;
  min-height: 60px;
  max-height: 220px;
  overflow: auto;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
}
.mode-btn {
  height: 26px;
  padding: 0 var(--space-2);
  border: 1px solid var(--border);
  border-radius: var(--radius-full);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--fs-small);
  cursor: pointer;
}
.mode-btn.active { border-color: var(--color-primary); color: var(--color-primary); background: var(--color-primary-soft); }
.voice-reply { display: inline-flex; align-items: center; gap: 4px; margin-left: auto; font-size: var(--fs-small); color: var(--text-secondary); }
.composer__input {
  flex: 1;
  resize: none;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  padding: var(--space-2) var(--space-3);
  font: inherit;
  color: var(--text-primary);
  background: var(--bg-surface);
}
.send-btn {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  height: 40px;
  padding: 0 var(--space-4);
  border: none;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-text-inverse);
  font-weight: var(--fw-medium);
  cursor: pointer;
}
.send-btn:disabled { opacity: 0.5; cursor: not-allowed; }
.head-actions { display: flex; gap: var(--space-2); }
.icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  cursor: pointer;
}
.empty { color: var(--text-tertiary); font-size: var(--fs-small); padding: var(--space-4); text-align: center; }
.welcome { margin: auto; display: flex; flex-direction: column; align-items: center; gap: var(--space-3); color: var(--text-secondary); padding: var(--space-8); text-align: center; }
.welcome h2 { margin: 0; color: var(--text-primary); }
.welcome p { margin: 0; max-width: 420px; }
.dot { width: 7px; height: 7px; border-radius: 50%; background: var(--color-success); flex: 0 0 7px; }
.human-panel { padding: var(--space-3) var(--space-4); border-bottom: 1px solid var(--border); display: flex; flex-direction: column; gap: var(--space-2); }
.human-panel__row { display: flex; gap: var(--space-2); }
.human-panel__row .input { flex: 1; }
.human-result { display: flex; align-items: center; gap: var(--space-2); border: none; background: transparent; color: var(--text-primary); padding: var(--space-1); cursor: pointer; text-align: left; }
.human-result:hover { background: var(--bg-hover); border-radius: var(--radius-md); }
.human-result small { display: block; color: var(--text-tertiary); font-size: 10px; }
.presence { color: var(--text-tertiary); }
.presence.online { color: var(--color-success); }
.unread-badge { min-width: 18px; height: 18px; padding: 0 5px; border-radius: 9px; background: var(--color-primary); color: var(--color-text-inverse); font-size: 10px; display: inline-flex; align-items: center; justify-content: center; }
.cap-strip {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-4);
  border-bottom: 1px solid var(--border);
  flex-wrap: wrap;
}
.cap {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 6px;
  border-radius: var(--radius-full);
  font-size: 11px;
  border: 1px solid var(--border);
  color: var(--text-secondary);
}
.cap::before { content: ''; width: 6px; height: 6px; border-radius: 50%; background: var(--text-tertiary); }
.cap.is-ok { color: var(--color-success); border-color: var(--color-success); }
.cap.is-ok::before { background: var(--color-success); }
.cap.is-warn { color: var(--color-warning); border-color: var(--color-warning); }
.cap.is-warn::before { background: var(--color-warning); }
.cap.is-off { color: var(--text-tertiary); }
.cap-note { margin-left: auto; font-size: 10px; color: var(--text-tertiary); }
@media (max-width: 860px) {
  .chat-page { grid-template-columns: 1fr; height: calc(100vh - var(--header-height) - 24px); }
  .chat-side { display: none; }
  .chat-resizer { display: none; }
  .messages { padding: var(--space-3); }
  .bubble { max-width: 88%; }
  .composer { padding: var(--space-2) var(--space-3); }
  .composer__row { flex-wrap: wrap; }
  .composer__input { min-width: 0; }
  .composer__row .send-btn { margin-left: auto; }
}
</style>
