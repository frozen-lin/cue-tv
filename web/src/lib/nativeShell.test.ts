import { describe, expect, it, vi } from 'vitest'
import {
  NATIVE_SHELL_BRIDGE_NAME,
  findNativeShell,
  requestNativePairing,
} from './nativeShell'

function makeHost(showPairing?: () => void) {
  return { [NATIVE_SHELL_BRIDGE_NAME]: { showPairing } }
}

describe('nativeShell', () => {
  it('原生壳存在时返回桥', () => {
    const host = makeHost(vi.fn())

    expect(findNativeShell(host)).toBe(host[NATIVE_SHELL_BRIDGE_NAME])
  })

  it('浏览器环境没有桥', () => {
    expect(findNativeShell({})).toBeNull()
    expect(requestNativePairing({})).toBe(false)
  })

  it('showPairing 不是函数时视为无桥', () => {
    expect(findNativeShell({ [NATIVE_SHELL_BRIDGE_NAME]: {} })).toBeNull()
  })

  it('requestNativePairing 调用桥并返回 true', () => {
    const showPairing = vi.fn()
    const host = makeHost(showPairing)

    expect(requestNativePairing(host)).toBe(true)
    expect(showPairing).toHaveBeenCalledOnce()
  })
})
