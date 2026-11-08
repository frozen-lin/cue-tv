import { computed, ref } from 'vue'
import type {
  DeviceStatusDto,
  MediaStateDto,
  ObservationDto,
  PlaybackStateDto,
  RuntimeStatusDto,
  ScreenshotDto,
  ServerMessage,
  UiNodeDto,
} from '../api/protocol'
import type {
  AgentTask,
  LogDirection,
  LogEntry,
  PlaybackState,
  RuntimeItem,
  RuntimeLevel,
  SearchResult,
  TaskState,
} from '../api/types'
import { fetchRuntimeStatus, HttpStatusError } from '../api/status'
import { TvWebSocket, type ConnectionPhase } from '../api/ws'
import {
  buildDeviceMessage,
  buildPlayMessage,
  buildRuntimeItems,
  describeServerMessageForLog,
  mapAgentStep,
  mapSearchResult,
  mediaStateText,
  mergePlaybackState,
  mergeTaskStatus,
  type DevicePayload,
} from '../lib/protocol'
import {
  ACTION_LABELS,
  EMPTY_CAPABILITIES,
  KEY_ACTIONS,
  PLAYBACK_ACTIONS,
  PLAYBACK_ACTION_LABELS,
} from '../lib/actions'
import { useToast } from './toast'

const MAX_LOG_ENTRIES = 200
const MAX_TEXT_LENGTH = 1_000
const MAX_SEARCH_LENGTH = 100
const RUNTIME_STATUS_POLL_MS = 15_000

export interface PendingConfirm {
  id: string
  action: string
  reason: string
}

export interface PendingQuestion {
  id: string
  question: string
  defaultValue: string
}

export interface ActionNotice {
  text: string
  level: RuntimeLevel
}

const toast = useToast()

const phase = ref<ConnectionPhase>('idle')
const connectionMessage = ref('正在连接电视')
const retryCount = ref(0)
const nextRetryMs = ref<number | null>(null)

const logs = ref<LogEntry[]>([])
const task = ref<AgentTask | null>(null)
const lastTaskText = ref('')
const searchResults = ref<SearchResult[]>([])
const searchKeyword = ref('')
const searchSummary = ref('')
const searching = ref(false)
const searchError = ref('')
const playback = ref<PlaybackState | null>(null)

const deviceStatus = ref<DeviceStatusDto | null>(null)
const runtimeStatus = ref<RuntimeStatusDto | null>(null)
const runtimeItems = ref<RuntimeItem[]>([])
const runtimeUpdatedAt = ref(0)
const runtimeLoading = ref(false)
const runtimeError = ref('')

const screenshot = ref<ScreenshotDto | null>(null)
const observation = ref<ObservationDto | null>(null)
const mediaState = ref<MediaStateDto | null>(null)
const actionNotice = ref<ActionNotice | null>(null)
const confirmRequest = ref<PendingConfirm | null>(null)
const questionRequest = ref<PendingQuestion | null>(null)

const connected = computed(() => phase.value === 'connected')
const deviceAvailable = computed(() => deviceStatus.value?.available ?? false)
const capabilities = computed(() => deviceStatus.value?.capabilities ?? EMPTY_CAPABILITIES)
const agentRunning = computed(() => task.value?.state === 'running')
const canControlDevice = computed(
  () => connected.value && deviceAvailable.value && !agentRunning.value,
)
const mediaText = computed(() => (mediaState.value ? mediaStateText(mediaState.value) : ''))

let client: TvWebSocket | null = null
let runtimeTimer: number | null = null
let observationTimer: number | null = null
let logSequence = 0
let unloadBound = false
let lastRuntimeError = ''
let lastPlaybackAction = ''
let playPending = false

function ensureClient(): TvWebSocket {
  if (!client) {
    client = new TvWebSocket({
      onMessage: handleServerMessage,
      onStateChange: handleConnectionState,
    })
  }
  return client
}

/** 在 App 挂载时调用；重复调用不会建立第二条连接。 */
function start(): void {
  ensureClient().start()
  if (!unloadBound && typeof window !== 'undefined') {
    window.addEventListener('beforeunload', stop)
    unloadBound = true
  }
}

function stop(): void {
  client?.stop()
  stopRuntimePolling()
}

function send(message: Parameters<TvWebSocket['send']>[0]): boolean {
  return ensureClient().send(message)
}

