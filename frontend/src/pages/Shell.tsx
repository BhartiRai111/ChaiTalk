import { useEffect, useState, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { api, ApiError, post, uploadFile } from '../lib/api'
import { Avatar } from '../components'
import { useAuth } from '../lib/auth'
import { useChat } from '../lib/chat'
import type { Conversation, SearchHit, Theme, User } from '../types'
import ChatView, { convTitle } from './ChatView'

function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  return (
    <div className="modal-bg" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-head"><b>{title}</b><button className="link" onClick={onClose}>✕</button></div>
        {children}
      </div>
    </div>
  )
}

const errText = (e: unknown) => (e instanceof ApiError ? e.message : 'Something went wrong')

function CreateWorkspace({ onDone }: { onDone: () => void }) {
  const { refreshWorkspaces, refresh, selectWorkspace } = useChat()
  const [name, setName] = useState('')
  const [error, setError] = useState('')
  const go = async () => {
    try {
      const w = await post<{ id: string }>('/api/workspaces', { name })
      await Promise.all([refreshWorkspaces(), refresh()]) // refresh() brings in the new #general
      selectWorkspace(w.id)
      onDone()
    } catch (e) { setError(errText(e)) }
  }
  return (
    <form onSubmit={(e) => { e.preventDefault(); void go() }}>
      <input placeholder="Workspace name" value={name} onChange={(e) => setName(e.target.value)} autoFocus required />
      {error && <div className="error">{error}</div>}
      <button>Create</button>
    </form>
  )
}

function CreateChannel({ wsId, onDone }: { wsId: string; onDone: () => void }) {
  const { refresh, open } = useChat()
  const [name, setName] = useState('')
  const [priv, setPriv] = useState(false)
  const [error, setError] = useState('')
  const go = async () => {
    try {
      const c = await post<Conversation>(`/api/workspaces/${wsId}/channels`, { name, privateChannel: priv })
      await refresh()
      open(c.id)
      onDone()
    } catch (e) { setError(errText(e)) }
  }
  return (
    <form onSubmit={(e) => { e.preventDefault(); void go() }}>
      <input placeholder="channel-name" value={name} onChange={(e) => setName(e.target.value)} autoFocus required />
      <label className="check"><input type="checkbox" checked={priv} onChange={(e) => setPriv(e.target.checked)} /> Private channel</label>
      {error && <div className="error">{error}</div>}
      <button>Create channel</button>
    </form>
  )
}

function BrowseChannels({ wsId, onDone }: { wsId: string; onDone: () => void }) {
  const { refresh, open } = useChat()
  const [channels, setChannels] = useState<Conversation[]>([])
  useEffect(() => { void api<Conversation[]>(`/api/workspaces/${wsId}/channels`).then(setChannels) }, [wsId])
  const join = async (c: Conversation) => { await post(`/api/channels/${c.id}/join`); await refresh(); open(c.id); onDone() }
  return (
    <div>
      {channels.map((c) => (
        <div className="row" key={c.id}>
          <span>{c.privateChannel ? '🔒' : '#'} {c.name}</span>
          {c.joined ? <button className="link" onClick={() => { open(c.id); onDone() }}>Open</button> : <button onClick={() => join(c)}>Join</button>}
        </div>
      ))}
    </div>
  )
}

function InviteMember({ wsId, onDone }: { wsId: string; onDone: () => void }) {
  const [email, setEmail] = useState('')
  const [role, setRole] = useState('MEMBER')
  const [msg, setMsg] = useState('')
  const go = async () => {
    try { await post(`/api/workspaces/${wsId}/invites`, { email, role }); setMsg('Invite sent'); setEmail(''); setTimeout(onDone, 800) }
    catch (e) { setMsg(errText(e)) }
  }
  return (
    <form onSubmit={(e) => { e.preventDefault(); void go() }}>
      <input type="email" placeholder="teammate@email.com" value={email} onChange={(e) => setEmail(e.target.value)} autoFocus required />
      <select value={role} onChange={(e) => setRole(e.target.value)}><option>MEMBER</option><option>ADMIN</option></select>
      {msg && <div className="info">{msg}</div>}
      <button>Send invite</button>
    </form>
  )
}

