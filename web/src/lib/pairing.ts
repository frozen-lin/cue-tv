/**
 * 本机配对状态。
 *
 * 设备凭据是服务端下发的 HttpOnly Cookie，网页读不到也删不掉；本地只保存
 * 「这台手机配对过」的标记与设备名序号，用来区分 4401 的两种含义、给出默认设备名。
 */

import { parseErrorBody } from './protocol'
/** 与服务端 MAX_DEVICE_NAME_LENGTH 保持一致，超长会被配对接口拒绝。 */
export const MAX_DEVICE_NAME_LENGTH = 24

export const PAIRED_MARKER_KEY = 'cue.pairing.paired'
export const DEVICE_NAME_SEQUENCE_KEY = 'cue.pairing.sequence'

export interface PairingStorage {
  getItem: (key: string) => string | null
  setItem: (key: string, value: string) => void
  removeItem: (key: string) => void
}

/** 本地存储可能被隐私模式禁用，取不到时调用方按「无存储」降级处理。 */
export function defaultPairingStorage(): PairingStorage | null {
  if (typeof window === 'undefined') {
    return null
  }
  try {
    return window.localStorage ?? null
  } catch {
    return null
  }
}

/** 二维码链接形如 `/?pair=<token>`，令牌只在配对页使用。 */
export function pairingTokenFromSearch(search: string): string {
  return new URLSearchParams(search).get('pair')?.trim() ?? ''
}

/** 默认设备名「手机 N」：序号按本机配对次数递增，电视端列表里才分得清几台手机。 */
export function nextDeviceName(storage: PairingStorage | null = defaultPairingStorage()): string {
  const previous = Number.parseInt(storage?.getItem(DEVICE_NAME_SEQUENCE_KEY) ?? '', 10)
  const sequence = Number.isFinite(previous) && previous > 0 ? previous + 1 : 1
  storage?.setItem(DEVICE_NAME_SEQUENCE_KEY, String(sequence))
  return `手机 ${sequence}`
}

export function markPaired(storage: PairingStorage | null = defaultPairingStorage()): void {
  storage?.setItem(PAIRED_MARKER_KEY, '1')
}

export function hasPairedBefore(storage: PairingStorage | null = defaultPairingStorage()): boolean {
  return storage?.getItem(PAIRED_MARKER_KEY) === '1'
}

export function clearPairedMark(storage: PairingStorage | null = defaultPairingStorage()): void {
  storage?.removeItem(PAIRED_MARKER_KEY)
}

/**
 * 4401 的两种含义：本机曾配对成功，说明是电视端把本机移除了；
 * 没有配对记录，说明凭据在首次使用前就已失效（例如升级后旧 Cookie 作废）。
 */
export function authExpiredMessage(pairedBefore: boolean): string {
  if (pairedBefore) {
    return '本机已被电视移除，请重新扫码'
  }
  return '会话已失效，请重新扫描电视上的二维码'
}

/** 配对接口的错误提示：403 只表示二维码令牌失效，不能沿用配置接口的局域网文案。 */
export function classifyPairingError(status: number, body?: string): string {
  const detail = parseErrorBody(body)
  if (detail) {
    return detail
  }
  if (status === 400) {
    return `设备名不能为空，且不超过 ${MAX_DEVICE_NAME_LENGTH} 个字符`
  }
  if (status === 403) {
    return '二维码已失效，请重新扫码'
  }
  if (status === 429) {
    return '请求过于频繁，请稍后再试'
  }
  return `配对失败（${status}）`
}