function handleConnectionState(snapshot: {
  phase: ConnectionPhase
  message: string
  retryCount: number
  nextRetryMs: number | null
}): void {
  phase.value = snapshot.phase
  connectionMessage.value = snapshot.message
  retryCount.value = snapshot.retryCount
  nextRetryMs.value = snapshot.nextRetryMs

  if (snapshot.phase === 'connected') {
    void refreshRuntimeStatus()
    void refreshDeviceStatus()
    startRuntimePolling()
    return
  }
  stopRuntimePolling()
  confirmRequest.value = null
  questionRequest.value = null
  playPending = false
  lastPlaybackAction = ''
  if (searching.value) {
    searching.value = false
    searchError.value = snapshot.message
    searchSummary.value = '搜索失败'
  }
  if (snapshot.phase === 'reconnecting') {
    addLog('system', snapshot.message)
  }
  if (snapshot.phase === 'auth-error') {
    addLog('system', snapshot.message)
    toast.show(snapshot.message)
  }
}

function handleServerMessage(message: ServerMessage): void {
  const logText = describeServerMessageForLog(message)
  if (logText) {
    addLog(
      message.type === 'state' && message.state === 'connected' ? 'system' : 'recv',
      logText,
    )
  }

  switch (message.type) {
    case 'state':
      handleStateMessage(message.state, message.detail ?? '')
      break
    case 'error':
      handleErrorMessage(message.message)
      break
    case 'task_status':
      applyTaskStatus(message.state, message.detail ?? '')
      break
    case 'task_done':
      handleTaskDone(message.summary)
      break
    case 'agent_step':
      appendAgentStep(message)
      break
    case 'search_result': {
      const mapped = mapSearchResult(message.result)
      searchKeyword.value = message.result.keyword
      searchResults.value = mapped.cards
      searchError.value = mapped.error
      searchSummary.value = mapped.summary
      searching.value = false
      break
    }
    case 'playback_state':
      handlePlaybackState(message.state)
      break
    case 'device_status':
      deviceStatus.value = message.status
      break
    case 'observation':
      observation.value = message.observation
      break
    case 'screenshot':
      screenshot.value = message.screenshot
      break
    case 'media_state':
      mediaState.value = message.mediaState
      break
    case 'action_result':
      handleActionResult(message.action, message.success, message.error ?? '')
      break
    case 'confirm_request':
      confirmRequest.value = {
        id: message.id,
        action: message.action,
        reason: message.reason,
      }
      toast.show(`需要确认：${message.action}`)
      break
    case 'question_request':
      questionRequest.value = {
        id: message.id,
        question: message.question,
        defaultValue: message.defaultValue ?? '',
      }
      toast.show('Agent 需要补充信息')
      break
    case 'confirm_result': {
      confirmRequest.value = null
      const label =
        message.result === 'approved'
          ? '已允许'
          : message.result === 'timeout'
            ? '超时拒绝'
            : '已拒绝'
      actionNotice.value = {
        text: `${label}${message.action ? `：${message.action}` : ''}`,
        level: message.approved ? 'ok' : 'warn',
      }
      break
    }
    default:
      break
  }
}

function handleStateMessage(state: string, detail: string): void {
  if (state === 'searching') {
    searching.value = true
    searchError.value = ''
    searchSummary.value = `正在搜索：${detail}`
    searchResults.value = []
    return
  }
  if (state === 'running') {
    const current = task.value
    task.value = {
      text: current?.text || lastTaskText.value || 'Agent 任务',
      state: 'running',
      detail: detail || 'Agent 正在执行',
      steps: current?.steps ?? [],
    }
    return
  }
  if (state === 'playback') {
    const current = task.value
    if (current && isActiveTaskState(current.state)) {
      task.value = { ...current, state: 'playback', detail: detail || '正在处理播放请求' }
    }
    return
  }
  if (state === 'cancelled') {
    const current = task.value
    if (current && isActiveTaskState(current.state)) {
      task.value = { ...current, state: 'cancelled', detail: detail || '任务已取消' }
    }
    confirmRequest.value = null
    questionRequest.value = null
  }
}

function isActiveTaskState(state: TaskState): boolean {
  return state === 'running' || state === 'playback'
}

function isActiveTask(): boolean {
  return task.value !== null && isActiveTaskState(task.value.state)
}

/**
 * task_done 同时用于 Agent 任务和直接播放。
 * 没有正在进行的 Agent 任务时只更新播放卡片，避免凭空出现任务卡片。
 */
