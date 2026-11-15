import { ref } from 'vue'
import * as api from '../api/pairingApi'
import {
  clearPairedMark,
  markPaired,
  nextDeviceName,
  pairingTokenFromSearch,
} from '../lib/pairing'
import { useConnection } from './connection'

/** 是否显示配对页；配对成功后由 App 切回主界面并建立连接。 */
const active = ref(false)
/** 二维码令牌；为空表示本机刚清除配对，只能重新扫码。 */
const token = ref('')
const deviceName = ref('')
const submitting = ref(false)
const error = ref('')

function messageOf(cause: unknown, fallback: string): string {
  return cause instanceof Error ? cause.message : fallback
}

function currentSearch(): string {
  return typeof window === 'undefined' ? '' : window.location.search
}

/** 配对成功后去掉地址里的令牌，避免刷新页面又回到配对页。 */
function forgetPairingToken(): void {
  if (typeof window === 'undefined' || !window.history?.replaceState) {
    return
  }
  window.history.replaceState(null, '', window.location.pathname)
}

/**
 * 扫码后进入配对页：令牌来自二维码链接，设备名给一个本机递增的默认值。
 * 没有令牌时返回 false，页面照常连接电视。
 */
function openFromUrl(search: string = currentSearch()): boolean {
  const fromUrl = pairingTokenFromSearch(search)
  if (!fromUrl) {
    return false
  }
  token.value = fromUrl
  deviceName.value = nextDeviceName()
  error.value = ''
  active.value = true
  return true
}

/** 提交设备名完成配对；失败时留在配对页并按状态码给出提示。 */
async function submit(): Promise<boolean> {
  const name = deviceName.value.trim()
  if (!name) {
    error.value = '请先填写设备名'
    return false
  }
  submitting.value = true
  error.value = ''
  try {
    await api.submitPairing(token.value, name)
    markPaired()
    forgetPairingToken()
    token.value = ''
    active.value = false
    return true
  } catch (cause) {
    error.value = messageOf(cause, '配对失败，请重新扫码')
    return false
  } finally {
    submitting.value = false
  }
}

/**
 * 清除本机配对：Cookie 是 HttpOnly，只能请服务端下发清除指令，
 * 随后断开连接并回到配对页。电视端的已配对设备保持不动。
 */
async function clearLocalPairing(): Promise<void> {
  await api.clearPairing()
  clearPairedMark()
  useConnection().stop()
  token.value = ''
  deviceName.value = ''
  error.value = ''
  active.value = true
}

export function usePairing() {
  return {
    active,
    token,
    deviceName,
    submitting,
    error,
    openFromUrl,
    submit,
    clearLocalPairing,
  }
}
