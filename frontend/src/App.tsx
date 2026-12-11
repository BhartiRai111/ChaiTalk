import { Navigate, Route, Routes } from 'react-router-dom'
import { useAuth } from './lib/auth'
import { ChatProvider } from './lib/chat'
import { ForgotPage, LoginPage, RegisterPage, ResetPage, VerifyPage } from './pages/AuthPages'
import Shell from './pages/Shell'
import SessionsPage from './pages/SessionsPage'

export default function App() {
  const { user } = useAuth()
  if (!user) {
    return (
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route path="/verify" element={<VerifyPage />} />
        <Route path="/forgot" element={<ForgotPage />} />
        <Route path="/reset" element={<ResetPage />} />
        <Route path="*" element={<Navigate to="/login" replace />} />
      </Routes>
    )
  }
  return (
    <ChatProvider>
      <Routes>
        <Route path="/sessions" element={<SessionsPage />} />
        <Route path="/*" element={<Shell />} />
      </Routes>
    </ChatProvider>
  )
}