function NewChat({ onDone }: { onDone: () => void }) {
  const { startDm, refresh, open } = useChat()
  const [q, setQ] = useState('')
  const [results, setResults] = useState<User[]>([])
  const [picked, setPicked] = useState<User[]>([])
  const [groupName, setGroupName] = useState('')
  const [error, setError] = useState('')

  useEffect(() => {
    if (q.trim().length < 2) { setResults([]); return }
    const t = window.setTimeout(() => { void api<User[]>(`/api/users/search?q=${encodeURIComponent(q)}`).then(setResults) }, 250)
    return () => window.clearTimeout(t)
  }, [q])

  const toggle = (u: User) => setPicked((p) => (p.some((x) => x.id === u.id) ? p.filter((x) => x.id !== u.id) : [...p, u]))
  const dm = async (u: User) => { try { await startDm(u.id); onDone() } catch (e) { setError(errText(e)) } }
  const group = async () => {
    try {
      const c = await post<Conversation>('/api/groups', { name: groupName, memberIds: picked.map((p) => p.id) })
      await refresh(); open(c.id); onDone()
    } catch (e) { setError(errText(e)) }
  }

  return (
    <div>
      <input placeholder="Search people by name or email" value={q} onChange={(e) => setQ(e.target.value)} autoFocus />
      {results.map((u) => (
        <div className="row" key={u.id}>
          <label className="check"><input type="checkbox" checked={picked.some((p) => p.id === u.id)} onChange={() => toggle(u)} /> {u.name} <span className="muted">{u.email}</span></label>
          <button onClick={() => dm(u)}>Message</button>
        </div>
      ))}
      {picked.length >= 2 && (
        <div className="group-box">
          <input placeholder="Group name" value={groupName} onChange={(e) => setGroupName(e.target.value)} />
          <button disabled={!groupName.trim()} onClick={group}>Create group with {picked.length} people</button>
        </div>
      )}
      {picked.length === 1 && <div className="muted">Tick 2 or more people to create a group.</div>}
      {error && <div className="error">{error}</div>}
    </div>
  )
}

function SearchResults({ q, onDone }: { q: string; onDone: () => void }) {
  const { conversations, names, open } = useChat()
  const [hits, setHits] = useState<SearchHit[] | null>(null)
  const [error, setError] = useState('')
  useEffect(() => { api<SearchHit[]>(`/api/search?q=${encodeURIComponent(q)}`).then(setHits).catch((e) => setError(errText(e))) }, [q])
  return (
    <div>
      {error && <div className="error">{error}</div>}
      {hits === null && !error && <div className="muted">Searching…</div>}
      {hits?.length === 0 && <div className="muted">No messages match "{q}". Search finds whole words ("meeting" matches "Meeting!" but not "meet").</div>}
      {hits?.map((h) => {
        const c = conversations.find((x) => x.id === h.conversationId)
        return (
          <button className="hit" key={h.message.id} onClick={() => { open(h.conversationId); onDone() }}>
            <div className="muted">{c ? convTitle(c) : 'Conversation'} · {names[h.message.senderId] ?? '…'} · {new Date(h.message.createdAt).toLocaleString()}</div>
            <div>{h.message.content}</div>
          </button>
        )
      })}
    </div>
  )
}

function Profile({ onDone }: { onDone: () => void }) {
  const { user, updateUser } = useAuth()
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const change = async (f: File | undefined) => {
    if (!f) return
    setError(''); setBusy(true)
    try { updateUser(await uploadFile(f, '/api/users/me/avatar')) } catch (e) { setError(errText(e)) } finally { setBusy(false) }
  }
  return (
    <div className="profile">
      <Avatar name={user!.name} fileId={user!.avatarFileId} size={96} />
      <div><b>{user!.name}</b><div className="muted">{user!.email}</div></div>
      <label className="upload-btn">{busy ? 'Uploading…' : 'Change profile picture'}
        <input type="file" accept="image/png,image/jpeg,image/gif,image/webp" hidden onChange={(e) => void change(e.target.files?.[0])} />
      </label>
      <div className="muted">PNG, JPEG, GIF or WebP, up to 2 MB.</div>
      {error && <div className="error">{error}</div>}
      <button className="link" onClick={onDone}>Done</button>
    </div>
  )
}

function Notifications({ onDone }: { onDone: () => void }) {
  const { notifications, unreadNotifications, openNotification, markAllNotificationsRead } = useChat()
  const label = { MENTION: 'mentioned you', REPLY: 'replied to you', INVITE: 'invited you to a workspace' } as const
  return (
    <div>
      {unreadNotifications > 0 && <button className="link" onClick={() => void markAllNotificationsRead()}>Mark all as read</button>}
      {notifications.length === 0 && <div className="muted">Nothing yet. Mentions, replies and invites show up here.</div>}
      {notifications.map((n) => (
        <button key={n.id} className={`n-item ${n.read ? '' : 'unread-n'}`} onClick={() => { openNotification(n); onDone() }}>
          <div>{!n.read && <span className="dotn" />}{n.actorName} {label[n.type]}</div>
          <div className="muted">{n.snippet}</div>
          <div className="muted">{new Date(n.createdAt).toLocaleString()}</div>
        </button>
      ))}
    </div>
  )
}