function handleTaskDone(summary: string): void {
  if (isActiveTask()) {
    applyTaskStatus('done', summary)
    return
  }
  if (playback.value) {
    playback.value = {
      ...playback.value,
      detail: summary,
      state: playback.value.state === 'error' ? 'error' : 'playing',
    }
  }
}

function handlePlaybackState(dto: PlaybackStateDto): void {
  playPending = false
  if (dto.step === 'control') {
    const label = PLAYBACK_ACTION_LABELS[lastPlaybackAction] ?? '播放控制'
    if (dto.success) {
      if (lastPlaybackAction === 'back') {
        playback.value = null
      } else if (playback.value) {
        playback.value = mergePlaybackState(playback.value, dto)
      } else if (lastPlaybackAction) {
        actionNotice.value = { text: `操作成功：${label}`, level: 'ok' }
      }
    } else if (playback.value) {
      playback.value = mergePlaybackState(playback.value, dto)
    } else {
      actionNotice.value = { text: dto.error || '播放控制失败', level: 'error' }
    }
    lastPlaybackAction = ''
  } else {
    playback.value = mergePlaybackState(playback.value, dto)
  }
  if (dto.mediaState) {
    mediaState.value = dto.mediaState
  }
}

function handleErrorMessage(message: string): void {
  toast.show(message)
  if (searching.value) {
    searching.value = false
    searchError.value = message
    searchSummary.value = '搜索失败'
  }
  if (playPending) {
    playPending = false
    if (playback.value) {
      playback.value = { ...playback.value, state: 'error', error: message }
    }
  }
  const current = task.value
  if (current && isActiveTaskState(current.state)) {
    task.value = { ...current, state: 'error', detail: message }
    confirmRequest.value = null
    questionRequest.value = null
  }
}

function applyTaskStatus(rawState: string, detail: string): void {
  task.value = mergeTaskStatus(task.value, rawState, detail, lastTaskText.value)
}

function appendAgentStep(step: {
  step: number
  thought?: string | null
  tool?: string | null
  summary?: string | null
  outcome?: string | null
}): void {
  const current = task.value ?? {
    text: lastTaskText.value || 'Agent 任务',
    state: 'running' as TaskState,
    detail: '',
    steps: [],
  }
  task.value = {
    ...current,
    state: current.state === 'cancelled' || current.state === 'error' ? current.state : 'running',
    steps: [...current.steps, mapAgentStep(step)],
  }
}

function handleActionResult(action: string, success: boolean, error: string): void {
  actionNotice.value = success
    ? { text: `操作成功：${ACTION_LABELS[action] ?? action}`, level: 'ok' }
    : { text: error || '设备操作失败', level: 'error' }
  if (!success && /无障碍服务未启用|Shizuku/.test(error)) {
    void refreshDeviceStatus()
  }
  if (success && needsObservationRefresh(action)) {
    scheduleObservation(700)
  }
}

function needsObservationRefresh(action: string): boolean {
  return !['observe', 'status', 'dump_ui', 'screenshot', 'media_state'].includes(action)
}

function addLog(direction: LogDirection, text: string): void {
  const value = text.trim()
  if (!value) {
    return
  }
  logSequence += 1
  logs.value = [
    {
      id: `l-${Date.now()}-${logSequence}`,
      at: Date.now(),
      direction,
      text: value,
    },
    ...logs.value,
  ].slice(0, MAX_LOG_ENTRIES)
}

function sendTask(text: string): void {
  const value = text.trim()
  if (!value) {
    return
  }
  if (value.length > MAX_TEXT_LENGTH) {
    toast.show(`文字不能超过 ${MAX_TEXT_LENGTH} 个字符`)
    return
  }
  if (!connected.value) {
    toast.show('尚未连接电视，请等待重连')
    return
  }
  if (!send({ type: 'text', text: value })) {
    toast.show('尚未连接电视，请等待重连')
    return
  }
  lastTaskText.value = value
  task.value = { text: value, state: 'running', detail: '已发送，等待电视回执', steps: [] }
  confirmRequest.value = null
  questionRequest.value = null
  addLog('send', value)
  toast.show('已发送，等待电视回执')
}

function cancelTask(): void {
  if (!connected.value) {
    toast.show('尚未连接电视，无法取消任务')
    return
  }
  if (send({ type: 'cancel' })) {
    addLog('send', '取消任务')
  }
}

