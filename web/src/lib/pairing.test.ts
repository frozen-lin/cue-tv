import { describe, expect, it } from 'vitest'
import {
  authExpiredMessage,
  classifyPairingError,
  clearPairedMark,
  hasPairedBefore,
  markPaired,
  nextDeviceName,
  pairingTokenFromSearch,
  type PairingStorage,
} from './pairing'

function memoryStorage(initial: Record<string, string> = {}) {
  const values = new Map(Object.entries(initial))
  const storage: PairingStorage = {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => {
      values.set(key, value)
    },
    removeItem: (key) => {
      values.delete(key)
    },
  }
  return { storage, values }
}

describe('二维码令牌', () => {
  it('从查询串取出 pair 令牌', () => {
    expect(pairingTokenFromSearch('?pair=abc')).toBe('abc')
    expect(pairingTokenFromSearch('?from=qr&pair=abc')).toBe('abc')
  })

  it('没有令牌时返回空串', () => {
    expect(pairingTokenFromSearch('')).toBe('')
    expect(pairingTokenFromSearch('?pair=')).toBe('')
    expect(pairingTokenFromSearch('?other=1')).toBe('')
  })
})

describe('默认设备名', () => {
  it('首次配对用「手机 1」并记下序号', () => {
    const { storage, values } = memoryStorage()

    expect(nextDeviceName(storage)).toBe('手机 1')
    expect(values.get('cue.pairing.sequence')).toBe('1')
  })

  it('同一台手机再配对时序号递增', () => {
    const { storage, values } = memoryStorage({ 'cue.pairing.sequence': '2' })

    expect(nextDeviceName(storage)).toBe('手机 3')
    expect(values.get('cue.pairing.sequence')).toBe('3')
  })

  it('序号损坏时从 1 重新开始', () => {
    const { storage } = memoryStorage({ 'cue.pairing.sequence': 'oops' })

    expect(nextDeviceName(storage)).toBe('手机 1')
  })

  it('没有本地存储时仍返回可用的默认名', () => {
    expect(nextDeviceName(null)).toBe('手机 1')
  })
})

describe('曾配对标记', () => {
  it('配对成功后留下标记，清除后消失', () => {
    const { storage } = memoryStorage()

    expect(hasPairedBefore(storage)).toBe(false)
    markPaired(storage)
    expect(hasPairedBefore(storage)).toBe(true)
    clearPairedMark(storage)
    expect(hasPairedBefore(storage)).toBe(false)
  })
})

describe('4401 文案', () => {
  it('曾配对成功时说明本机已被电视移除', () => {
    expect(authExpiredMessage(true)).toBe('本机已被电视移除，请重新扫码')
  })

  it('没有配对记录时保留重新扫码的原有文案', () => {
    expect(authExpiredMessage(false)).toBe('会话已失效，请重新扫描电视上的二维码')
  })
})

describe('配对错误文案', () => {
  it('优先使用服务端返回的令牌失效说明', () => {
    expect(
      classifyPairingError(403, JSON.stringify({ error: '配对失败：令牌已过期，请重新扫码' })),
    ).toBe('配对失败：令牌已过期，请重新扫码')
  })

  it('没有响应体时按状态码给出固定文案', () => {
    expect(classifyPairingError(403)).toBe('二维码已失效，请重新扫码')
    expect(classifyPairingError(429)).toBe('请求过于频繁，请稍后再试')
    expect(classifyPairingError(400)).toContain('设备名')
  })
})
