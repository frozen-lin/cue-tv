import type {
  ClientDeviceMessage,
  ClientPlayMessage,
  MediaStateDto,
  PlaybackStateDto,
  RuntimeStatusDto,
  SearchResultDto,
  ServerMessage,
} from '../api/protocol'
import type {
  AgentStep,
  AgentTask,
  PlaybackState,
  RuntimeItem,
  RuntimeLevel,
  SearchResult,
  TaskState,
} from '../api/types'

const RECONNECT_BASE_DELAY_MS = 500
const MAX_RECONNECT_DELAY_MS = 10_000

const SHIZUKU_LABELS: Record<string, string> = {
  detecting: '检测中',
  not_installed: '未安装',
  not_running: '未运行',
  unauthorized: '未授权',
  ready: '可用',
  binder_dead: '连接已断开',
  unsupported: '系统不支持',
}

const SHIZUKU_LEVELS: Record<string, RuntimeLevel> = {
  detecting: 'info',
  not_installed: 'error',
  not_running: 'warn',
  unauthorized: 'warn',
  ready: 'ok',
  binder_dead: 'error',
  unsupported: 'error',
}

const TASK_STATE_LABELS: Record<string, string> = {
  idle: '空闲',
  running: '执行中',
  playback: '播放中',
  cancelled: '已取消',
  done: '已完成',
  error: '失败',
}

const PLAYBACK_STEP_LABELS: Record<string, string> = {
  searching: '正在搜索',
  selecting_card: '正在选择结果',
  opening_detail: '正在进入详情页',
  selecting_episode: '正在选择剧集',
  starting: '正在起播',
  verifying: '正在确认播放',
  playing: '播放中',
  fullscreen: '正在进入全屏',
  switching_source: '正在换源',
  control: '播放控制',
  done: '完成',
}

const MEDIA_STATE_LABELS: Record<string, string> = {
  idle: '空闲',
  playing: '播放中',
  paused: '已暂停',
  buffering: '缓冲中',
  unknown: '未知',
}

const CONFIRM_RESULT_LABELS: Record<string, string> = {
  approved: '已允许',
  denied: '已拒绝',
  timeout: '超时拒绝',
}

const ACTION_LABELS: Record<string, string> = {
  launch_app: '已启动应用',
  tap: '已点击节点',
  set_text: '已输入文本',
  press_key: '已发送按键',
  swipe: '已滑动',
  observe: '已读取界面',
  dump_ui: '已读取 UI dump',
  screenshot: '已获取截图',
  media_state: '已读取媒体状态',
  status: '已刷新状态',
}

export type CloseKind = 'reconnect' | 'auth-expired' | 'occupied' | 'unauthorized'

export interface CloseClassification {
  kind: CloseKind
  retry: boolean
  message: string
}

/** 指数退避，首次 500ms，最长 10 秒。 */
export function nextReconnectDelay(retryCount: number): number {
  const safeCount = Number.isFinite(retryCount) ? Math.max(0, Math.floor(retryCount)) : 0
  return Math.min(MAX_RECONNECT_DELAY_MS, RECONNECT_BASE_DELAY_MS * 2 ** safeCount)
}

/** 根据关闭码区分可重连、会话失效、控制权被占用和未授权。 */
export function classifyCloseEvent(code: number, reason: string): CloseClassification {
  if (code === 4401) {
    return {
      kind: 'auth-expired',
      retry: false,
      message: '会话已失效，请重新扫描电视上的二维码',
    }
  }
  if (code === 1008) {
    if (reason.includes('已有其他设备')) {
      return {
        kind: 'occupied',
        retry: false,
        message: '已有其他设备在控制电视，本页已停止连接',
      }
    }
    if (reason.includes('控制权已被')) {
      return {
        kind: 'occupied',
        retry: false,
        message: '控制权已被新连接接管，本页已停止连接',
      }
    }
    return {
      kind: 'unauthorized',
      retry: false,
      message: '未被授权，请重新扫描电视上的二维码',
    }
  }
  if (code === 1013) {
    // 未认证连接配额已满：等别的连接释放槽位后即可连上，属于可重连。
    return {
      kind: 'reconnect',
      retry: true,
      message: '电视当前连接数已满，正在重试',
    }
  }
  if (code === 1001 && reason.includes('心跳')) {
    // 心跳没有应答：服务端或网络已把连接丢掉，重新建链即可，凭据仍然有效。
    return {
      kind: 'reconnect',
      retry: true,
      message: '连接心跳超时，正在重连',
    }
  }
  return { kind: 'reconnect', retry: true, message: '连接已断开，正在重连' }
}

