import { Client } from '@stomp/stompjs'
import { validAccessToken } from './api'

export type SocketStatus = 'connecting' | 'online' | 'offline'
export interface ServerEvent { type: string; data: any }

export interface RealtimeHandlers {
  onStatus(s: SocketStatus): void
  onConnected(): void
  onEvent(e: ServerEvent): void
  onPresence(p: { userId: string; online: boolean }): void
  onError(e: { code: string; message: string }): void
}

/** Exponential backoff with jitter: after a server restart 10k clients must not all return in the same second. */
export function backoffDelay(attempt: number): number {
  const cap = Math.min(30_000, 1_000 * 2 ** attempt)
  return Math.round(cap * (0.5 + Math.random() * 0.5))
}

export function createRealtime(h: RealtimeHandlers) {
  let attempt = 0
  const proto = location.protocol === 'https:' ? 'wss' : 'ws'
  const client = new Client({
    brokerURL: `${proto}://${location.host}/ws`,
    reconnectDelay: 1_000,
    heartbeatIncoming: 10_000,
    heartbeatOutgoing: 10_000,
    beforeConnect: async () => {
      h.onStatus('connecting')
      const token = await validAccessToken() // refreshes if the access token is about to expire
      if (!token) { void client.deactivate(); return }
      client.connectHeaders = { Authorization: `Bearer ${token}` }
    },
    onConnect: () => {
      attempt = 0
      client.subscribe('/user/queue/events', (m) => h.onEvent(JSON.parse(m.body)))
      client.subscribe('/user/queue/errors', (m) => h.onError(JSON.parse(m.body)))
      client.subscribe('/topic/presence', (m) => h.onPresence(JSON.parse(m.body)))
      h.onStatus('online')
      h.onConnected()
    },
    onWebSocketClose: () => {
      h.onStatus('offline')
      client.reconnectDelay = backoffDelay(attempt++)
    },
    onStompError: (f) => h.onError({ code: 'SOCKET', message: f.headers['message'] ?? 'Socket error' }),
  })
  client.activate()

  const onOnline = () => { if (!client.connected) client.reconnectDelay = 200 }
  window.addEventListener('online', onOnline)

  return {
    connected: () => client.connected,
    publish(destination: string, body: unknown): boolean {
      if (!client.connected) return false
      client.publish({ destination, body: JSON.stringify(body) })
      return true
    },
    stop() {
      window.removeEventListener('online', onOnline)
      void client.deactivate()
    },
  }
}
export type Realtime = ReturnType<typeof createRealtime>
