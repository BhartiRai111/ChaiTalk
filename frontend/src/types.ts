export interface User { id: string; email: string; name: string }
export interface TokenResponse { accessToken: string; refreshToken: string; expiresIn: number; user: User }
export interface Workspace { id: string; name: string; role: 'OWNER' | 'ADMIN' | 'MEMBER' }
export interface WsMember { user: User; role: string }
export interface Invite { id: string; workspaceId: string; workspaceName: string; email: string; role: string; status: string }
export type ConversationType = 'DIRECT' | 'GROUP' | 'CHANNEL'
export interface Conversation {
  id: string
  type: ConversationType
  workspaceId: string | null
  name: string | null
  privateChannel: boolean
  lastMessageAt: string | null
  lastMessagePreview: string | null
  unreadCount: number
  lastReadMessageId: string | null
  peer: User | null
  joined: boolean
}
export interface Message {
  id: string
  conversationId: string
  senderId: string
  clientMessageId: string
  content: string
  createdAt: string
  /** client-only: pending until the server echoes it back */
  status?: 'sending' | 'failed'
}
export interface MessagePage { messages: Message[]; hasMore: boolean }
export interface Member { userId: string; name: string; lastReadMessageId: string | null; lastDeliveredMessageId: string | null }
export interface SessionInfo { id: string; device: string; ip: string; createdAt: string; lastUsedAt: string; current: boolean }
export interface ApiErrorBody { code: string; message: string; fieldErrors?: Record<string, string>; requestId?: string }
