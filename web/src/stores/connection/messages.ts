import type { PlaybackStateDto, ServerMessage } from '../../api/protocol'
import { ACTION_LABELS, PLAYBACK_ACTION_LABELS } from '../../lib/actions'
import { requestNativePairing } from '../../lib/nativeShell'
import { authExpiredMessage, hasPairedBefore } from '../../lib/pairing'
import {
  describeServerMessageForLog,
  mapAgentStep,
  mapSearchResult,
  mergePlaybackState,
  mergeTaskStatus,
} from '../../lib/protocol'
import { refreshDeviceStatus, scheduleObservation } from './actions'
import type { ClientStateSnapshot } from './client'
import { refreshPluginStatus } from './plugin'
import {
  refreshRuntimeStatus,
  startRuntimePolling,
  stopRuntimePolling,
} from './runtime'
import {
  actionNotice,
  addLog,
  confirmRequest,
  connectionMessage,
  deviceStatus,
  lastTaskText,
  mediaState,
  nextRetryMs,
  observation,
  phase,
  playback,
  questionRequest,
  retryCount,
  screenshot,
  searchError,
  searchKeyword,
  searchResults,
  searching,
  searchSummary,
  shared,
  task,
  toast,
} from './state'

export function handleConnectionState(snapshot: ClientStateSnapshot): void {
  phase.value = snapshot.phase
  connectionMessage.value = snapshot.message
  retryCount.value = snapshot.retryCount
  nextRetryMs.value = snapshot.nextRetryMs

  if (snapshot.phase === 'connected') {
    void refreshRuntimeStatus()
    // 重连可能落到另一台电视，插件能力声明需重新拉取。
    void refreshPluginStatus()
    void refreshDeviceStatus()
    startRuntimePolling()
    return
  }
  stopRuntimePolling()
  confirmRequest.value = null
  questionRequest.value = null
  shared.playPending = false
  shared.lastPlaybackAction = ''
  if (searching.value) {
    searching.value = false
    searchError.value = snapshot.message
    searchSummary.value = '搜索失败'
  }
  if (snapshot.phase === 'reconnecting') {
    addLog('system', snapshot.message)
  }
  if (snapshot.phase === 'auth-error') {
    // 本机曾配对成功却拿到 4401，说明是电视端把本机移除了，提示与首次失效不同。
    const message = authExpiredMessage(hasPairedBefore())
    connectionMessage.value = message
    addLog('system', message)
    toast.show(message)
    // 原生手机壳内直接回到配对面板；浏览器里没有这个桥，用户自行重新扫码。
    void requestNativePairing()
  }
}

export function handleServerMessage(message: ServerMessage): void {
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
      applyTaskStatus(message.state, withTaskOwner(message.ownerDeviceName, message.detail ?? ''))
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
    case 'pong':
      // 心跳应答只用于判断连接是否还活着，界面无需反应。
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
    default: {
      assertNeverServerMessage(message)
      break
    }
  }
}

/** 编译期穷尽性检查：新增 ServerMessage 成员时必须在此处处理。 */
function assertNeverServerMessage(message: never): void {
  throw new Error(`未处理的服务端消息：${JSON.stringify(message)}`)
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

function isActiveTaskState(state: string): boolean {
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
  shared.playPending = false
  if (dto.step === 'control') {
    const label = PLAYBACK_ACTION_LABELS[shared.lastPlaybackAction] ?? '播放控制'
    if (dto.success) {
      if (shared.lastPlaybackAction === 'back') {
        playback.value = null
      } else if (playback.value) {
        playback.value = mergePlaybackState(playback.value, dto)
      } else if (shared.lastPlaybackAction) {
        actionNotice.value = { text: `操作成功：${label}`, level: 'ok' }
      }
    } else if (playback.value) {
      playback.value = mergePlaybackState(playback.value, dto)
    } else {
      actionNotice.value = { text: dto.error || '播放控制失败', level: 'error' }
    }
    shared.lastPlaybackAction = ''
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
  if (shared.playPending) {
    shared.playPending = false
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

/** 任务不是本机发起时，状态里带上发起设备名，避免误以为是自己的任务。 */
function withTaskOwner(ownerDeviceName: string | null | undefined, detail: string): string {
  return ownerDeviceName ? `「${ownerDeviceName}」${detail}` : detail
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
    state: 'running' as const,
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
