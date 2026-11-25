/**
 * 与服务端 protocol/src/main/kotlin/com/ohmytv/protocol/Protocol.kt 对齐的 TypeScript 类型。
 * 只包含网页需要发送和展示的字段，避免把服务端内部结构带进前端。
 */

export interface BoundsDto {
  left: number
  top: number
  right: number
  bottom: number
}

export interface UiNodeDto {
  nodeId: string
  depth: number
  text?: string | null
  contentDescription?: string | null
  resourceId?: string | null
  className?: string | null
  bounds: BoundsDto
  clickable: boolean
  focused: boolean
}

export interface ObservationDto {
  packageName?: string | null
  nodes: UiNodeDto[]
  timestampMs: number
  truncated: boolean
  error?: string | null
}

export interface DeviceCapabilitiesDto {
  observe: boolean
  tap: boolean
  setText: boolean
  pressKey: boolean
  launchApp: boolean
  screenshot: boolean
  mediaState: boolean
  dumpUi: boolean
  swipe: boolean
}

export interface DeviceStatusDto {
  channel: string
  available: boolean
  capabilities: DeviceCapabilitiesDto
  message?: string | null
  activationHint?: string | null
  targetPackageName?: string | null
  shizukuState?: string | null
  screenWidth?: number | null
  screenHeight?: number | null
}

export interface ScreenshotDto {
  mimeType: string
  dataBase64?: string | null
  isBlack: boolean
  reason?: string | null
  error?: string | null
}

export interface MediaStateDto {
  playbackState: string
  positionMs?: number | null
  durationMs?: number | null
  volume?: number | null
}

export interface SearchCardDto {
  title: string
  source?: string | null
  note?: string | null
  nodeId?: string | null
}

export interface SearchResultDto {
  success: boolean
  keyword: string
  resultCount?: number | null
  totalSources?: number | null
  cards: SearchCardDto[]
  fallbackUsed: boolean
  source?: string | null
  errorCode?: string | null
  error?: string | null
  suggestion?: string | null
}

export interface SourceAttemptDto {
  source: string
  success: boolean
  skipped: boolean
  reason?: string | null
  message?: string | null
}

export interface PlaybackStateDto {
  step: string
  success: boolean
  message?: string | null
  title?: string | null
  source?: string | null
  episode?: number | null
  fullscreen: boolean
  mediaState?: MediaStateDto | null
  errorCode?: string | null
  error?: string | null
  suggestion?: string | null
  fastForwardSupported?: boolean | null
  attemptedSources: SourceAttemptDto[]
  finalSource?: string | null
}

/** HTTP /api/status 的响应结构。 */
export interface RuntimeStatusDto {
  shizukuState?: string | null
  accessibilityEnabled: boolean
  keepAliveMode?: string | null
  targetAppDetected: boolean
  targetAppPackageName?: string | null
  targetAppVersion?: string | null
  targetAppActivePackageName?: string | null
  tvIp?: string | null
  llmConfigured: boolean
  llmMaskedApiKey?: string | null
  llmBaseUrl?: string | null
  llmModel?: string | null
  agentAvailable: boolean
  taskState: string
  taskDetail?: string | null
  serverRunning: boolean
  updatedAtMillis: number
}

/** HTTP POST /api/accessibility/enable 的响应结构。 */
export interface AccessibilityEnableDto {
  success: boolean
  /** 启用方式：direct 表示直接写安全设置，shizuku 表示 Shizuku 通道。 */
  method?: string | null
  message: string
}

/**
 * 网页使用 httpOnly 会话 Cookie 完成 WebSocket 认证，浏览器端不发送 auth 帧；
 * 因此客户端消息联合类型不包含 auth。
 */
export interface ClientTextMessage {
  type: 'text'
  text: string
}

export interface ClientSearchMessage {
  type: 'search'
  keyword: string
}

export interface ClientPlayMessage {
  type: 'play'
  keyword?: string
  cardNodeId?: string
  cardTitle?: string
  cardSource?: string
  episode: number
  fullscreen: boolean
}

export interface ClientPlaybackActionMessage {
  type: 'playback_action'
  action: string
}

/** 打开目标应用的历史记录页；插件 id 由服务端按已安装插件解析。 */
export interface ClientPluginHistoryMessage {
  type: 'plugin_history'
  pluginId: string
}
export interface ClientDeviceMessage {
  type: 'device'
  action: string
  nodeId?: string
  packageName?: string
  key?: string
  text?: string
  submit?: boolean
  expectedText?: string | null
  expectedResourceId?: string | null
  expectedBounds?: BoundsDto | null
  x?: number
  y?: number
  count?: number
  direction?: string
  durationMs?: number
  reason?: string
}

export interface ClientConfirmMessage {
  type: 'confirm'
  id: string
  approved: boolean
}

export interface ClientAnswerMessage {
  type: 'answer'
  id: string
  answer: string
}

export interface ClientCancelMessage {
  type: 'cancel'
}

/** 连接心跳。浏览器发不了原生 Ping 帧，网页定期发这条轻量消息给服务端续命。 */
export interface ClientPingMessage {
  type: 'ping'
}

