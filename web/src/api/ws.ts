import type { ClientMessage, ServerMessage } from './protocol'
import { parseServerMessage } from './protocol'
import { classifyCloseEvent, nextReconnectDelay } from '../lib/protocol'

export type ConnectionPhase =
  | 'idle'
  | 'connecting'
  | 'connected'
  | 'reconnecting'
  | 'auth-error'
  | 'closed'

export interface ConnectionSnapshot {
  phase: ConnectionPhase
  message: string
  retryCount: number
  nextRetryMs: number | null
}

export interface TvWebSocketHandlers {
  onMessage: (message: ServerMessage) => void
  onStateChange: (snapshot: ConnectionSnapshot) => void
}

export interface TvWebSocketOptions {
  url?: string
  socketFactory?: (url: string) => WebSocket
  schedule?: (callback: () => void, delayMs: number) => number
  cancelSchedule?: (handle: number) => void
}

/**
 * 同源 WebSocket 连接：Cookie 由浏览器自动携带，断线按指数退避重连。
 * 认证类关闭码（4401、1008）不再重连，避免无意义地反复请求电视。
 */
export class TvWebSocket {
  private socket: WebSocket | null = null
  private retryCount = 0
  private retryTimer: number | null = null
  private stopped = false
  private readonly schedule: (callback: () => void, delayMs: number) => number
  private readonly cancelSchedule: (handle: number) => void
  private readonly socketFactory: (url: string) => WebSocket

  constructor(
    private readonly handlers: TvWebSocketHandlers,
    private readonly options: TvWebSocketOptions = {},
  ) {
    this.schedule = options.schedule ?? ((callback, delayMs) => window.setTimeout(callback, delayMs))
    this.cancelSchedule = options.cancelSchedule ?? ((handle) => window.clearTimeout(handle))
    this.socketFactory = options.socketFactory ?? ((url) => new WebSocket(url))
  }

  start(): void {
    this.stopped = false
    if (this.socket) {
      return
    }
    this.connect()
  }

  stop(): void {
    this.stopped = true
    if (this.retryTimer !== null) {
      this.cancelSchedule(this.retryTimer)
      this.retryTimer = null
    }
    const socket = this.socket
    this.socket = null
    socket?.close(1000, '页面关闭')
    this.emit('closed', '连接已关闭', null)
  }

  isConnected(): boolean {
    return this.socket?.readyState === WebSocket.OPEN
  }

  send(message: ClientMessage): boolean {
    if (!this.socket || this.socket.readyState !== WebSocket.OPEN) {
      return false
    }
    this.socket.send(JSON.stringify(message))
    return true
  }

  private connect(): void {
    if (this.stopped) {
      return
    }
    const url = this.options.url ?? defaultSocketUrl()
    this.emit(
      this.retryCount === 0 ? 'connecting' : 'reconnecting',
      this.retryCount === 0 ? '正在连接电视' : '正在重新连接电视',
      null,
    )

    let socket: WebSocket
    try {
      socket = this.socketFactory(url)
    } catch {
      this.handleClose(1006, '')
      return
    }
    this.socket = socket

    socket.onopen = () => {
      this.retryCount = 0
      this.emit('connected', '已连接电视', null)
    }
    socket.onmessage = (event: MessageEvent) => {
      if (typeof event.data !== 'string') {
        return
      }
      const message = parseServerMessage(event.data)
      if (message) {
        this.handlers.onMessage(message)
      }
    }
    socket.onclose = (event: CloseEvent) => {
      this.handleClose(event.code, event.reason)
    }
    socket.onerror = () => {
      // 浏览器随后会触发 onclose，由 onclose 统一决定重连。
    }
  }

  private handleClose(code: number, reason: string): void {
    this.socket = null
    if (this.stopped) {
      return
    }
    const classification = classifyCloseEvent(code, reason)
    if (!classification.retry) {
      this.emit('auth-error', classification.message, null)
      return
    }
    const delayMs = nextReconnectDelay(this.retryCount)
    this.retryCount += 1
    this.emit(
      'reconnecting',
      `连接已断开，${(delayMs / 1000).toFixed(1)} 秒后重连`,
      delayMs,
    )
    this.retryTimer = this.schedule(() => {
      this.retryTimer = null
      this.connect()
    }, delayMs)
  }

  private emit(phase: ConnectionPhase, message: string, nextRetryMs: number | null): void {
    this.handlers.onStateChange({
      phase,
      message,
      retryCount: this.retryCount,
      nextRetryMs,
    })
  }
}

function defaultSocketUrl(): string {
  const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws'
  return `${scheme}://${window.location.host}/ws`
}
