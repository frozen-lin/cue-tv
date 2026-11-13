import { describe, expect, it, vi } from 'vitest'
import { installVoiceBridge, SET_INPUT_EVENT, type VoiceBridgeHost } from './voiceBridge'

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
  it('注册 ohMyTVSetInput 并派发输入事件', () => {
    const { host, events } = makeHost()

    installVoiceBridge(host)
    host.ohMyTVSetInput?.('打开影视仓')

    expect(events).toHaveLength(1)
    expect(events[0].type).toBe(SET_INPUT_EVENT)
    expect((events[0] as CustomEvent<string>).detail).toBe('打开影视仓')
  })

  it('去掉首尾空白后注入', () => {
    const { host, events } = makeHost()

    installVoiceBridge(host)
    host.ohMyTVSetInput?.('  搜索庆余年  ')

    expect((events[0] as CustomEvent<string>).detail).toBe('搜索庆余年')
  })

  it('空文字不派发事件', () => {
    const { host, events } = makeHost()

    installVoiceBridge(host)
    host.ohMyTVSetInput?.('   ')

    expect(events).toHaveLength(0)
  })

  it('重复安装不覆盖已有实现', () => {
    const { host } = makeHost()
    const existing = vi.fn()
    host.ohMyTVSetInput = existing

    installVoiceBridge(host)

    expect(host.ohMyTVSetInput).toBe(existing)
  })
})
