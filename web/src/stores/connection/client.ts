import type { ClientMessage, ServerMessage } from '../../api/protocol'
import { TvWebSocket, type ConnectionPhase } from '../../api/ws'

export interface ClientStateSnapshot {
  phase: ConnectionPhase
  message: string
  retryCount: number
  nextRetryMs: number | null
}

export interface ClientHandlers {
  onMessage: (message: ServerMessage) => void
  onStateChange: (snapshot: ClientStateSnapshot) => void
}

let client: TvWebSocket | null = null

/** 首次调用时创建连接对象；重复调用只重新启动同一条连接。 */
export function startClient(handlers: ClientHandlers): void {
  if (!client) {
    client = new TvWebSocket(handlers)
  }
  client.start()
}

export function stopClient(): void {
  client?.stop()
}

export function send(message: ClientMessage): boolean {
  return client?.send(message) ?? false
}
