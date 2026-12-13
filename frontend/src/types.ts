export interface User { id: string; email: string; name: string; avatarFileId?: string | null }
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
  blockedByMe: boolean
  muted: boolean
}
export interface Attachment { id: string; name: string; contentType: string; size: number }
export interface ReplyPreview { id: string; senderId: string; snippet: string; deleted: boolean }
export interface Message {
  id: string
  conversationId: string
  senderId: string
  clientMessageId: string
  content: string
  createdAt: string
  replyToId: string | null
  replyPreview: ReplyPreview | null
  editedAt: string | null
  deleted: boolean
  pinned: boolean
  pinnedBy: string | null
  reactions: Record<string, string[]>
  attachments: Attachment[]
  /** client-only: pending until the server echoes it back */
  status?: 'sending' | 'failed'
}
export interface MessagePage { messages: Message[]; hasMore: boolean }
export interface Member { userId: string; name: string; avatarFileId: string | null; lastReadMessageId: string | null; lastDeliveredMessageId: string | null }
export interface SessionInfo { id: string; device: string; ip: string; createdAt: string; lastUsedAt: string; current: boolean }
export interface ApiErrorBody { code: string; message: string; fieldErrors?: Record<string, string>; requestId?: string }

export interface SearchHit { message: Message; conversationId: string }
export const REACTIONS = ['👍', '❤️', '😂', '🎉', '😮', '😢', '🙏', '✅']

export type Theme = 'light' | 'dark' | 'system'
export interface AppNotification {
  id: string; type: 'MENTION' | 'REPLY' | 'INVITE'; conversationId: string | null; messageId: string | null
  actorId: string; actorName: string; snippet: string; read: boolean; createdAt: string
}
export interface Settings {
  notifyMentions: boolean; notifyReplies: boolean; notifyDirectMessages: boolean; desktop: boolean
  theme: Theme; mutedConversationIds: string[]
}