function runSearch(keyword: string): void {
  const value = keyword.trim()
  if (!value) {
    searchError.value = '请先输入片名'
    return
  }
  if (value.length > MAX_SEARCH_LENGTH) {
    searchError.value = `片名不能超过 ${MAX_SEARCH_LENGTH} 个字符`
    return
  }
  if (!connected.value) {
    searchError.value = '尚未连接电视，请等待重连'
    return
  }
  if (!send({ type: 'search', keyword: value })) {
    searchError.value = '尚未连接电视，请等待重连'
    return
  }
  searchKeyword.value = value
  searchSummary.value = `正在搜索：${value}`
  searching.value = true
  searchError.value = ''
  searchResults.value = []
  addLog('send', `搜索 ${value}`)
}

function playResult(result: SearchResult, episode = 1): void {
  const message = buildPlayMessage({ card: result, episode })
  if (!message) {
    searchError.value = '这张结果卡片缺少可播放节点，请重新搜索'
    return
  }
  sendPlay(message, result.title, result.source)
}

function playKeyword(keyword: string, episode = 1): void {
  const message = buildPlayMessage({ keyword, episode })
  if (!message) {
    searchError.value = '请先搜索或选择一个结果'
    return
  }
  sendPlay(message, keyword.trim(), '')
}

function sendPlay(
  message: ReturnType<typeof buildPlayMessage>,
  title: string,
  source: string,
): void {
  if (!message) {
    return
  }
  if (!connected.value) {
    searchError.value = '尚未连接电视，请等待重连'
    return
  }
  if (agentRunning.value) {
    searchError.value = 'Agent 任务进行中，请稍后再试'
    return
  }
  if (!deviceAvailable.value) {
    searchError.value = '设备控制不可用，请先启用无障碍服务或 Shizuku'
    return
  }
  if (!send(message)) {
    searchError.value = '尚未连接电视，请等待重连'
    return
  }
  searchError.value = ''
  playPending = true
  playback.value = {
    title,
    episode: `第 ${message.episode} 集`,
    source,
    state: 'loading',
    detail: '正在准备播放',
    error: '',
    fastForwardSupported: null,
  }
  addLog('send', `播放《${title}》`)
}

function playbackAction(action: string): void {
  if (!connected.value) {
    toast.show('尚未连接电视，请等待重连')
    return
  }
  if (agentRunning.value) {
    actionNotice.value = { text: 'Agent 任务进行中，请稍后再试', level: 'warn' }
    return
  }
  if (!deviceAvailable.value) {
    actionNotice.value = {
      text: '设备控制不可用，请先启用无障碍服务或 Shizuku',
      level: 'warn',
    }
    return
  }
  if (!send({ type: 'playback_action', action })) {
    toast.show('尚未连接电视，请等待重连')
    return
  }
  lastPlaybackAction = action
  addLog('send', PLAYBACK_ACTION_LABELS[action] ?? action)
  actionNotice.value = { text: '正在发送播放控制', level: 'info' }
}

function stopPlayback(): void {
  playbackAction('back')
}

function confirmAction(approved: boolean): void {
  const request = confirmRequest.value
  if (!request) {
    return
  }
  if (!send({ type: 'confirm', id: request.id, approved })) {
    toast.show('尚未连接电视，无法回传确认结果')
    return
  }
  addLog('send', approved ? '允许操作' : '拒绝操作')
  confirmRequest.value = null
}

function answerQuestion(answer: string): void {
  const request = questionRequest.value
  if (!request) {
    return
  }
  if (!send({ type: 'answer', id: request.id, answer })) {
    toast.show('尚未连接电视，无法回传回答')
    return
  }
  addLog('send', `回答：${answer}`)
  questionRequest.value = null
}

function dismissQuestion(): void {
  questionRequest.value = null
}

function sendDevice(
  action: string,
  payload: DevicePayload,
  label: string,
  silent = false,
): boolean {
  if (!connected.value) {
    toast.show('尚未连接电视，请等待重连')
    return false
  }
  if (action !== 'status' && agentRunning.value) {
    actionNotice.value = { text: 'Agent 任务进行中，请稍后再试', level: 'warn' }
    return false
  }
  if (action !== 'status' && !deviceAvailable.value) {
    actionNotice.value = {
      text: '设备控制不可用，请先启用无障碍服务或 Shizuku',
      level: 'warn',
    }
    return false
  }
  if (!send(buildDeviceMessage(action, payload))) {
    toast.show('尚未连接电视，请等待重连')
    return false
  }
  if (!silent) {
    addLog('send', label)
    actionNotice.value = { text: `正在发送：${label}`, level: 'info' }
  }
  return true
}

