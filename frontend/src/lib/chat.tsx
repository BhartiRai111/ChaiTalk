import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { api, post } from './api'
import { useAuth } from './auth'
import { createRealtime, type Realtime, type ServerEvent, type SocketStatus } from './realtime'
import { applyTheme } from './theme'
import type { AppNotification, Attachment, Conversation, Invite, Member, Message, MessagePage, Settings, Workspace } from '../types'

const PAGE = 30
const MAX_TRIES = 5
const isPending = (m: Message) => m.id.startsWith('tmp-')

/** Server messages ordered by id (ObjectId = time-ordered), unsent ones after them. */
function normalize(list: Message[]): Message[] {
  const real = list.filter((m) => !isPending(m)).sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
  const pending = list.filter(isPending).sort((a, b) => a.createdAt.localeCompare(b.createdAt))
  return [...real, ...pending]
}

function upsert(list: Message[], msg: Message): Message[] {
  if (list.some((m) => m.id === msg.id)) return list
  const without = list.filter((m) => !(isPending(m) && m.clientMessageId === msg.clientMessageId))
  return normalize([...without, msg])
}

interface OutboxItem { conversationId: string; content: string; replyToId: string | null; attachmentIds: string[]; tries: number; lastTry: number }

/** Replace messages we already have by their fresh version (edits/reactions/deletes), add unknown ones. */
function mergeFresh(list: Message[], fresh: Message[]): Message[] {
  const byId = new Map(fresh.map((m) => [m.id, m]))
  const merged = list.map((m) => byId.get(m.id) ?? m)
  return fresh.reduce((acc, m) => (acc.some((x) => x.id === m.id) ? acc : upsert(acc, m)), merged)
}

interface ChatCtx {
  me: string
  status: SocketStatus
  workspaces: Workspace[]
  activeWorkspace: Workspace | null
  selectWorkspace(id: string): void
  invites: Invite[]
  conversations: Conversation[]
  activeId: string | null
  open(id: string | null): void
  messages: Record<string, Message[]>
  hasMore: Record<string, boolean>
  members: Record<string, Member[]>
  typing: Record<string, string[]>
  online: Set<string>
  names: Record<string, string>
  avatars: Record<string, string | null | undefined>
  send(conversationId: string, content: string, opts?: { replyTo?: Message | null; attachments?: Attachment[] }): void
  edit(messageId: string, content: string): Promise<void>
  remove(messageId: string): Promise<void>
  react(message: Message, emoji: string): Promise<void>
  pin(message: Message): Promise<void>
  retry(conversationId: string, clientMessageId: string): void
  loadOlder(conversationId: string): Promise<void>
  setTyping(conversationId: string, typing: boolean): void
  refresh(): Promise<void>
  refreshWorkspaces(): Promise<void>
  startDm(userId: string): Promise<void>
  leave(conversationId: string): Promise<void>
  reloadMembers(conversationId: string): Promise<void>
  notifications: AppNotification[]
  unreadNotifications: number
  openNotification(n: AppNotification): void
  markNotificationRead(id: string): Promise<void>
  markAllNotificationsRead(): Promise<void>
  settings: Settings | null
  saveSettings(patch: Partial<Settings>): Promise<void>
  setMuted(conversationId: string, muted: boolean): Promise<void>
  setBlocked(userId: string, blocked: boolean): Promise<void>
}

/** Pop a browser notification only if the user opted in, allowed it, and isn't already looking at that conversation. */
function desktopNotify(title: string, body: string, conversationId: string | null, active: string | null) {
  if (typeof Notification === 'undefined' || Notification.permission !== 'granted') return
  if (document.visibilityState === 'visible' && active === conversationId) return
  const n = new Notification(title, { body, tag: conversationId ?? 'chaitalk' })
  n.onclick = () => { window.focus(); n.close() }
}

const Ctx = createContext<ChatCtx>(null!)
export const useChat = () => useContext(Ctx)

