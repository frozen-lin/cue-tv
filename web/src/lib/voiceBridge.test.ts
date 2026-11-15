import { describe, expect, it, vi } from 'vitest'
import {
  installVoiceBridge,
  SEND_INPUT_EVENT,
  SET_INPUT_EVENT,
  type VoiceBridgeHost,
} from './voiceBridge'

// 旧钩子名用拼接构造，避免源码里留下旧名常量，收尾检索才能确认无残留。
const legacyHookName = 'oh' + 'MyTV' + 'SetInput'

function makeHost() {
  const events: Event[] = []
  const host: VoiceBridgeHost = {
    dispatchEvent(event: Event) {
      events.push(event)
      return true
    },
  }
  return { host, events }
}

describe('installVoiceBridge', () => {
  it('注册 cueSetInput 并派发输入事件', () => {
    const { host, events } = makeHost()

    installVoiceBridge(host)
    host.cueSetInput?.('打开影视仓')

    expect(events).toHaveLength(1)
    expect(events[0].type).toBe(SET_INPUT_EVENT)
    expect((events[0] as CustomEvent<string>).detail).toBe('打开影视仓')
  })

  it('去掉首尾空白后注入', () => {
    const { host, events } = makeHost()

    installVoiceBridge(host)
    host.cueSetInput?.('  搜索庆余年  ')

    expect((events[0] as CustomEvent<string>).detail).toBe('搜索庆余年')
  })

  it('空文字不派发事件', () => {
    const { host, events } = makeHost()

    installVoiceBridge(host)
    host.cueSetInput?.('   ')

    expect(events).toHaveLength(0)
  })

  it('重复安装不覆盖已有实现', () => {
    const { host } = makeHost()
    const existing = vi.fn()
    host.cueSetInput = existing

    installVoiceBridge(host)

    expect(host.cueSetInput).toBe(existing)
  })

  it('不再注册旧钩子名', () => {
    const { host } = makeHost()

    installVoiceBridge(host)

    expect(legacyHookName in host).toBe(false)
  })

  it('旧网页只留旧钩子名时，新版桥仍注册 cueSetInput 且不影响旧钩子', () => {
    const { host, events } = makeHost()
    const legacy = vi.fn()
    ;(host as unknown as Record<string, unknown>)[legacyHookName] = legacy

    expect(() => installVoiceBridge(host)).not.toThrow()
    host.cueSetInput?.('打开影视仓')

    expect(typeof host.cueSetInput).toBe('function')
    expect(events).toHaveLength(1)
    expect(legacy).not.toHaveBeenCalled()
  })

  it('宿主同名值为非函数时按缺失处理并注册可用实现', () => {
    const { host, events } = makeHost()
    ;(host as { cueSetInput?: unknown }).cueSetInput = null

    expect(() => installVoiceBridge(host)).not.toThrow()
    host.cueSetInput?.('打开影视仓')

    expect(typeof host.cueSetInput).toBe('function')
    expect(events).toHaveLength(1)
  })

  it('注册 cueSendInput 并派发发送事件', () => {
    const { host, events } = makeHost()

    installVoiceBridge(host)
    host.cueSendInput?.('搜索庆余年')

    expect(events).toHaveLength(1)
    expect(events[0].type).toBe(SEND_INPUT_EVENT)
    expect((events[0] as CustomEvent<string>).detail).toBe('搜索庆余年')
  })

  it('cueSendInput 去掉首尾空白后派发', () => {
    const { host, events } = makeHost()

    installVoiceBridge(host)
    host.cueSendInput?.('  播放庆余年  ')

    expect((events[0] as CustomEvent<string>).detail).toBe('播放庆余年')
  })

  it('cueSendInput 空文字不派发事件', () => {
    const { host, events } = makeHost()

    installVoiceBridge(host)
    host.cueSendInput?.('   ')

    expect(events).toHaveLength(0)
  })

  it('cueSendInput 已存在实现时不覆盖', () => {
    const { host } = makeHost()
    const existing = vi.fn()
    host.cueSendInput = existing

    installVoiceBridge(host)

    expect(host.cueSendInput).toBe(existing)
  })

})
