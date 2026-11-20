import {
  answerQuestion,
  cancelTask,
  confirmAction,
  deviceAction,
  dismissQuestion,
  playbackAction,
  playKeyword,
  playResult,
  reconnectNow,
  refreshDeviceStatus,
  requestAccessibilityEnable,
  runSearch,
  sendTask,
  stopPlayback,
  tapNode,
} from './actions'
import { startClient, stopClient } from './client'
import { handleConnectionState, handleServerMessage } from './messages'
import {
  activePlugin,
  candidateNotice,
  defaultAppError,
  defaultAppId,
  defaultAppSaving,
  defaultAppWarning,
  installedPlugins,
  pluginCapabilities,
  pluginError,
  pluginLoading,
  pluginStatus,
  refreshPluginStatus,
  saveSelectedDefaultApp,
} from './plugin'
import { refreshRuntimeStatus, stopRuntimePolling } from './runtime'
import {
  actionNotice,
  accessibilityNotice,
  agentRunning,
  canControlDevice,
  capabilities,
  confirmRequest,
  connected,
  connectionMessage,
  deviceAvailable,
  deviceStatus,
  logs,
  mediaState,
  mediaText,
  nextRetryMs,
  observation,
  phase,
  playback,
  questionRequest,
  retryCount,
  runtimeError,
  runtimeItems,
  runtimeLoading,
  runtimeStatus,
  runtimeUpdatedAt,
  screenshot,
  searchError,
  searchKeyword,
  searchResults,
  searchSummary,
  searching,
  task,
} from './state'

let unloadBound = false

/** 在 App 挂载时调用；重复调用不会建立第二条连接。 */
function start(): void {
  startClient({
    onMessage: handleServerMessage,
    onStateChange: handleConnectionState,
  })
  // 插件能力是纯 HTTP 拉取，不依赖 WebSocket：断线重连后仍需刷新。
  void refreshPluginStatus()
  if (!unloadBound && typeof window !== 'undefined') {
    window.addEventListener('beforeunload', stop)
    unloadBound = true
  }
}

function stop(): void {
  stopClient()
  stopRuntimePolling()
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
    accessibilityNotice,
    confirmRequest,
    questionRequest,
    pluginStatus,
    activePlugin,
    pluginCapabilities,
    pluginLoading,
    pluginError,
    installedPlugins,
    defaultAppId,
    defaultAppWarning,
    candidateNotice,
    defaultAppSaving,
    defaultAppError,
    saveSelectedDefaultApp,
    start,
    stop,
    sendTask,
    cancelTask,
    runSearch,
    playResult,
    reconnectNow,
    playKeyword,
    playbackAction,
    stopPlayback,
    confirmAction,
    answerQuestion,
    dismissQuestion,
    deviceAction,
    tapNode,
    refreshDeviceStatus,
    requestAccessibilityEnable,
    refreshRuntimeStatus,
    refreshPluginStatus,
  }
}
