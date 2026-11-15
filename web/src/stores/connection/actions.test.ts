import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest'
import { reconnectNow } from './actions'
import { phase, retryCount } from './state'

interface WindowStub {
  location: { reload: () => void }
  CuePhone?: { showPairing: () => void }
}

const globalWithWindow = globalThis as unknown as { window?: WindowStub }

describe('reconnectNow', () => {
  let reload: Mock
  let showPairing: Mock
  let originalWindow: WindowStub | undefined

  beforeEach(() => {
    reload = vi.fn()
    showPairing = vi.fn()
    originalWindow = globalWithWindow.window
    globalWithWindow.window = {
      location: { reload },
      CuePhone: { showPairing },
    }
    phase.value = 'reconnecting'
    retryCount.value = 0
  })

  afterEach(() => {
    globalWithWindow.window = originalWindow
  })

  it('重连次数较少时刷新页面重试', () => {
    retryCount.value = 4

    reconnectNow()

    expect(reload).toHaveBeenCalledOnce()
    expect(showPairing).not.toHaveBeenCalled()
  })

  it('长时间重连失败时回原生配对面板', () => {
    retryCount.value = 5

    reconnectNow()

    expect(showPairing).toHaveBeenCalledOnce()
    expect(reload).not.toHaveBeenCalled()
  })

  it('会话失效时回原生配对面板', () => {
    phase.value = 'auth-error'

    reconnectNow()

    expect(showPairing).toHaveBeenCalledOnce()
    expect(reload).not.toHaveBeenCalled()
  })

  it('非原生环境刷新页面重试', () => {
    phase.value = 'auth-error'
    delete globalWithWindow.window?.CuePhone

    reconnectNow()

    expect(reload).toHaveBeenCalledOnce()
    expect(showPairing).not.toHaveBeenCalled()
  })
})