/** HTTP 错误提示；401、403、429 使用明确文案，其余优先读取响应体。 */
export function classifyHttpError(status: number, body?: string): string {
  if (status === 401) {
    return '未认证或会话已过期，请重新扫码'
  }
  if (status === 403) {
    return '仅允许在局域网内访问，或来源站点不被允许'
  }
  if (status === 429) {
    return '请求过于频繁，请稍后再试'
  }
  if (status === 503) {
    return '服务暂不可用，请稍后再试'
  }
  return parseErrorBody(body) ?? `请求失败（${status}）`
}

/** 取出接口错误响应体里的 error 文案；非 JSON 或没有 error 字段时返回 null。 */
export function parseErrorBody(body?: string): string | null {
  if (!body) {
    return null
  }
  try {
    const parsed: unknown = JSON.parse(body)
    if (typeof parsed !== 'object' || parsed === null) {
      return null
    }
    const error = (parsed as { error?: unknown }).error
    if (typeof error === 'string' && error.trim()) {
      return error.trim()
    }
  } catch {
    return null
  }
  return null
}

/** 把 /api/status 响应映射为设备页的状态条目。 */
export function buildRuntimeItems(status: RuntimeStatusDto): RuntimeItem[] {
  const shizukuState = status.shizukuState ?? ''
  return [
    {
      id: 'shizuku',
      label: 'Shizuku',
      value: SHIZUKU_LABELS[shizukuState] ?? (shizukuState || '未知'),
      level: SHIZUKU_LEVELS[shizukuState] ?? 'warn',
    },
    {
      id: 'accessibility',
      label: '无障碍',
      value: status.accessibilityEnabled ? '已启用' : '未启用',
      level: status.accessibilityEnabled ? 'ok' : 'warn',
    },
    {
      id: 'target',
      label: '目标应用',
      value: status.targetAppDetected
        ? `${status.targetAppPackageName ?? '未知应用'} · ${status.targetAppVersion ?? '版本未知'}`
        : '未检测到',
      level: status.targetAppDetected ? 'ok' : 'error',
    },
    {
      id: 'network',
      label: '电视 IP',
      value: status.tvIp || '未获取到局域网 IP',
      level: status.tvIp ? 'ok' : 'warn',
    },
    {
      id: 'llm',
      label: 'LLM 配置',
      value: status.llmConfigured
        ? `已配置${status.llmMaskedApiKey ? ` · ${status.llmMaskedApiKey}` : ''}`
        : '未配置',
      level: status.llmConfigured ? 'ok' : 'error',
    },
    {
      id: 'agent',
      label: 'Agent',
      value: status.agentAvailable ? '可用' : '不可用',
      level: status.agentAvailable ? 'ok' : 'error',
    },
    {
      id: 'task',
      label: '当前任务',
      value: `${TASK_STATE_LABELS[status.taskState] ?? status.taskState ?? '空闲'}${
        status.taskDetail ? ` · ${status.taskDetail}` : ''
      }`,
      level:
        status.taskState === 'error'
          ? 'error'
          : status.taskState === 'cancelled'
            ? 'warn'
            : status.taskState === 'done'
              ? 'ok'
              : 'info',
    },
  ]
}

/** 服务端任务状态收敛到网页展示用的任务状态。 */
export function taskStateFromProtocol(state: string): TaskState {
  switch (state) {
    case 'running':
      return 'running'
    case 'playback':
      return 'playback'
    case 'cancelled':
      return 'cancelled'
    case 'done':
      return 'done'
    case 'error':
      return 'error'
    default:
      return 'idle'
  }
}

export interface AgentStepInput {
  step: number
  thought?: string | null
  tool?: string | null
  summary?: string | null
  outcome?: string | null
}

/** Agent 单步：A 符合预期，B/C 视为失败，其余仍在执行。 */
export function mapAgentStep(step: AgentStepInput): AgentStep {
  const labelParts = [`第 ${step.step} 步`]
  if (step.tool) {
    labelParts.push(step.tool)
  }
  const outcome = step.outcome?.toUpperCase()
  const state = outcome === 'A' ? 'success' : outcome === 'B' || outcome === 'C' ? 'failed' : 'running'
  return {
    id: `s-${step.step}`,
    label: labelParts.join(' · '),
    detail: step.summary || step.thought || '',
    state,
  }
}

