import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import { AUTH_KEY, clearAuth, loadAuth, publicApi, saveAuth, saveUser, type StoredAuth } from './api'
import type { TokenResponse, User } from '../types'

interface AuthCtx {
  user: User | null
  setSession: (t: TokenResponse) => void
  updateUser: (u: User) => void
  logout: () => Promise<void>
}
const Ctx = createContext<AuthCtx>(null!)
export const useAuth = () => useContext(Ctx)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [auth, setAuth] = useState<StoredAuth | null>(loadAuth)

  // Another tab logging in/out (or refreshing) changes localStorage: follow it.
  useEffect(() => {
    const onStorage = (e: StorageEvent) => { if (e.key === AUTH_KEY) setAuth(loadAuth()) }
    window.addEventListener('storage', onStorage)
    return () => window.removeEventListener('storage', onStorage)
  }, [])

  const value: AuthCtx = {
    user: auth?.user ?? null,
    setSession: (t) => setAuth(saveAuth(t)),
    updateUser: (u) => { saveUser(u); setAuth(loadAuth()) },
    logout: async () => {
      const cur = loadAuth()
      clearAuth()
      setAuth(null)
      if (cur) await publicApi('/api/auth/logout', { refreshToken: cur.refreshToken }).catch(() => {})
    },
  }
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>
}
