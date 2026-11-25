import type { UiNodeDto } from '../../api/protocol'
import type { SearchResult } from '../../api/types'
import { enableAccessibility } from '../../api/status'
import {
  ACTION_LABELS,
  KEY_ACTIONS,
  PLAYBACK_ACTIONS,
  PLAYBACK_ACTION_LABELS,
} from '../../lib/actions'
import {
  buildDeviceMessage,
  buildPlayMessage,
  type DevicePayload,
} from '../../lib/protocol'
import { requestNativePairing } from '../../lib/nativeShell'
import { send } from './client'
import { refreshRuntimeStatus } from './runtime'
import {
  actionNotice,
  accessibilityNotice,
  addLog,
  agentRunning,
  confirmRequest,
  connected,
  deviceAvailable,
  deviceStatus,
  lastTaskText,
  MAX_SEARCH_LENGTH,
  MAX_TEXT_LENGTH,
  phase,
  playback,
  questionRequest,
  REPAIR_AFTER_RETRIES,
  retryCount,
  searchError,
  searchKeyword,
  searching,
  searchResults,
  searchSummary,
  shared,
  task,
  toast,
} from './state'

let observationTimer: number | null = null
let enablingAccessibility = false

export function sendTask(text: string): void {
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

export function cancelTask(): void {
  if (!connected.value) {
    toast.show('尚未连接电视，无法取消任务')
    return
  }
  if (send({ type: 'cancel' })) {
    addLog('send', '取消任务')
  }
}

export function runSearch(keyword: string): void {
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

export function playResult(result: SearchResult, episode = 1): void {
  const message = buildPlayMessage({ card: result, episode })
  if (!message) {
    searchError.value = '这张结果卡片缺少可播放节点，请重新搜索'
    return
  }
  sendPlay(message, result.title, result.source)
}

export function playKeyword(keyword: string, episode = 1): void {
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
  shared.playPending = true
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

export function playbackAction(action: string): void {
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
  shared.lastPlaybackAction = action
  addLog('send', PLAYBACK_ACTION_LABELS[action] ?? action)
  actionNotice.value = { text: '正在发送播放控制', level: 'info' }
}

/** 通过 WebSocket 打开目标应用历史页，与 Agent 的 history 工具共用电视端实现。 */
export function openPluginHistory(pluginId: string): void {
  const id = pluginId.trim()
  if (!id) {
    return
  }
  if (!connected.value) {
    toast.show('尚未连接电视，请等待重连')
    return
  }
  if (agentRunning.value || !deviceAvailable.value) {
    actionNotice.value = { text: '设备暂不可用，请稍后再试', level: 'warn' }
    return
  }
  if (!send({ type: 'plugin_history', pluginId: id })) {
    toast.show('尚未连接电视，请等待重连')
    return
  }
  addLog('send', `打开${id}历史记录`)
  toast.show('正在打开历史记录')
}
export function stopPlayback(): void {
  playbackAction('back')
}

export function confirmAction(approved: boolean): void {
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

export function answerQuestion(answer: string): void {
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

export function dismissQuestion(): void {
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

export function deviceAction(action: string): void {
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

export function tapNode(node: UiNodeDto): void {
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

export function refreshDeviceStatus(): void {
  sendDevice('status', {}, '重新检测设备状态', true)
}

/** 请求电视启用无障碍服务；完成后刷新运行状态。 */
export async function requestAccessibilityEnable(): Promise<void> {
  if (enablingAccessibility) {
    return
  }
  if (!connected.value) {
    accessibilityNotice.value = { text: '尚未连接电视，请等待重连', level: 'warn' }
    return
  }
  enablingAccessibility = true
  accessibilityNotice.value = { text: '正在启用无障碍服务…', level: 'info' }
  try {
    const result = await enableAccessibility()
    if (result.success) {
      accessibilityNotice.value = {
        text: result.method === 'shizuku' ? '已通过 Shizuku 启用无障碍服务' : '已启用无障碍服务',
        level: 'ok',
      }
      addLog('send', '启用无障碍服务')
    } else {
      accessibilityNotice.value = { text: result.message, level: 'warn' }
      addLog('send', `启用无障碍失败：${result.message}`)
    }
    await refreshRuntimeStatus()
  } catch (cause) {
    const message = cause instanceof Error ? cause.message : '启用无障碍服务失败'
    accessibilityNotice.value = { text: message, level: 'warn' }
  } finally {
    enablingAccessibility = false
  }
}

export function scheduleObservation(delayMs: number): void {
  if (observationTimer !== null) {
    window.clearTimeout(observationTimer)
  }
  observationTimer = window.setTimeout(() => {
    observationTimer = null
    sendDevice('observe', {}, '读取界面')
  }, delayMs)
}

/** 长时间重连失败或会话失效时，回到原生配对面板才有意义。 */
function shouldRepair(): boolean {
  if (phase.value === 'auth-error') {
    return true
  }
  return phase.value === 'reconnecting' && retryCount.value >= REPAIR_AFTER_RETRIES
}

/**
 * 手动重新连接：需要重新配对时回原生配对面板（可重新扫码），其余情况刷新页面重试。
 */
export function reconnectNow(): void {
  if (shouldRepair() && requestNativePairing()) {
    return
  }
  window.location.reload()
}
