import { useState, type FormEvent, type ReactNode } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { ApiError, publicApi } from '../lib/api'
import { useAuth } from '../lib/auth'
import type { TokenResponse } from '../types'

function Card({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="auth-wrap">
      <div className="auth-card">
        <h1>☕ ChaiTalk</h1>
        <p className="muted">Where your team talks, real-time.</p>
        <h2>{title}</h2>
        {children}
      </div>
    </div>
  )
}

function useForm(action: () => Promise<void>) {
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setError('')
    setBusy(true)
    try { await action() } catch (err) {
      if (err instanceof ApiError) {
        const fields = err.body.fieldErrors ? Object.values(err.body.fieldErrors).join(', ') : ''
        setError(fields || err.message)
      } else setError('Network error. Is the server running?')
    } finally { setBusy(false) }
  }
  return { error, busy, submit }
}

export function LoginPage() {
  const { setSession } = useAuth()
  const nav = useNavigate()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const { error, busy, submit } = useForm(async () => {
    try {
      setSession(await publicApi<TokenResponse>('/api/auth/login', { email, password }))
    } catch (e) {
      if (e instanceof ApiError && e.code === 'EMAIL_NOT_VERIFIED') nav('/verify', { state: { email } })
      else throw e
    }
  })
  return (
    <Card title="Log in">
      <form onSubmit={submit}>
        <input type="email" placeholder="Email" value={email} onChange={(e) => setEmail(e.target.value)} required />
        <input type="password" placeholder="Password" value={password} onChange={(e) => setPassword(e.target.value)} required />
        {error && <div className="error">{error}</div>}
        <button disabled={busy}>Log in</button>
      </form>
      <p><Link to="/forgot">Forgot password?</Link> · <Link to="/register">Create account</Link></p>
    </Card>
  )
}

export function RegisterPage() {
  const nav = useNavigate()
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const { error, busy, submit } = useForm(async () => {
    await publicApi('/api/auth/register', { name, email, password })
    nav('/verify', { state: { email } })
  })
  return (
    <Card title="Create account">
      <form onSubmit={submit}>
        <input placeholder="Your name" value={name} onChange={(e) => setName(e.target.value)} required maxLength={60} />
        <input type="email" placeholder="Email" value={email} onChange={(e) => setEmail(e.target.value)} required />
        <input type="password" placeholder="Password (min 8 characters)" value={password} onChange={(e) => setPassword(e.target.value)} required minLength={8} />
        {error && <div className="error">{error}</div>}
        <button disabled={busy}>Send OTP</button>
      </form>
      <p>Already have an account? <Link to="/login">Log in</Link></p>
    </Card>
  )
}

export function VerifyPage() {
  const { setSession } = useAuth()
  const loc = useLocation()
  const nav = useNavigate()
  const [email, setEmail] = useState((loc.state as { email?: string } | null)?.email ?? '')
  const [otp, setOtp] = useState('')
  const [info, setInfo] = useState('')
  const { error, busy, submit } = useForm(async () => {
    setSession(await publicApi<TokenResponse>('/api/auth/verify-otp', { email, otp }))
    nav('/')
  })
  const resend = async () => {
    setInfo('')
    try { await publicApi('/api/auth/resend-otp', { email }); setInfo('New OTP sent') } catch (e) { setInfo(e instanceof ApiError ? e.message : 'Failed') }
  }
  return (
    <Card title="Verify your email">
      <p className="muted">We sent a 6-digit code to {email || 'your email'}. (Local dev: open Mailpit at localhost:8025)</p>
      <form onSubmit={submit}>
        {!loc.state && <input type="email" placeholder="Email" value={email} onChange={(e) => setEmail(e.target.value)} required />}
        <input placeholder="6-digit OTP" inputMode="numeric" maxLength={6} value={otp} onChange={(e) => setOtp(e.target.value)} required />
        {error && <div className="error">{error}</div>}
        {info && <div className="info">{info}</div>}
        <button disabled={busy}>Verify</button>
      </form>
      <p><button className="link" onClick={resend} type="button">Resend OTP</button></p>
    </Card>
  )
}

export function ForgotPage() {
  const nav = useNavigate()
  const [email, setEmail] = useState('')
  const { error, busy, submit } = useForm(async () => {
    await publicApi('/api/auth/forgot-password', { email })
    nav('/reset', { state: { email } })
  })
  return (
    <Card title="Forgot password">
      <form onSubmit={submit}>
        <input type="email" placeholder="Email" value={email} onChange={(e) => setEmail(e.target.value)} required />
        {error && <div className="error">{error}</div>}
        <button disabled={busy}>Send OTP</button>
      </form>
      <p><Link to="/login">Back to login</Link></p>
    </Card>
  )
}

export function ResetPage() {
  const loc = useLocation()
  const nav = useNavigate()
  const [email, setEmail] = useState((loc.state as { email?: string } | null)?.email ?? '')
  const [otp, setOtp] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const { error, busy, submit } = useForm(async () => {
    await publicApi('/api/auth/reset-password', { email, otp, newPassword })
    nav('/login')
  })
  return (
    <Card title="Reset password">
      <form onSubmit={submit}>
        <input type="email" placeholder="Email" value={email} onChange={(e) => setEmail(e.target.value)} required />
        <input placeholder="6-digit OTP" inputMode="numeric" maxLength={6} value={otp} onChange={(e) => setOtp(e.target.value)} required />
        <input type="password" placeholder="New password (min 8)" value={newPassword} onChange={(e) => setNewPassword(e.target.value)} required minLength={8} />
        {error && <div className="error">{error}</div>}
        <button disabled={busy}>Reset password</button>
      </form>
    </Card>
  )
}
