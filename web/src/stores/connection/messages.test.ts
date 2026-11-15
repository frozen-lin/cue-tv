import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { handleConnectionState, handleServerMessage } from './messages'
import { connectionMessage, task } from './state'

interface WindowStub {
  localStorage: {
    getItem: (key: string) => string | null
    setItem: (key: string, value: string) => void
    removeItem: (key: string) => void
  }
  setTimeout: (callback: () => void, delayMs: number) => number
  clearTimeout: (handle: number) => void
}

const globalWithWindow = globalThis as unknown as { window?: WindowStub }

describe('task_status 携带发起设备名', () => {
  beforeEach(() => {
    task.value = null
  })

  it('其他设备发起的任务在状态里带上设备名', () => {
    handleServerMessage({
      type: 'task_status',
      state: 'running',
      detail: '第 2 步：observe',
      updatedAtMillis: 1,
      ownerDeviceName: '客厅手机',
    })

    expect(task.value?.detail).toBe('「客厅手机」第 2 步：observe')
  })

  it('没有发起设备名时保持原文', () => {
    handleServerMessage({
      type: 'task_status',
      state: 'running',
      detail: '第 2 步：observe',
      updatedAtMillis: 1,
    })

    expect(task.value?.detail).toBe('第 2 步：observe')
  })
})

describe('4401 的提示文案', () => {
  let values: Map<string, string>
  let originalWindow: WindowStub | undefined

  beforeEach(() => {
    values = new Map()
    originalWindow = globalWithWindow.window
    globalWithWindow.window = {
      localStorage: {
        getItem: (key) => values.get(key) ?? null,
        setItem: (key, value) => {
          values.set(key, value)
        },
        removeItem: (key) => {
          values.delete(key)
        },
      },
      setTimeout: () => 1,
      clearTimeout: () => {},
    }
  })

  afterEach(() => {
    globalWithWindow.window = originalWindow
  })

  function closeWithAuthError(message: string) {
    handleConnectionState({ phase: 'auth-error', message, retryCount: 0, nextRetryMs: null })
  }

  it('本机没有配对记录时提示扫描二维码', () => {
    closeWithAuthError('会话已失效，请重新扫描电视上的二维码')

    expect(connectionMessage.value).toBe('会话已失效，请重新扫描电视上的二维码')
  })

  it('本机曾配对成功时提示已被电视移除', () => {
    values.set('cue.pairing.paired', '1')

    closeWithAuthError('会话已失效，请重新扫描电视上的二维码')

    expect(connectionMessage.value).toBe('本机已被电视移除，请重新扫码')
  })
})
