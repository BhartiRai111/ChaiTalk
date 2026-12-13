import type { ApiErrorBody, TokenResponse, User } from '../types'

const KEY = 'chaitalk.auth'

export interface StoredAuth { accessToken: string; refreshToken: string; expiresAt: number; user: User }

export class ApiError extends Error {
  constructor(public status: number, public body: ApiErrorBody) {
    super(body.message)
  }
  get code() { return this.body.code }
}

export function loadAuth(): StoredAuth | null {
  try { return JSON.parse(localStorage.getItem(KEY) ?? 'null') } catch { return null }
}
export function saveAuth(t: TokenResponse) {
  const a: StoredAuth = { accessToken: t.accessToken, refreshToken: t.refreshToken, expiresAt: Date.now() + t.expiresIn * 1000, user: t.user }
  localStorage.setItem(KEY, JSON.stringify(a))
  return a
}
export function clearAuth() { localStorage.removeItem(KEY) }
export function saveUser(user: User) {
  const a = loadAuth()
  if (a) localStorage.setItem(KEY, JSON.stringify({ ...a, user }))
}
export const AUTH_KEY = KEY

async function raw(path: string, init: RequestInit = {}, token?: string) {
  const headers = new Headers(init.headers)
  if (typeof init.body === 'string') headers.set('Content-Type', 'application/json') // FormData sets its own boundary
  if (token) headers.set('Authorization', `Bearer ${token}`)
  const res = await fetch(path, { ...init, headers })
  if (!res.ok) {
    const body: ApiErrorBody = await res.json().catch(() => ({ code: 'INTERNAL_ERROR', message: `HTTP ${res.status}` }))
    throw new ApiError(res.status, body)
  }
  return res.status === 204 ? undefined : res.json()
}

/**
 * Refresh tokens rotate, so two tabs refreshing at once would present the same token twice and trip
 * the server's reuse detection (which kills the session). A Web Lock serialises refreshes across tabs;
 * inside the lock we re-read storage so the second tab just uses what the first one stored.
 */
async function refreshLocked(staleAccess: string): Promise<StoredAuth | null> {
  const run = async () => {
    const cur = loadAuth()
    if (!cur) return null
    if (cur.accessToken !== staleAccess && cur.expiresAt - Date.now() > 10_000) return cur
    try {
      const t = (await raw('/api/auth/refresh', { method: 'POST', body: JSON.stringify({ refreshToken: cur.refreshToken }) })) as TokenResponse
      return saveAuth(t)
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) clearAuth()
      return null
    }
  }
  return navigator.locks ? navigator.locks.request('chaitalk-refresh', run) : run()
}

export async function validAccessToken(): Promise<string | null> {
  const a = loadAuth()
  if (!a) return null
  if (a.expiresAt - Date.now() > 30_000) return a.accessToken
  return (await refreshLocked(a.accessToken))?.accessToken ?? null
}

/** Authenticated request: refreshes proactively, and once more on a 401. */
export async function api<T = unknown>(path: string, init: RequestInit = {}): Promise<T> {
  let token = await validAccessToken()
  if (!token) throw new ApiError(401, { code: 'UNAUTHORIZED', message: 'Please log in' })
  try {
    return (await raw(path, init, token)) as T
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) {
      token = (await refreshLocked(token))?.accessToken ?? null
      if (token) return (await raw(path, init, token)) as T
    }
    throw e
  }
}

export const publicApi = <T = unknown>(path: string, body: unknown) =>
  raw(path, { method: 'POST', body: JSON.stringify(body) }) as Promise<T>

export const post = <T = unknown>(path: string, body?: unknown) =>
  api<T>(path, { method: 'POST', body: body === undefined ? undefined : JSON.stringify(body) })
export const del = (path: string) => api(path, { method: 'DELETE' })

export interface UploadedFile { id: string; name: string; contentType: string; size: number }
export function uploadFile(file: File, path = '/api/files'): Promise<any> {
  const fd = new FormData()
  fd.append('file', file)
  return api(path, { method: 'POST', body: fd })
}

/** Files are access-controlled, so <img src> cannot be used (no Authorization header): fetch the bytes, show a blob URL. */
const blobCache = new Map<string, Promise<string>>()
export function fileBlobUrl(id: string): Promise<string> {
  let p = blobCache.get(id)
  if (!p) {
    p = (async () => {
      const token = await validAccessToken()
      const res = await fetch(`/api/files/${id}`, { headers: { Authorization: `Bearer ${token}` } })
      if (!res.ok) throw new Error('file ' + res.status)
      return URL.createObjectURL(await res.blob())
    })()
    p.catch(() => blobCache.delete(id))
    blobCache.set(id, p)
  }
  return p
}
export async function downloadFile(id: string, name: string) {
  const a = document.createElement('a')
  a.href = await fileBlobUrl(id)
  a.download = name
  a.click()
}
