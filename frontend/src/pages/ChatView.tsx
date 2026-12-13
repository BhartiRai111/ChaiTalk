import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { api, downloadFile, uploadFile, type UploadedFile } from '../lib/api'
import { useChat } from '../lib/chat'
import { Avatar, AuthImg, formatSize } from '../components'
import { REACTIONS, type Attachment, type Conversation, type Message } from '../types'

export function convTitle(c: Conversation) {
  if (c.type === 'CHANNEL') return `# ${c.name}`
  if (c.type === 'GROUP') return c.name ?? 'Group'
  return c.peer?.name ?? 'Direct message'
}

const isPending = (m: Message) => m.id.startsWith('tmp-')

function Attachments({ items }: { items: Attachment[] }) {
  const [zoom, setZoom] = useState<string | null>(null)
  return (
    <div className="attachments">
      {items.map((a) => a.contentType.startsWith('image/')
        ? <AuthImg key={a.id} fileId={a.id} alt={a.name} className="thumb" onClick={() => setZoom(a.id)} />
        : <button key={a.id} className="file" onClick={() => downloadFile(a.id, a.name)}>📄 {a.name} <span className="muted">{formatSize(a.size)}</span></button>)}
      {zoom && <div className="modal-bg" onClick={() => setZoom(null)}><AuthImg fileId={zoom} alt="" className="zoomed" /></div>}
    </div>
  )
}

function PinsModal({ conv, onClose }: { conv: Conversation; onClose: () => void }) {
  const { names, pin } = useChat()
  const [pins, setPins] = useState<Message[] | null>(null)
  useEffect(() => { void api<Message[]>(`/api/conversations/${conv.id}/pins`).then(setPins) }, [conv.id])
  const unpin = async (m: Message) => { await pin(m); setPins((p) => p?.filter((x) => x.id !== m.id) ?? null) }
  return (
    <div className="modal-bg" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-head"><b>📌 Pinned in {convTitle(conv)}</b><button className="link" onClick={onClose}>✕</button></div>
        {pins === null && <div className="muted">Loading…</div>}
        {pins?.length === 0 && <div className="muted">Nothing pinned yet. Hover a message and press 📌.</div>}
        {pins?.map((m) => (
          <div className="row" key={m.id}>
            <div><b>{names[m.senderId] ?? '…'}</b> <span className="muted">{new Date(m.createdAt).toLocaleString()}</span>
              <div>{m.content || (m.attachments[0] && `📎 ${m.attachments[0].name}`)}</div></div>
            <button className="link" onClick={() => unpin(m)}>Unpin</button>
          </div>
        ))}
      </div>
    </div>
  )
}