export type ClientMessage =
  | ClientTextMessage
  | ClientSearchMessage
  | ClientPlayMessage
  | ClientPlaybackActionMessage
  | ClientPluginHistoryMessage
  | ClientDeviceMessage
  | ClientConfirmMessage
  | ClientAnswerMessage
  | ClientCancelMessage
  | ClientPingMessage

/**
 * 已知客户端消息 type 集合，与 protocol 模块的 golden fixture 对应。
 * auth 由 httpOnly 会话 Cookie 替代，不在网页发送范围内。
 */
export const CLIENT_MESSAGE_TYPES = [
  'text',
  'search',
  'play',
  'playback_action',
  'plugin_history',
  'device',
  'confirm',
  'answer',
  'cancel',
  'ping',
] as const

export type ClientMessageTypeName = (typeof CLIENT_MESSAGE_TYPES)[number]

interface ServerMessageBase {
  type: string
}

export interface ServerStateMessage extends ServerMessageBase {
  type: 'state'
  state: string
  detail?: string | null
}

export interface ServerConfirmRequestMessage extends ServerMessageBase {
  type: 'confirm_request'
  id: string
  action: string
  reason: string
}

export interface ServerQuestionRequestMessage extends ServerMessageBase {
  type: 'question_request'
  id: string
  question: string
  defaultValue?: string | null
}

export interface ServerConfirmResultMessage extends ServerMessageBase {
  type: 'confirm_result'
  id: string
  result: string
  approved: boolean
  action?: string | null
}

export interface ServerTaskDoneMessage extends ServerMessageBase {
  type: 'task_done'
  summary: string
}

export interface ServerTaskStatusMessage extends ServerMessageBase {
  type: 'task_status'
  state: string
  detail?: string | null
  updatedAtMillis: number
  /** 发起任务的设备名，已脱敏；其他设备据此知道该等谁。 */
  ownerDeviceName?: string | null
}

export interface ServerErrorMessage extends ServerMessageBase {
  type: 'error'
  message: string
  code?: string | null
}

export interface ServerAgentStepMessage extends ServerMessageBase {
  type: 'agent_step'
  step: number
  thought?: string | null
  tool?: string | null
  summary?: string | null
  outcome?: string | null
  mediaState?: MediaStateDto | null
  path?: string | null
  cacheStatus?: string | null
}

export interface ServerDeviceStatusMessage extends ServerMessageBase {
  type: 'device_status'
  status: DeviceStatusDto
}

export interface ServerObservationMessage extends ServerMessageBase {
  type: 'observation'
  observation: ObservationDto
}

export interface ServerActionResultMessage extends ServerMessageBase {
  type: 'action_result'
  action: string
  success: boolean
  error?: string | null
}

export interface ServerScreenshotMessage extends ServerMessageBase {
  type: 'screenshot'
  screenshot: ScreenshotDto
}

export interface ServerMediaStateMessage extends ServerMessageBase {
  type: 'media_state'
  mediaState: MediaStateDto
}

export interface ServerSearchResultMessage extends ServerMessageBase {
  type: 'search_result'
  result: SearchResultDto
}

export interface ServerPlaybackStateMessage extends ServerMessageBase {
  type: 'playback_state'
  state: PlaybackStateDto
}

/** 心跳应答。网页据此判断连接是否还活着，断网时主动重连而不是干等。 */
export interface ServerPongMessage extends ServerMessageBase {
  type: 'pong'
}

export type ServerMessage =
  | ServerStateMessage
  | ServerConfirmRequestMessage
  | ServerQuestionRequestMessage
  | ServerConfirmResultMessage
  | ServerTaskDoneMessage
  | ServerTaskStatusMessage
  | ServerErrorMessage
  | ServerAgentStepMessage
  | ServerDeviceStatusMessage
  | ServerObservationMessage
  | ServerActionResultMessage
  | ServerScreenshotMessage
  | ServerMediaStateMessage
  | ServerSearchResultMessage
  | ServerPlaybackStateMessage
  | ServerPongMessage

/** 已知服务端消息 type 集合，与 protocol 模块的 golden fixture 对应。 */
export const SERVER_MESSAGE_TYPES = [
  'state',
  'confirm_request',
  'question_request',
  'confirm_result',
  'task_done',
  'task_status',
  'error',
  'agent_step',
  'device_status',
  'observation',
  'action_result',
  'screenshot',
  'media_state',
  'search_result',
  'playback_state',
  'pong',
] as const

export type ServerMessageTypeName = (typeof SERVER_MESSAGE_TYPES)[number]

function isServerMessageTypeName(value: string): value is ServerMessageTypeName {
  return (SERVER_MESSAGE_TYPES as readonly string[]).includes(value)
}

/**
 * 解析服务端文本帧。无法解析、缺少 type 或 type 未知时返回 null，
 * 避免未知类型的坏消息进入后续处理分支。
 */
export function parseServerMessage(raw: string): ServerMessage | null {
  try {
    const parsed: unknown = JSON.parse(raw)
    if (typeof parsed !== 'object' || parsed === null) {
      return null
    }
    const type = (parsed as { type?: unknown }).type
    if (typeof type !== 'string' || !isServerMessageTypeName(type)) {
      return null
    }
    return parsed as ServerMessage
  } catch {
    return null
  }
}