function SettingsPanel() {
  const { settings, saveSettings, setBlocked } = useChat()
  const [blocked, setBlockedList] = useState<User[] | null>(null)
  const [error, setError] = useState('')
  const loadBlocked = () => api<User[]>('/api/blocks').then(setBlockedList).catch((e) => setError(errText(e)))
  useEffect(() => { void loadBlocked() }, [])
  if (!settings) return <div className="muted">Loading…</div>
  const save = async (patch: Parameters<typeof saveSettings>[0]) => { setError(''); try { await saveSettings(patch) } catch (e) { setError(errText(e)) } }
  const toggleDesktop = async (on: boolean) => {
    if (on && typeof Notification !== 'undefined' && Notification.permission !== 'granted') {
      if ((await Notification.requestPermission()) !== 'granted') { setError('Your browser blocked notifications for this site.'); return }
    }
    if (on && typeof Notification === 'undefined') { setError('This browser does not support desktop notifications.'); return }
    await save({ desktop: on })
  }
  const box = (label: string, key: 'notifyMentions' | 'notifyReplies' | 'notifyDirectMessages') => (
    <label className="check"><input type="checkbox" checked={settings[key]} onChange={(e) => void save({ [key]: e.target.checked })} /> {label}</label>
  )
  return (
    <div>
      <div className="set-group" style={{ borderTop: 0, marginTop: 0, paddingTop: 0 }}>
        <h4>Theme</h4>
        <select value={settings.theme} onChange={(e) => void save({ theme: e.target.value as Theme })}>
          <option value="system">Match my device</option><option value="light">Light</option><option value="dark">Dark</option>
        </select>
      </div>
      <div className="set-group">
        <h4>Notify me about</h4>
        {box('@mentions', 'notifyMentions')}
        {box('Replies to my messages', 'notifyReplies')}
        {box('Direct messages (desktop popups)', 'notifyDirectMessages')}
        <label className="check"><input type="checkbox" checked={settings.desktop} onChange={(e) => void toggleDesktop(e.target.checked)} /> Show desktop notifications</label>
      </div>
      <div className="set-group">
        <h4>Blocked people</h4>
        {blocked?.length === 0 && <div className="muted">You haven't blocked anyone.</div>}
        {blocked?.map((u) => (
          <div className="row" key={u.id}><span>{u.name} <span className="muted">{u.email}</span></span>
            <button className="link" onClick={async () => { await setBlocked(u.id, false); await loadBlocked() }}>Unblock</button></div>
        ))}
      </div>
      {error && <div className="error">{error}</div>}
    </div>
  )
}

type ModalKind = 'workspace' | 'channel' | 'browse' | 'invite' | 'chat' | 'search' | 'profile' | 'notifications' | 'settings' | null

export default function Shell() {
  const { user } = useAuth()
  const chat = useChat()
  const { workspaces, activeWorkspace, conversations, activeId, open, invites, status, online, unreadNotifications } = chat
  const [modal, setModal] = useState<ModalKind>(null)
  const [query, setQuery] = useState('')
  const [searched, setSearched] = useState('')
  const close = () => setModal(null)

  const ws = activeWorkspace
  const channels = conversations.filter((c) => c.type === 'CHANNEL' && c.workspaceId === ws?.id)
    .sort((a, b) => (a.name ?? '').localeCompare(b.name ?? ''))
  const dms = conversations.filter((c) => c.type !== 'CHANNEL')
  const active = conversations.find((c) => c.id === activeId)

  // Land in #general when nothing is open yet.
  useEffect(() => {
    if (!activeId && channels.length > 0) open((channels.find((c) => c.name === 'general') ?? channels[0]).id)
  }, [activeId, channels, open])

  const respond = async (id: string, accept: boolean) => {
    await post(`/api/invites/${id}/${accept ? 'accept' : 'reject'}`)
    await Promise.all([chat.refreshWorkspaces(), chat.refresh()])
  }

  const unreadBadge = (c: Conversation) => (c.unreadCount > 0 && c.id !== activeId ? <span className="unread">{c.unreadCount > 99 ? '99+' : c.unreadCount}</span> : null)

  return (
    <div className="shell">
      <aside className="sidebar">
        <div className="ws-head">
          <select value={ws?.id ?? ''} onChange={(e) => chat.selectWorkspace(e.target.value)}>
            {workspaces.map((w) => <option key={w.id} value={w.id}>{w.name}</option>)}
            {workspaces.length === 0 && <option value="">No workspace</option>}
          </select>
          <button className="icon" title="New workspace" onClick={() => setModal('workspace')}>＋</button>
        </div>
        <form className="search" onSubmit={(e) => { e.preventDefault(); if (query.trim().length >= 2) { setSearched(query.trim()); setModal('search') } }}>
          <input placeholder="🔍 Search messages" value={query} onChange={(e) => setQuery(e.target.value)} />
        </form>
        <div className={`conn ${status}`}>{status === 'online' ? '● Live' : status === 'connecting' ? '● Connecting…' : '● Offline, retrying'}</div>

        {invites.length > 0 && (
          <div className="section">
            <div className="section-title">Invitations</div>
            {invites.map((i) => (
              <div className="invite" key={i.id}>
                <div>Join <b>{i.workspaceName}</b> as {i.role.toLowerCase()}</div>
                <button onClick={() => respond(i.id, true)}>Accept</button> <button className="link" onClick={() => respond(i.id, false)}>Reject</button>
              </div>
            ))}
          </div>
        )}

        {ws && (
          <>
            <div className="section">
              <div className="section-title">
                Channels
                <span><button className="icon" title="Browse channels" onClick={() => setModal('browse')}>🔍</button>
                  <button className="icon" title="New channel" onClick={() => setModal('channel')}>＋</button></span>
              </div>
              {channels.map((c) => (
                <button key={c.id} className={`item ${c.id === activeId ? 'active' : ''}`} onClick={() => open(c.id)}>
                  <span># {c.name}{c.privateChannel && ' 🔒'}{c.muted && ' 🔕'}</span>{unreadBadge(c)}
                </button>
              ))}
            </div>
            {ws.role !== 'MEMBER' && <button className="link side-link" onClick={() => setModal('invite')}>Invite people to {ws.name}</button>}
          </>
        )}

        <div className="section">
          <div className="section-title">Direct messages <button className="icon" title="New chat" onClick={() => setModal('chat')}>＋</button></div>
          {dms.map((c) => (
            <button key={c.id} className={`item ${c.id === activeId ? 'active' : ''}`} onClick={() => open(c.id)}>
              <span>
                {c.type === 'DIRECT' && c.peer && <Avatar name={c.peer.name} fileId={c.peer.avatarFileId} size={20} />}
                {c.type === 'DIRECT' && <span className={`dot ${c.peer && online.has(c.peer.id) ? 'on' : ''}`} />}
                {convTitle(c)}
              </span>{unreadBadge(c)}
            </button>
          ))}
        </div>

        <div className="me">
          <button className="me-btn" onClick={() => setModal('profile')}><Avatar name={user?.name ?? '?'} fileId={user?.avatarFileId} size={24} /> {user?.name}</button>
          <span className="me-actions">
            <button className="icon bell" title="Notifications" onClick={() => setModal('notifications')}>🔔{unreadNotifications > 0 && <span className="unread">{unreadNotifications > 99 ? '99+' : unreadNotifications}</span>}</button>
            <button className="icon" title="Settings" onClick={() => setModal('settings')}>⚙️</button>
            <Link to="/sessions">Sessions</Link>
          </span>
        </div>
      </aside>

      <main className="main">
        {active ? <ChatView key={active.id} conv={active} /> : (
          <div className="empty">
            {workspaces.length === 0
              ? <><h2>Welcome to ChaiTalk ☕</h2><p>Create a workspace to start, or accept an invitation.</p><button onClick={() => setModal('workspace')}>Create workspace</button></>
              : <p className="muted">Pick a channel or a chat from the left.</p>}
          </div>
        )}
      </main>

      {modal === 'workspace' && <Modal title="New workspace" onClose={close}><CreateWorkspace onDone={close} /></Modal>}
      {modal === 'channel' && ws && <Modal title="New channel" onClose={close}><CreateChannel wsId={ws.id} onDone={close} /></Modal>}
      {modal === 'browse' && ws && <Modal title="Browse channels" onClose={close}><BrowseChannels wsId={ws.id} onDone={close} /></Modal>}
      {modal === 'invite' && ws && <Modal title={`Invite to ${ws.name}`} onClose={close}><InviteMember wsId={ws.id} onDone={close} /></Modal>}
      {modal === 'search' && <Modal title={`Results for "${searched}"`} onClose={close}><SearchResults q={searched} onDone={close} /></Modal>}
      {modal === 'profile' && <Modal title="Your profile" onClose={close}><Profile onDone={close} /></Modal>}
      {modal === 'notifications' && <Modal title="Notifications" onClose={close}><Notifications onDone={close} /></Modal>}
      {modal === 'settings' && <Modal title="Settings" onClose={close}><SettingsPanel /></Modal>}
      {modal === 'chat' && <Modal title="New chat" onClose={close}><NewChat onDone={close} /></Modal>}
    </div>
  )
}
