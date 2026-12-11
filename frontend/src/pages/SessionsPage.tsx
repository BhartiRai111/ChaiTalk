import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { api, del } from '../lib/api'
import { useAuth } from '../lib/auth'
import type { SessionInfo } from '../types'

export default function SessionsPage() {
  const { user, logout } = useAuth()
  const [sessions, setSessions] = useState<SessionInfo[]>([])
  const load = () => api<SessionInfo[]>('/api/sessions').then(setSessions)
  useEffect(() => { void load() }, [])
  const revoke = async (id: string) => { await del(`/api/sessions/${id}`); await load() }

  return (
    <div className="page">
      <Link to="/">← Back to chat</Link>
      <h2>Your sessions</h2>
      <p className="muted">Signed in as {user?.name} ({user?.email}). Revoke any device you do not recognise.</p>
      {sessions.map((s) => (
        <div className="session" key={s.id}>
          <div>
            <b>{s.device}</b> {s.current && <span className="badge">this device</span>}
            <div className="muted">{s.ip} · last used {new Date(s.lastUsedAt).toLocaleString()}</div>
          </div>
          {!s.current && <button onClick={() => revoke(s.id)}>Revoke</button>}
        </div>
      ))}
      <button className="danger" onClick={() => logout()}>Log out</button>
    </div>
  )
}