export interface SearchMapping {
  cards: SearchResult[]
  error: string
  summary: string
}

/** 搜索结果卡片与摘要；不展示协议未提供的分辨率、价格等信息。 */
export function mapSearchResult(dto: SearchResultDto): SearchMapping {
  const cards = dto.cards.map((card, index) => ({
    id: card.nodeId || `card-${index}`,
    title: card.title,
    source: card.source ?? '',
    note: card.note ?? '',
    nodeId: card.nodeId ?? null,
  }))

  if (!dto.success) {
    const code = dto.errorCode ? `（${dto.errorCode}）` : ''
    const summary = `搜索失败${code}`
    const detail = [dto.error, dto.suggestion].filter(Boolean).join('\n')
    return { cards, summary, error: detail ? `${summary}\n${detail}` : summary }
  }

  const count = dto.resultCount ?? cards.length
  const countLabel = dto.totalSources != null ? `${count}/${dto.totalSources}` : `${count}`
  const sourceLabel =
    dto.source === 'remote' ? '远程接口' : dto.source === 'ui' ? '界面搜索' : ''
  const prefix = dto.fallbackUsed ? '已回退界面搜索 · ' : ''
  const suffix = sourceLabel ? ` · ${sourceLabel}` : ''
  return { cards, summary: `${prefix}搜索(${countLabel})${suffix}`, error: '' }
}

/** 播放状态映射；错误信息包含错误码和建议。 */
export function mapPlaybackState(dto: PlaybackStateDto): PlaybackState {
  const failed = !dto.success || Boolean(dto.error)
  const baseError = dto.error || '播放失败'
  const withCode = dto.errorCode ? `${baseError}（${dto.errorCode}）` : baseError
  const error = failed
    ? dto.suggestion
      ? `${withCode}\n${dto.suggestion}`
      : withCode
    : ''
  return {
    title: dto.title ?? '',
    episode: dto.episode ? `第 ${dto.episode} 集` : '',
    source: dto.finalSource || dto.source || '',
    state: playbackPhase(dto),
    detail: playbackSummary(dto),
    error,
    fastForwardSupported: dto.fastForwardSupported ?? null,
  }
}

/**
 * 合并播放回执：
 * - 控制回执通常不带标题、集数、来源，保留上一次展示值；
 * - 控制回执不带媒体状态时，保留原播放状态，避免“音量加”把播放中变成准备中。
 */
export function mergePlaybackState(
  previous: PlaybackState | null,
  dto: PlaybackStateDto,
): PlaybackState {
  const next = mapPlaybackState(dto)
  if (!previous) {
    return next
  }
  const keepPreviousPhase = dto.step === 'control' && dto.success && !dto.mediaState
  return {
    ...next,
    title: next.title || previous.title,
    episode: next.episode || previous.episode,
    source: next.source || previous.source,
    state: keepPreviousPhase
      ? previous.state === 'error'
        ? 'error'
        : previous.state
      : next.state,
  }
}

/**
 * 任务状态迁移：服务端重连后会补发 task_status，
 * idle 且没有详情时清空旧任务卡片。
 */
export function mergeTaskStatus(
  current: AgentTask | null,
  rawState: string,
  detail: string,
  fallbackText: string,
): AgentTask | null {
  const state = taskStateFromProtocol(rawState)
  if (state === 'idle' && !detail) {
    return null
  }
  return {
    text: current?.text || fallbackText || '当前任务',
    state,
    detail: detail || current?.detail || '',
    steps: current?.steps ?? [],
  }
}

function playbackPhase(dto: PlaybackStateDto): PlaybackState['state'] {
  if (!dto.success) {
    return 'error'
  }
  if (dto.mediaState?.playbackState === 'paused') {
    return 'paused'
  }
  if (
    dto.mediaState?.playbackState === 'playing' ||
    dto.step === 'playing' ||
    dto.step === 'fullscreen' ||
    dto.step === 'done'
  ) {
    return 'playing'
  }
  return 'loading'
}

function playbackSummary(dto: PlaybackStateDto): string {
  const parts = [PLAYBACK_STEP_LABELS[dto.step] ?? dto.step]
  if (dto.title) {
    const episode = dto.episode ? `第 ${dto.episode} 集` : ''
    parts.push(`《${dto.title}》${episode}`)
  }
  return parts.join(' · ')
}

