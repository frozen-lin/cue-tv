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

  lastCloseCode: number | null = null
  lastCloseReason = ''

  send(data: string): void {
    this.sent.push(data)
  }

  close(code = 1000, reason = ''): void {
    this.lastCloseCode = code
    this.lastCloseReason = reason
    this.readyState = 3
    this.onclose?.({ code, reason } as CloseEvent)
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

interface ScheduledTask {
  id: number
  callback: () => void
  delayMs: number
}

function setup() {
  const sockets: FakeSocket[] = []
  const snapshots: ConnectionSnapshot[] = []
  const messages: ServerMessage[] = []
  let tasks: ScheduledTask[] = []
  let nextTaskId = 1
  let currentTime = 0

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
        const id = nextTaskId
        nextTaskId += 1
        tasks.push({ id, callback, delayMs })
        return id
      },
      cancelSchedule: (handle) => {
        tasks = tasks.filter((task) => task.id !== handle)
      },
      heartbeatIntervalMs: 20_000,
      heartbeatTimeoutMs: 60_000,
      now: () => currentTime,
    },
  )

  return {
    client,
    sockets,
    snapshots,
    messages,
    /** 最近一次排期的延迟，用于断言退避间隔。 */
    getDelay: () => tasks[tasks.length - 1]?.delayMs ?? 0,
    runScheduled: () => {
      const task = tasks[tasks.length - 1]
      tasks = tasks.slice(0, -1)
      task?.callback()
    },
    /** 只跑心跳定时器（20 秒那个），不碰重连退避。 */
    runHeartbeat: () => {
      const task = tasks.find((item) => item.delayMs === 20_000)
      tasks = tasks.filter((item) => item !== task)
      task?.callback()
    },
    pendingHeartbeat: () => tasks.some((task) => task.delayMs === 20_000),
    advanceTime: (ms: number) => {
      currentTime += ms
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

  it('1008 被本机新连接顶替后停止连接', () => {
    const harness = setup()
    harness.client.start()
    harness.sockets[0]!.serverClose(1008, '控制权已被同一设备的新连接接管')

    const snapshot = lastSnapshot(harness.snapshots)
    expect(snapshot.phase).toBe('auth-error')
    expect(snapshot.message).toContain('本机新连接')
  })

  it('连接后按周期发送心跳 ping', () => {
    const harness = setup()
    harness.client.start()
    harness.sockets[0]!.open()

    harness.runHeartbeat()
    expect(harness.sockets[0]!.sent).toEqual(['{"type":"ping"}'])
    // 心跳是周期任务：跑完一次会排下一次，连接一直有入站帧可等。
    expect(harness.pendingHeartbeat()).toBe(true)
  })

  it('收到服务端消息会刷新心跳时限', () => {
    const harness = setup()
    harness.client.start()
    harness.sockets[0]!.open()

    // 先过 50 秒，再收到一条 pong，之后又过 30 秒仍未超过 60 秒时限。
    harness.advanceTime(50_000)
    harness.sockets[0]!.deliver('{"type":"pong"}')
    harness.advanceTime(30_000)

    harness.runHeartbeat()
    expect(harness.sockets[0]!.sent).toEqual(['{"type":"ping"}'])
    expect(harness.sockets[0]!.lastCloseCode).toBeNull()
  })

  it('心跳超时后主动断开并由退避重连接管', () => {
    const harness = setup()
    harness.client.start()
    harness.sockets[0]!.open()

    // 一整个心跳周期都没收到任何服务端消息，超过 60 秒时限。
    harness.advanceTime(60_000)
    harness.runHeartbeat()

    expect(harness.sockets[0]!.lastCloseCode).toBe(1001)
    expect(harness.sockets[0]!.lastCloseReason).toContain('心跳')
    expect(lastSnapshot(harness.snapshots).phase).toBe('reconnecting')
    expect(harness.getDelay()).toBe(500)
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
