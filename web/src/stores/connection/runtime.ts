import { fetchRuntimeStatus, HttpStatusError } from '../../api/status'
import { buildRuntimeItems } from '../../lib/protocol'
import {
  RUNTIME_STATUS_POLL_MS,
  runtimeError,
  runtimeItems,
  runtimeLoading,
  runtimeStatus,
  runtimeUpdatedAt,
  toast,
} from './state'

let runtimeTimer: number | null = null
let lastRuntimeError = ''

export async function refreshRuntimeStatus(): Promise<void> {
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

export function startRuntimePolling(): void {
  stopRuntimePolling()
  runtimeTimer = window.setInterval(() => {
    void refreshRuntimeStatus()
  }, RUNTIME_STATUS_POLL_MS)
}

export function stopRuntimePolling(): void {
  if (runtimeTimer !== null) {
    window.clearInterval(runtimeTimer)
    runtimeTimer = null
  }
}