function MessageRow({ m, conv, others, isLastMine, onReply }: {
  m: Message; conv: Conversation; others: ReturnType<typeof useChat>['members'][string]; isLastMine: boolean; onReply: (m: Message) => void
}) {
  const { me, names, avatars, workspaces, retry, react, pin, edit, remove } = useChat()
  const mine = m.senderId === me
  const [picker, setPicker] = useState(false)
  const [editing, setEditing] = useState(false)
  const [draft, setDraft] = useState(m.content)
  const [error, setError] = useState('')
  // Authors can delete their own; workspace owners/admins can moderate channels (the server enforces both).
  const role = workspaces.find((w) => w.id === conv.workspaceId)?.role
  const canDelete = mine || (conv.type === 'CHANNEL' && (role === 'OWNER' || role === 'ADMIN'))

  const act = async (fn: () => Promise<void>) => { setError(''); try { await fn() } catch (e) { setError((e as Error).message) } }
  const saveEdit = () => act(async () => { if (draft.trim() && draft.trim() !== m.content) await edit(m.id, draft); setEditing(false) })

  const ticks = () => {
    if (m.status === 'sending') return <span className="tick" title="Sending">🕓</span>
    if (m.status === 'failed') return <button className="link danger-text" onClick={() => retry(conv.id, m.clientMessageId)}>⚠ Failed · retry</button>
    const seenBy = others.filter((u) => u.userId !== me && u.lastReadMessageId && u.lastReadMessageId >= m.id)
    if (conv.type === 'DIRECT') {
      const o = others.find((u) => u.userId !== me)
      if (seenBy.length) return <span className="tick seen" title="Seen">✓✓</span>
      if (o?.lastDeliveredMessageId && o.lastDeliveredMessageId >= m.id) return <span className="tick" title="Delivered">✓✓</span>
      return <span className="tick" title="Sent">✓</span>
    }
    if (isLastMine && seenBy.length) return <span className="tick seen">Seen by {seenBy.length}</span>
    return <span className="tick">✓</span>
  }

  if (m.deleted) {
    return <div className={`msg ${mine ? 'mine' : ''}`} id={`m-${m.id}`}><div className="bubble deleted">🚫 This message was deleted</div></div>
  }

  return (
    <div className={`msg ${mine ? 'mine' : ''} ${m.status ?? ''}`} id={`m-${m.id}`}>
      {!mine && conv.type !== 'DIRECT' && (
        <div className="sender"><Avatar name={names[m.senderId] ?? '?'} fileId={avatars[m.senderId]} size={18} /> {names[m.senderId] ?? '…'}</div>
      )}
      <div className="bubble-wrap">
        {!isPending(m) && !editing && (
          <div className="actions">
            <button title="React" onClick={() => setPicker((v) => !v)}>😊</button>
            <button title="Reply" onClick={() => onReply(m)}>↩</button>
            <button title={m.pinned ? 'Unpin' : 'Pin'} onClick={() => act(() => pin(m))}>📌</button>
            {mine && m.content && <button title="Edit" onClick={() => { setDraft(m.content); setEditing(true) }}>✏️</button>}
            {canDelete && <button title="Delete" onClick={() => window.confirm('Delete this message?') && act(() => remove(m.id))}>🗑</button>}
            {picker && (
              <div className="picker">{REACTIONS.map((e) => <button key={e} onClick={() => { setPicker(false); void act(() => react(m, e)) }}>{e}</button>)}</div>
            )}
          </div>
        )}
        <div className="bubble">
          {m.pinned && <div className="pinned-tag">📌 Pinned</div>}
          {m.replyPreview && (
            <div className="quote" onClick={() => document.getElementById(`m-${m.replyPreview!.id}`)?.scrollIntoView({ block: 'center', behavior: 'smooth' })}>
              <b>{names[m.replyPreview.senderId] ?? '…'}</b>
              <div>{m.replyPreview.deleted ? 'Deleted message' : m.replyPreview.snippet}</div>
            </div>
          )}
          {editing ? (
            <div>
              <textarea value={draft} autoFocus rows={2}
                onChange={(e) => setDraft(e.target.value)}
                onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); void saveEdit() } if (e.key === 'Escape') setEditing(false) }} />
              <button onClick={saveEdit}>Save</button> <button className="link" onClick={() => setEditing(false)}>Cancel</button>
            </div>
          ) : m.content}
          {m.attachments.length > 0 && <Attachments items={m.attachments} />}
        </div>
      </div>
      {Object.keys(m.reactions).length > 0 && (
        <div className="reactions">
          {Object.entries(m.reactions).map(([emoji, users]) => (
            <button key={emoji} className={users.includes(me) ? 'mine-r' : ''}
              title={users.map((u) => (u === me ? 'You' : names[u] ?? '…')).join(', ')}
              onClick={() => act(() => react(m, emoji))}>{emoji} {users.length}</button>
          ))}
        </div>
      )}
      {error && <div className="error">{error}</div>}
      <div className="meta">
        {new Date(m.createdAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}
        {m.editedAt && <span title={new Date(m.editedAt).toLocaleString()}> · edited</span>} {mine && ticks()}
      </div>
    </div>
  )
}