function deviceAction(action: string): void {
  const label = ACTION_LABELS[action] ?? action
  const key = KEY_ACTIONS[action]
  if (key) {
    sendDevice('press_key', { key }, label)
    return
  }
  const playbackCommand = PLAYBACK_ACTIONS[action]
  if (playbackCommand) {
    playbackAction(playbackCommand)
    return
  }
  switch (action) {
    case 'launch': {
      const packageName = deviceStatus.value?.targetPackageName
      if (!packageName) {
        actionNotice.value = { text: '尚未获取目标应用包名，请重新检测', level: 'warn' }
        return
      }
      sendDevice('launch_app', { packageName }, label)
      return
    }
    case 'observe':
      sendDevice('observe', {}, label)
      return
    case 'screenshot':
      sendDevice('screenshot', { reason: '手机网页手动截图' }, label)
      return
    case 'dump':
      sendDevice('dump_ui', { reason: '手机网页手动读取' }, label)
      return
    case 'media':
      sendDevice('media_state', {}, label)
      return
    case 'status':
      sendDevice('status', {}, label)
      return
    default:
      actionNotice.value = { text: `未知操作：${action}`, level: 'warn' }
  }
}

function tapNode(node: UiNodeDto): void {
  // 服务端期望字段上限 300 字符；超长时省略，避免截断后与真实界面不一致。
  const text = node.text || node.contentDescription || ''
  const resourceId = node.resourceId || ''
  sendDevice(
    'tap',
    {
      nodeId: node.nodeId,
      expectedText: text && text.length <= 300 ? text : null,
      expectedResourceId: resourceId && resourceId.length <= 300 ? resourceId : null,
      expectedBounds: node.bounds,
    },
    `点击节点 ${node.nodeId}`,
  )
}

function refreshDeviceStatus(): void {
  sendDevice('status', {}, '重新检测设备状态', true)
}

async function refreshRuntimeStatus(): Promise<void> {
  runtimeLoading.value = true
  runtimeError.value = ''
  try {
    const status = await fetchRuntimeStatus()
    runtimeStatus.value = status
    runtimeItems.value = buildRuntimeItems(status)
    runtimeUpdatedAt.value = Date.now()
    lastRuntimeError = ''
  } catch (cause) {
    const message = cause instanceof Error ? cause.message : '读取设备状态失败'
    runtimeError.value = message
    // 认证、权限和频率限制只提示一次，避免轮询反复弹出。
    const status = cause instanceof HttpStatusError ? cause.status : 0
    if (message !== lastRuntimeError && [401, 403, 429].includes(status)) {
      toast.show(message)
    }
    lastRuntimeError = message
  } finally {
    runtimeLoading.value = false
  }
}

function startRuntimePolling(): void {
  stopRuntimePolling()
  runtimeTimer = window.setInterval(() => {
    void refreshRuntimeStatus()
  }, RUNTIME_STATUS_POLL_MS)
}

function stopRuntimePolling(): void {
  if (runtimeTimer !== null) {
    window.clearInterval(runtimeTimer)
    runtimeTimer = null
  }
}

function scheduleObservation(delayMs: number): void {
  if (observationTimer !== null) {
    window.clearTimeout(observationTimer)
  }
  observationTimer = window.setTimeout(() => {
    observationTimer = null
    sendDevice('observe', {}, '读取界面')
  }, delayMs)
}

export function useConnection() {
  return {
    phase,
    connectionMessage,
    retryCount,
    nextRetryMs,
    connected,
    logs,
    task,
    searchResults,
    searchKeyword,
    searchSummary,
    searching,
    searchError,
    playback,
    deviceStatus,
    deviceAvailable,
    capabilities,
    agentRunning,
    canControlDevice,
    runtimeStatus,
    runtimeItems,
    runtimeUpdatedAt,
    runtimeLoading,
    runtimeError,
    screenshot,
    observation,
    mediaState,
    mediaText,
    actionNotice,
    confirmRequest,
    questionRequest,
    start,
    stop,
    sendTask,
    cancelTask,
    runSearch,
    playResult,
    playKeyword,
    playbackAction,
    stopPlayback,
    confirmAction,
    answerQuestion,
    dismissQuestion,
    deviceAction,
    tapNode,
    refreshDeviceStatus,
    refreshRuntimeStatus,
  }
}