/** 媒体状态一行文本。 */
export function mediaStateText(media: MediaStateDto): string {
  const parts = [`播放状态：${MEDIA_STATE_LABELS[media.playbackState] ?? media.playbackState}`]
  if (typeof media.positionMs === 'number' && media.positionMs >= 0) {
    parts.push(`位置：${formatDuration(media.positionMs)}`)
  }
  if (typeof media.durationMs === 'number' && media.durationMs > 0) {
    parts.push(`时长：${formatDuration(media.durationMs)}`)
  }
  if (typeof media.volume === 'number') {
    parts.push(`音量：${media.volume}`)
  }
  return parts.join(' · ')
}

function formatDuration(valueMs: number): string {
  const totalSeconds = Math.max(0, Math.floor(valueMs / 1000))
  const minutes = Math.floor(totalSeconds / 60)
  const seconds = totalSeconds % 60
  return `${minutes}:${seconds < 10 ? '0' : ''}${seconds}`
}

/**
 * 生成日志文本。设备状态、观测、截图、媒体状态等高频消息不写入日志，
 * 避免刷屏；返回 null 表示忽略。
 */
export function describeServerMessageForLog(message: ServerMessage): string | null {
  switch (message.type) {
    case 'state':
      return describeStateMessage(message.state, message.detail)
    case 'error':
      return message.message
    case 'agent_step': {
      const parts = [`第 ${message.step} 步`]
      if (message.tool) {
        parts.push(message.tool)
      }
      const detail = message.summary || message.thought
      if (detail) {
        parts.push(detail)
      }
      return parts.join(' · ')
    }
    case 'confirm_request':
      return `等待确认：${message.action}`
    case 'question_request':
      return `等待回答：${message.question}`
    case 'confirm_result': {
      const label = CONFIRM_RESULT_LABELS[message.result] ?? message.result
      return message.action ? `${label}：${message.action}` : label
    }
    case 'task_done':
      return message.summary
    case 'action_result':
      return message.success
        ? `操作成功：${ACTION_LABELS[message.action] ?? message.action}`
        : `操作失败：${message.error || '未知原因'}`
    case 'search_result': {
      const mapped = mapSearchResult(message.result)
      return mapped.error || mapped.summary
    }
    case 'playback_state': {
      const mapped = mapPlaybackState(message.state)
      return mapped.state === 'error' ? mapped.error : mapped.detail
    }
    case 'task_status':
    case 'device_status':
    case 'observation':
    case 'screenshot':
    case 'media_state':
    case 'pong':
      return null
    default:
      return assertNeverServerMessage(message)
  }
}

/** 编译期穷尽性检查：新增 ServerMessage 成员时必须在此处处理。 */
function assertNeverServerMessage(message: never): never {
  throw new Error(`未处理的服务端消息：${JSON.stringify(message)}`)
}

function describeStateMessage(state: string, detail?: string | null): string {
  const suffix = detail ? `：${detail}` : ''
  switch (state) {
    case 'connected':
      return '已连接电视'
    case 'received':
      return `电视已收到${suffix}`
    case 'searching':
      return `正在搜索${suffix}`
    case 'playback':
      return detail || '正在处理播放请求'
    case 'running':
      return detail || 'Agent 正在执行'
    case 'cancelled':
      return detail || '任务已取消'
    default:
      return detail || state
  }
}

export interface PlayInput {
  keyword?: string
  card?: SearchResult
  episode?: number
}

/** 集数收敛到协议允许的 1..500。 */
function clampEpisode(value?: number): number {
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    return 1
  }
  return Math.min(500, Math.max(1, Math.floor(value)))
}

/** 构造起播消息；卡片缺少 nodeId 或没有关键词时返回 null。 */
export function buildPlayMessage(input: PlayInput): ClientPlayMessage | null {
  const episode = clampEpisode(input.episode)
  if (input.card) {
    if (!input.card.nodeId) {
      return null
    }
    return {
      type: 'play',
      cardNodeId: input.card.nodeId,
      cardTitle: input.card.title,
      cardSource: input.card.source,
      episode,
      fullscreen: true,
    }
  }
  const keyword = input.keyword?.trim()
  if (!keyword) {
    return null
  }
  return { type: 'play', keyword, episode, fullscreen: true }
}

export type DevicePayload = Omit<ClientDeviceMessage, 'type' | 'action'>

/** 构造设备直控消息。 */
export function buildDeviceMessage(
  action: string,
  payload: DevicePayload = {},
): ClientDeviceMessage {
  return { type: 'device', action, ...payload }
}