export default function ChatView({ conv }: { conv: Conversation }) {
  const { me, messages, hasMore, members, typing, online, names, send, loadOlder, setTyping, leave, status } = useChat()
  const list = messages[conv.id]
  const others = members[conv.id] ?? []
  const [text, setText] = useState('')
  const [replyTo, setReplyTo] = useState<Message | null>(null)
  const [files, setFiles] = useState<UploadedFile[]>([])
  const [uploading, setUploading] = useState(0)
  const [uploadError, setUploadError] = useState('')
  const [showPins, setShowPins] = useState(false)
  const box = useRef<HTMLDivElement>(null)
  const fileInput = useRef<HTMLInputElement>(null)
  const stick = useRef(true)          // follow new messages only while the user is at the bottom
  const prevHeight = useRef(0)
  const loadingOlder = useRef(false)
  const stopTyping = useRef<number>()

  useEffect(() => { stick.current = true; setText(''); setReplyTo(null); setFiles([]) }, [conv.id])

  useLayoutEffect(() => {
    const el = box.current
    if (!el) return
    if (loadingOlder.current) { // keep the same message under the cursor after prepending older ones
      el.scrollTop = el.scrollHeight - prevHeight.current
      loadingOlder.current = false
    } else if (stick.current) el.scrollTop = el.scrollHeight
  }, [list])

  const onScroll = async () => {
    const el = box.current!
    stick.current = el.scrollHeight - el.scrollTop - el.clientHeight < 80
    if (el.scrollTop < 40 && hasMore[conv.id] && !loadingOlder.current) {
      loadingOlder.current = true
      prevHeight.current = el.scrollHeight
      try { await loadOlder(conv.id) } catch { loadingOlder.current = false }
    }
  }

  const submit = () => {
    if ((!text.trim() && files.length === 0) || uploading > 0) return
    stick.current = true
    send(conv.id, text, { replyTo, attachments: files })
    setText(''); setReplyTo(null); setFiles([])
    window.clearTimeout(stopTyping.current)
    setTyping(conv.id, false)
  }

  const onChange = (v: string) => {
    setText(v)
    if (!v) return
    setTyping(conv.id, true)
    window.clearTimeout(stopTyping.current)
    stopTyping.current = window.setTimeout(() => setTyping(conv.id, false), 2500)
  }

  const pick = async (picked: FileList | null) => {
    if (!picked) return
    setUploadError('')
    for (const f of Array.from(picked).slice(0, 5 - files.length)) {
      if (f.size > 10 * 1024 * 1024) { setUploadError(`${f.name} is larger than 10 MB`); continue }
      setUploading((n) => n + 1)
      try { const up = await uploadFile(f); setFiles((x) => [...x, up]) } catch (e) { setUploadError(`${f.name}: ${(e as Error).message}`) }
      finally { setUploading((n) => n - 1) }
    }
    if (fileInput.current) fileInput.current.value = ''
  }

  const lastMine = [...(list ?? [])].reverse().find((m) => m.senderId === me && !isPending(m))
  const typingNames = (typing[conv.id] ?? []).map((id) => names[id] ?? 'Someone')

  return (
    <section className="chat">
      <header className="chat-head">
        <div>
          <b>{convTitle(conv)}</b>
          {conv.type === 'DIRECT' && conv.peer && (
            <span className={`dot ${online.has(conv.peer.id) ? 'on' : ''}`} title={online.has(conv.peer.id) ? 'Online' : 'Offline'} />
          )}
          {conv.type !== 'DIRECT' && <span className="muted"> · {others.length} members</span>}
        </div>
        <div>
          <button className="link" onClick={() => setShowPins(true)}>📌 Pinned</button>
          {conv.type === 'CHANNEL' && conv.name !== 'general' && <> · <button className="link" onClick={() => leave(conv.id)}>Leave</button></>}
        </div>
      </header>
      {status !== 'online' && <div className="banner">{status === 'connecting' ? 'Connecting…' : 'Offline. Reconnecting, your messages will be sent when you are back.'}</div>}

      <div className="messages" ref={box} onScroll={onScroll}>
        {hasMore[conv.id] && <div className="muted center">Scroll up for older messages</div>}
        {!list && <div className="muted center">Loading…</div>}
        {list?.length === 0 && <div className="muted center">No messages yet. Say hello!</div>}
        {list?.map((m) => (
          <MessageRow key={m.clientMessageId || m.id} m={m} conv={conv} others={others} isLastMine={m.id === lastMine?.id} onReply={setReplyTo} />
        ))}
      </div>

      <div className="typing">{typingNames.length > 0 && `${typingNames.join(', ')} ${typingNames.length > 1 ? 'are' : 'is'} typing…`}</div>
      {replyTo && (
        <div className="reply-bar">
          <div>↩ Replying to <b>{names[replyTo.senderId] ?? '…'}</b>: <span className="muted">{(replyTo.content || '📎 attachment').slice(0, 80)}</span></div>
          <button className="link" onClick={() => setReplyTo(null)}>✕</button>
        </div>
      )}
      {(files.length > 0 || uploading > 0 || uploadError) && (
        <div className="file-chips">
          {files.map((f) => <span className="chip" key={f.id}>📎 {f.name} <button className="link" onClick={() => setFiles((x) => x.filter((y) => y.id !== f.id))}>✕</button></span>)}
          {uploading > 0 && <span className="muted">Uploading…</span>}
          {uploadError && <span className="error">{uploadError}</span>}
        </div>
      )}
      <div className="composer">
        <input ref={fileInput} type="file" multiple hidden onChange={(e) => void pick(e.target.files)} />
        <button className="icon attach" title="Attach files (max 10 MB each)" onClick={() => fileInput.current?.click()} disabled={files.length >= 5}>📎</button>
        <textarea
          rows={1} placeholder={`Message ${convTitle(conv)}`} value={text}
          onChange={(e) => onChange(e.target.value)}
          onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); submit() } }}
        />
        <button onClick={submit} disabled={(!text.trim() && files.length === 0) || uploading > 0}>Send</button>
      </div>
      {showPins && <PinsModal conv={conv} onClose={() => setShowPins(false)} />}
    </section>
  )
}