export function ChatProvider({ children }: { children: ReactNode }) {
  const { user } = useAuth()
  const me = user!.id

  const [status, setStatus] = useState<SocketStatus>('connecting')
  const [workspaces, setWorkspaces] = useState<Workspace[]>([])
  const [activeWsId, setActiveWsId] = useState<string | null>(localStorage.getItem('chaitalk.ws'))
  const [invites, setInvites] = useState<Invite[]>([])
  const [conversations, setConversations] = useState<Conversation[]>([])
  const [activeId, setActiveId] = useState<string | null>(null)
  const [messages, setMessages] = useState<Record<string, Message[]>>({})
  const [hasMore, setHasMore] = useState<Record<string, boolean>>({})
  const [members, setMembers] = useState<Record<string, Member[]>>({})
  const [typing, setTypingState] = useState<Record<string, string[]>>({})
  const [online, setOnline] = useState<Set<string>>(new Set())
  const [names, setNames] = useState<Record<string, string>>({})
  const [avatars, setAvatars] = useState<Record<string, string | null | undefined>>({})
  const [notifications, setNotifications] = useState<AppNotification[]>([])
  const [unreadNotifications, setUnreadNotifications] = useState(0)
  const [settings, setSettings] = useState<Settings | null>(null)

  // Refs give long-lived socket callbacks access to the latest state without re-subscribing.
  const rt = useRef<Realtime | null>(null)
  const activeRef = useRef<string | null>(null)
  const convsRef = useRef<Conversation[]>([])
  const msgsRef = useRef<Record<string, Message[]>>({})
  const outbox = useRef(new Map<string, OutboxItem>())
  const readSent = useRef(new Map<string, string>())
  const typingTimers = useRef(new Map<string, number>())
  const lastTypingSent = useRef(0)
  const namesRef = useRef<Record<string, string>>({})
  activeRef.current = activeId
  convsRef.current = conversations
  msgsRef.current = messages
  namesRef.current = names
  const settingsRef = useRef<Settings | null>(null)
  settingsRef.current = settings

  const activeWorkspace = useMemo(
    () => workspaces.find((w) => w.id === activeWsId) ?? workspaces[0] ?? null, [workspaces, activeWsId])

  // ---------- loading ----------
  const refreshWorkspaces = useCallback(async () => {
    const [ws, inv] = await Promise.all([api<Workspace[]>('/api/workspaces'), api<Invite[]>('/api/invites')])
    setWorkspaces(ws)
    setInvites(inv)
  }, [])

  const learnNames = useCallback((convs: Conversation[]) => {
    setNames((n) => {
      const next = { ...n }
      for (const c of convs) if (c.peer) next[c.peer.id] = c.peer.name
      return next
    })
    setAvatars((a) => {
      const next = { ...a }
      for (const c of convs) if (c.peer) next[c.peer.id] = c.peer.avatarFileId
      return next
    })
  }, [])

  const refresh = useCallback(async () => {
    const convs = await api<Conversation[]>('/api/conversations')
    setConversations(convs)
    learnNames(convs)
  }, [learnNames])

  const loadNotifications = useCallback(async () => {
    const [list, count] = await Promise.all([api<AppNotification[]>('/api/notifications'), api<{ count: number }>('/api/notifications/unread-count')])
    setNotifications(list)
    setUnreadNotifications(count.count)
  }, [])

  const loadSettings = useCallback(async () => {
    const s = await api<Settings>('/api/settings')
    setSettings(s)
    applyTheme(s.theme) // the account's theme follows the user to every device
  }, [])

  const loadMembers = useCallback(async (id: string) => {
    const m = await api<Member[]>(`/api/conversations/${id}/members`)
    setMembers((x) => ({ ...x, [id]: m }))
    setNames((n) => ({ ...n, ...Object.fromEntries(m.map((u) => [u.userId, u.name])) }))
    setAvatars((a) => ({ ...a, ...Object.fromEntries(m.map((u) => [u.userId, u.avatarFileId])) }))
  }, [])

  const loadLatest = useCallback(async (id: string) => {
    const page = await api<MessagePage>(`/api/conversations/${id}/messages?limit=${PAGE}`)
    setMessages((m) => ({ ...m, [id]: normalize([...page.messages, ...(m[id] ?? []).filter(isPending)]) }))
    setHasMore((h) => ({ ...h, [id]: page.hasMore }))
  }, [])

  const loadOlder = useCallback(async (id: string) => {
    const first = (msgsRef.current[id] ?? []).find((m) => !isPending(m))
    if (!first) return
    const page = await api<MessagePage>(`/api/conversations/${id}/messages?before=${first.id}&limit=${PAGE}`)
    setMessages((m) => ({ ...m, [id]: normalize([...page.messages, ...(m[id] ?? [])]) }))
    setHasMore((h) => ({ ...h, [id]: page.hasMore }))
  }, [])

  /** After a reconnect: fetch only what we missed (cursor `after`), per loaded conversation. */
  const resync = useCallback(async () => {
    await Promise.all([refresh(), refreshWorkspaces(), loadNotifications(), loadSettings()]).catch(() => {})
    for (const [id, list] of Object.entries(msgsRef.current)) {
      const last = [...list].reverse().find((m) => !isPending(m))
      if (!last) continue
      try {
        let after = last.id
        for (;;) {
          const page = await api<MessagePage>(`/api/conversations/${id}/messages?after=${after}&limit=100`)
          if (page.messages.length === 0) break
          setMessages((m) => ({ ...m, [id]: page.messages.reduce(upsert, m[id] ?? []) }))
          after = page.messages[page.messages.length - 1].id
          if (!page.hasMore) break
        }
        // edits, reactions and deletes of OLD messages happened while we were away: refresh the newest page too
        const latest = await api<MessagePage>(`/api/conversations/${id}/messages?limit=50`)
        setMessages((m) => ({ ...m, [id]: mergeFresh(m[id] ?? [], latest.messages) }))
      } catch { /* conversation may be gone; next resync will retry */ }
    }
    const peers = convsRef.current.flatMap((c) => (c.peer ? [c.peer.id] : []))
    if (peers.length) {
      api<string[]>(`/api/presence?userIds=${peers.join(',')}`).then((ids) => setOnline(new Set(ids))).catch(() => {})
    }
  }, [refresh, refreshWorkspaces, loadNotifications, loadSettings])

  // ---------- reading ----------
  const markRead = useCallback((conversationId: string, messageId: string) => {
    if (readSent.current.get(conversationId) === messageId) return
    readSent.current.set(conversationId, messageId)
    setConversations((cs) => cs.map((c) => (c.id === conversationId ? { ...c, unreadCount: 0, lastReadMessageId: messageId } : c)))
    const body = { conversationId, messageId }
    if (!rt.current?.publish('/app/chat.read', body)) {
      void post(`/api/conversations/${conversationId}/read`, { messageId }).catch(() => readSent.current.delete(conversationId))
    }
  }, [])

  const readLatestIfVisible = useCallback((conversationId: string) => {
    if (document.visibilityState !== 'visible' || activeRef.current !== conversationId) return
    const last = [...(msgsRef.current[conversationId] ?? [])].reverse().find((m) => !isPending(m))
    if (last) markRead(conversationId, last.id)
  }, [markRead])

  // ---------- incoming events ----------
  const onEvent = useCallback((e: ServerEvent) => {
    switch (e.type) {
      case 'MESSAGE_NEW': {
        const msg = e.data as Message
        if (!namesRef.current[msg.senderId]) void loadMembers(msg.conversationId).catch(() => {}) // someone joined after we opened it
        outbox.current.delete(msg.clientMessageId)
        setMessages((m) => (m[msg.conversationId] ? { ...m, [msg.conversationId]: upsert(m[msg.conversationId], msg) } : m))
        const known = convsRef.current.some((c) => c.id === msg.conversationId)
        if (!known) { void refresh(); break }
        setConversations((cs) => cs.map((c) => c.id !== msg.conversationId ? c : {
          ...c, lastMessageAt: msg.createdAt, lastMessagePreview: msg.content.slice(0, 80),
          unreadCount: msg.senderId === me || activeRef.current === msg.conversationId ? c.unreadCount : c.unreadCount + 1,
        }))
        if (msg.senderId !== me) {
          const conv = convsRef.current.find((c) => c.id === msg.conversationId)
          if (conv?.type === 'DIRECT') {
            rt.current?.publish('/app/chat.delivered', { conversationId: msg.conversationId, messageId: msg.id })
            const st = settingsRef.current
            if (st?.desktop && st.notifyDirectMessages && !conv.muted) desktopNotify(conv.peer?.name ?? 'New message', msg.content.slice(0, 120), conv.id, activeRef.current)
          }
          // let state settle, then mark as read if this is the open, visible conversation
          setTimeout(() => readLatestIfVisible(msg.conversationId), 0)
        }
        break
      }
      case 'MESSAGE_UPDATED': {
        const msg = e.data as Message
        setMessages((m) => (m[msg.conversationId] ? { ...m, [msg.conversationId]: mergeFresh(m[msg.conversationId], [msg]) } : m))
        break
      }
      case 'READ': {
        const d = e.data as { conversationId: string; userId: string; messageId: string; unreadCount: number }
        if (d.userId === me) {
          setConversations((cs) => cs.map((c) => (c.id === d.conversationId ? { ...c, unreadCount: d.unreadCount, lastReadMessageId: d.messageId } : c)))
        }
        setMembers((x) => x[d.conversationId]
          ? { ...x, [d.conversationId]: x[d.conversationId].map((u) => (u.userId === d.userId ? { ...u, lastReadMessageId: d.messageId } : u)) } : x)
        break
      }
      case 'DELIVERED': {
        const d = e.data as { conversationId: string; userId: string; messageId: string }
        setMembers((x) => x[d.conversationId]
          ? { ...x, [d.conversationId]: x[d.conversationId].map((u) => (u.userId === d.userId ? { ...u, lastDeliveredMessageId: d.messageId } : u)) } : x)
        break
      }
      case 'TYPING': {
        const d = e.data as { conversationId: string; userId: string; typing: boolean }
        if (!namesRef.current[d.userId]) void loadMembers(d.conversationId).catch(() => {})
        const key = `${d.conversationId}:${d.userId}`
        window.clearTimeout(typingTimers.current.get(key))
        const set = (on: boolean) => setTypingState((t) => {
          const cur = (t[d.conversationId] ?? []).filter((u) => u !== d.userId)
          return { ...t, [d.conversationId]: on ? [...cur, d.userId] : cur }
        })
        set(d.typing)
        // typing indicators expire on their own so a lost "stopped typing" frame cannot stick forever
        if (d.typing) typingTimers.current.set(key, window.setTimeout(() => set(false), 4000))
        break
      }
      case 'CONVERSATIONS_CHANGED': void refresh(); break
      case 'INVITE_NEW': void refreshWorkspaces(); break
      case 'NOTIFICATION_NEW': {
        const n = e.data as AppNotification
        setNotifications((l) => (l.some((x) => x.id === n.id) ? l : [n, ...l]))
        setUnreadNotifications((c) => c + 1)
        if (settingsRef.current?.desktop) {
          const what = n.type === 'MENTION' ? 'mentioned you' : n.type === 'REPLY' ? 'replied to you' : 'invited you'
          desktopNotify(`${n.actorName} ${what}`, n.snippet, n.conversationId, activeRef.current)
        }
        break
      }
      case 'NOTIFICATIONS_CHANGED': void loadNotifications().catch(() => {}); break
      case 'SETTINGS_CHANGED': void Promise.all([loadSettings(), refresh()]).catch(() => {}); break
    }
  }, [me, refresh, refreshWorkspaces, readLatestIfVisible, loadMembers, loadNotifications, loadSettings])

  // ---------- socket lifecycle ----------
  const handlers = useRef({ onEvent, resync })
  handlers.current = { onEvent, resync }
  useEffect(() => {
    rt.current = createRealtime({
      onStatus: setStatus,
      onConnected: () => void handlers.current.resync(),
      onEvent: (e) => handlers.current.onEvent(e),
      onPresence: (p) => setOnline((s) => { const n = new Set(s); if (p.online) n.add(p.userId); else n.delete(p.userId); return n }),
      onError: (err) => {
        // The server refused a send for good (blocked, no longer a member, ...). Retrying can't help, so fail the
        // oldest in-flight message right away instead of letting it spin for ~45s. (Errors carry no message id, but
        // the server handles one user's sends in order, so FIFO is the right match.)
        if (!['FORBIDDEN', 'NOT_FOUND', 'VALIDATION_FAILED'].includes(err.code)) return
        const now = Date.now()
        for (const [cid, item] of outbox.current) {
          if (item.tries === 0 || now - item.lastTry > 10000) continue
          outbox.current.delete(cid)
          setMessages((m) => ({ ...m, [item.conversationId]: (m[item.conversationId] ?? []).map((x) => (x.clientMessageId === cid ? { ...x, status: 'failed' } : x)) }))
          break
        }
      },
    })
    void refreshWorkspaces()
    void loadNotifications().catch(() => {})
    void loadSettings().catch(() => {})
    return () => { rt.current?.stop(); rt.current = null }
  }, [refreshWorkspaces, loadNotifications, loadSettings])

  // ---------- sending with retry ----------
  const deliver = useCallback((clientMessageId: string) => {
    const item = outbox.current.get(clientMessageId)
    if (!item) return
    item.tries++
    item.lastTry = Date.now()
    const body = { conversationId: item.conversationId, content: item.content, clientMessageId, replyToId: item.replyToId, attachmentIds: item.attachmentIds }
    if (rt.current?.publish('/app/chat.send', body)) return
    // socket down: fall back to REST (idempotent thanks to clientMessageId)
    post<Message>(`/api/conversations/${item.conversationId}/messages`, { content: item.content, clientMessageId, replyToId: item.replyToId, attachmentIds: item.attachmentIds })
      .then((msg) => onEvent({ type: 'MESSAGE_NEW', data: msg }))
      .catch(() => {})
  }, [onEvent])

  useEffect(() => {
    const t = window.setInterval(() => {
      for (const [cid, item] of outbox.current) {
        if (Date.now() - item.lastTry < 3000 * item.tries) continue
        if (item.tries >= MAX_TRIES) {
          outbox.current.delete(cid)
          setMessages((m) => ({ ...m, [item.conversationId]: (m[item.conversationId] ?? []).map((x) => (x.clientMessageId === cid ? { ...x, status: 'failed' } : x)) }))
        } else deliver(cid)
      }
    }, 1000)
    return () => window.clearInterval(t)
  }, [deliver])

  const send = useCallback((conversationId: string, raw: string, opts?: { replyTo?: Message | null; attachments?: Attachment[] }) => {
    const content = raw.trim()
    const attachments = opts?.attachments ?? []
    if (!content && attachments.length === 0) return
    const clientMessageId = crypto.randomUUID()
    const replyTo = opts?.replyTo ?? null
    const pending: Message = {
      id: `tmp-${clientMessageId}`, conversationId, senderId: me, clientMessageId, content, createdAt: new Date().toISOString(),
      status: 'sending', replyToId: replyTo?.id ?? null,
      replyPreview: replyTo ? { id: replyTo.id, senderId: replyTo.senderId, snippet: replyTo.content.slice(0, 100), deleted: false } : null,
      editedAt: null, deleted: false, pinned: false, pinnedBy: null, reactions: {}, attachments,
    }
    setMessages((m) => ({ ...m, [conversationId]: normalize([...(m[conversationId] ?? []), pending]) }))
    outbox.current.set(clientMessageId, { conversationId, content, replyToId: pending.replyToId, attachmentIds: attachments.map((a) => a.id), tries: 0, lastTry: 0 })
    deliver(clientMessageId)
  }, [me, deliver])

  // Edits, deletes, reactions and pins go over REST; the server pushes MESSAGE_UPDATED to everyone, including us.
  const applyUpdate = useCallback((msg: Message) => onEvent({ type: 'MESSAGE_UPDATED', data: msg }), [onEvent])
  const edit = useCallback(async (id: string, content: string) => applyUpdate(await api<Message>(`/api/messages/${id}`, { method: 'PATCH', body: JSON.stringify({ content }) })), [applyUpdate])
  const remove = useCallback(async (id: string) => applyUpdate(await api<Message>(`/api/messages/${id}`, { method: 'DELETE' })), [applyUpdate])
  const react = useCallback(async (m: Message, emoji: string) => {
    const mine = m.reactions[emoji]?.includes(me)
    applyUpdate(await api<Message>(`/api/messages/${m.id}/reactions/${encodeURIComponent(emoji)}`, { method: mine ? 'DELETE' : 'PUT' }))
  }, [me, applyUpdate])
  const pin = useCallback(async (m: Message) => applyUpdate(await api<Message>(`/api/messages/${m.id}/pin`, { method: m.pinned ? 'DELETE' : 'PUT' })), [applyUpdate])

  const retry = useCallback((conversationId: string, clientMessageId: string) => {
    const msg = (msgsRef.current[conversationId] ?? []).find((m) => m.clientMessageId === clientMessageId)
    if (!msg) return
    setMessages((m) => ({ ...m, [conversationId]: m[conversationId].map((x) => (x.clientMessageId === clientMessageId ? { ...x, status: 'sending' } : x)) }))
    outbox.current.set(clientMessageId, { conversationId, content: msg.content, replyToId: msg.replyToId, attachmentIds: msg.attachments.map((a) => a.id), tries: 0, lastTry: 0 })
    deliver(clientMessageId)
  }, [deliver])

  const setTyping = useCallback((conversationId: string, isTyping: boolean) => {
    const now = Date.now()
    // throttle: at most one "typing" frame per 2s per client, never one per keystroke
    if (isTyping && now - lastTypingSent.current < 2000) return
    lastTypingSent.current = isTyping ? now : 0
    rt.current?.publish('/app/chat.typing', { conversationId, typing: isTyping })
  }, [])

  // ---------- navigation ----------
  const open = useCallback((id: string | null) => {
    setActiveId(id)
    if (!id) return
    if (!msgsRef.current[id]) void loadLatest(id).then(() => readLatestIfVisible(id))
    else readLatestIfVisible(id)
    void loadMembers(id).catch(() => {})
  }, [loadLatest, loadMembers, readLatestIfVisible])

  useEffect(() => { // new messages arriving in the open conversation, or tab regaining focus
    if (activeId) readLatestIfVisible(activeId)
    const onVis = () => activeId && readLatestIfVisible(activeId)
    document.addEventListener('visibilitychange', onVis)
    return () => document.removeEventListener('visibilitychange', onVis)
  }, [activeId, messages, readLatestIfVisible])

  const selectWorkspace = useCallback((id: string) => {
    localStorage.setItem('chaitalk.ws', id)
    setActiveWsId(id)
    setActiveId(null)
  }, [])

  const startDm = useCallback(async (userId: string) => {
    const c = await post<Conversation>('/api/dms', { userId })
    await refresh()
    open(c.id)
  }, [refresh, open])

  const leave = useCallback(async (id: string) => {
    await post(`/api/channels/${id}/leave`)
    setActiveId(null)
    await refresh()
  }, [refresh])

  const markNotificationRead = useCallback(async (id: string) => {
    setNotifications((l) => l.map((n) => (n.id === id ? { ...n, read: true } : n)))
    setUnreadNotifications((c) => Math.max(0, c - 1))
    try { await post(`/api/notifications/${id}/read`) } catch { void loadNotifications().catch(() => {}) }
  }, [loadNotifications])

  const markAllNotificationsRead = useCallback(async () => {
    setNotifications((l) => l.map((n) => ({ ...n, read: true })))
    setUnreadNotifications(0)
    try { await post('/api/notifications/read-all') } catch { void loadNotifications().catch(() => {}) }
  }, [loadNotifications])

  const openNotification = useCallback((n: AppNotification) => {
    if (n.conversationId) open(n.conversationId)
    if (!n.read) void markNotificationRead(n.id)
  }, [open, markNotificationRead])

  const saveSettings = useCallback(async (patch: Partial<Settings>) => {
    const cur = settingsRef.current
    if (!cur) return
    const next = { ...cur, ...patch }
    setSettings(next) // optimistic; the server answer below is the truth
    if (patch.theme) applyTheme(patch.theme)
    try {
      const saved = await api<Settings>('/api/settings', { method: 'PUT', body: JSON.stringify({
        notifyMentions: next.notifyMentions, notifyReplies: next.notifyReplies, notifyDirectMessages: next.notifyDirectMessages, desktop: next.desktop, theme: next.theme }) })
      setSettings(saved)
    } catch (e) { setSettings(cur); applyTheme(cur.theme); throw e }
  }, [])

  const setMuted = useCallback(async (conversationId: string, muted: boolean) => {
    await api(`/api/conversations/${conversationId}/mute`, { method: muted ? 'PUT' : 'DELETE' })
    setConversations((cs) => cs.map((c) => (c.id === conversationId ? { ...c, muted } : c)))
  }, [])

  const setBlocked = useCallback(async (userId: string, blocked: boolean) => {
    await api(`/api/blocks/${userId}`, { method: blocked ? 'PUT' : 'DELETE' })
    await refresh()
  }, [refresh])

  const value: ChatCtx = {
    me, status, workspaces, activeWorkspace, selectWorkspace, invites, conversations, activeId, open, messages, hasMore,
    members, typing, online, names, avatars, send, edit, remove, react, pin, retry, loadOlder, setTyping, refresh, refreshWorkspaces, startDm, leave, reloadMembers: loadMembers,
    notifications, unreadNotifications, openNotification, markNotificationRead, markAllNotificationsRead, settings, saveSettings, setMuted, setBlocked,
  }
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>
}
