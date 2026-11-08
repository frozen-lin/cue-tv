import { describe, expect, it } from 'vitest'
import { TvWebSocket, type ConnectionSnapshot } from './ws'
import type { ServerMessage } from './protocol'

class FakeSocket {
  readyState = 0
  onopen: (() => void) | null = null
  onclose: ((event: CloseEvent) => void) | null = null
  onmessage: ((event: MessageEvent) => void) | null = null
  onerror: (() => void) | null = null
  readonly sent: string[] = []

  constructor(readonly url: string) {}

  send(data: string): void {
    this.sent.push(data)
  }

  close(): void {
    this.readyState = 3
    this.onclose?.({ code: 1000, reason: '' } as CloseEvent)
  }

  open(): void {
    this.readyState = 1
    this.onopen?.()
  }

  deliver(data: string): void {
    this.onmessage?.({ data } as MessageEvent)
  }

  serverClose(code: number, reason: string): void {
    this.readyState = 3
    this.onclose?.({ code, reason } as CloseEvent)
  }
}

function setup() {
  const sockets: FakeSocket[] = []
  const snapshots: ConnectionSnapshot[] = []
  const messages: ServerMessage[] = []
  let scheduled: (() => void) | null = null
  let scheduledDelay = 0

  const client = new TvWebSocket(
    {
      onMessage: (message) => messages.push(message),
      onStateChange: (snapshot) => snapshots.push(snapshot),
    },
    {
      url: 'ws://test/ws',
      socketFactory: (url) => {
        const socket = new FakeSocket(url)
        sockets.push(socket)
        return socket as unknown as WebSocket
      },
      schedule: (callback, delayMs) => {
        scheduled = callback
        scheduledDelay = delayMs
        return 1
      },
      cancelSchedule: () => {
        scheduled = null
      },
    },
  )

  return {
    client,
    sockets,
    snapshots,
    messages,
    getDelay: () => scheduledDelay,
    runScheduled: () => {
      const callback = scheduled
      scheduled = null
      callback?.()
    },
  }
}

function lastSnapshot(snapshots: ConnectionSnapshot[]): ConnectionSnapshot {
  return snapshots[snapshots.length - 1]!
}

describe('TvWebSocket 重连状态机', () => {
  it('连接成功后解析消息，坏消息被忽略', () => {
    const harness = setup()
    harness.client.start()
    expect(harness.sockets).toHaveLength(1)
    expect(lastSnapshot(harness.snapshots).phase).toBe('connecting')

    harness.sockets[0]!.open()
    expect(lastSnapshot(harness.snapshots).phase).toBe('connected')

    harness.sockets[0]!.deliver('{"type":"state","state":"connected"}')
    harness.sockets[0]!.deliver('not json')
    expect(harness.messages).toEqual([{ type: 'state', state: 'connected' }])
  })

  it('普通断开按 500ms 退避后重连', () => {
    const harness = setup()
    harness.client.start()
    harness.sockets[0]!.open()
    harness.sockets[0]!.serverClose(1006, '')

    const snapshot = lastSnapshot(harness.snapshots)
    expect(snapshot.phase).toBe('reconnecting')
    expect(snapshot.retryCount).toBe(1)
    expect(harness.getDelay()).toBe(500)

    harness.runScheduled()
    expect(harness.sockets).toHaveLength(2)
    expect(lastSnapshot(harness.snapshots).phase).toBe('reconnecting')
  })

  it('重连成功后重置退避次数', () => {
    const harness = setup()
    harness.client.start()
    harness.sockets[0]!.serverClose(1006, '')
    harness.runScheduled()
    harness.sockets[1]!.open()
    expect(lastSnapshot(harness.snapshots)).toMatchObject({
      phase: 'connected',
      retryCount: 0,
    })
  })

  it('4401 进入认证错误且不再重连', () => {
    const harness = setup()
    harness.client.start()
    harness.sockets[0]!.serverClose(4401, '会话已过期')

    const snapshot = lastSnapshot(harness.snapshots)
    expect(snapshot.phase).toBe('auth-error')
    expect(snapshot.message).toContain('重新扫描')
    harness.runScheduled()
    expect(harness.sockets).toHaveLength(1)
  })

  it('1008 已有其他设备时停止连接', () => {
    const harness = setup()
    harness.client.start()
    harness.sockets[0]!.serverClose(1008, '已有其他设备正在控制电视')

    const snapshot = lastSnapshot(harness.snapshots)
    expect(snapshot.phase).toBe('auth-error')
    expect(snapshot.message).toContain('已有其他设备')
  })

  it('stop 后不再重连', () => {
    const harness = setup()
    harness.client.start()
    harness.client.stop()
    expect(lastSnapshot(harness.snapshots).phase).toBe('closed')
    harness.runScheduled()
    expect(harness.sockets).toHaveLength(1)
  })
})
