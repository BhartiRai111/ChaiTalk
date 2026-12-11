import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { useChat } from '../lib/chat'
import type { Conversation, Message } from '../types'

export function convTitle(c: Conversation) {
  if (c.type === 'CHANNEL') return `# ${c.name}`
  if (c.type === 'GROUP') return c.name ?? 'Group'
  return c.peer?.name ?? 'Direct message'
}

export default function ChatView({ conv }: { conv: Conversation }) {
  const { me, messages, hasMore, members, typing, online, names, send, retry, loadOlder, setTyping, leave, status } = useChat()
  const list = messages[conv.id]
  const others = (members[conv.id] ?? []).filter((m) => m.userId !== me)
  const [text, setText] = useState('')
  const box = useRef<HTMLDivElement>(null)
  const stick = useRef(true)          // follow new messages only while the user is at the bottom
  const prevHeight = useRef(0)
  const loadingOlder = useRef(false)
  const stopTyping = useRef<number>()

  // Opening a conversation (or switching) starts at the bottom.
  useEffect(() => { stick.current = true; setText('') }, [conv.id])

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
    if (!text.trim()) return
    stick.current = true
    send(conv.id, text)
    setText('')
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

  const lastMine = [...(list ?? [])].reverse().find((m) => m.senderId === me && !m.id.startsWith('tmp-'))
  const typingNames = (typing[conv.id] ?? []).map((id) => names[id] ?? 'Someone')

  const ticks = (m: Message) => {
    if (m.status === 'sending') return <span className="tick" title="Sending">🕓</span>
    if (m.status === 'failed') return <button className="link danger-text" onClick={() => retry(conv.id, m.clientMessageId)}>⚠ Failed · retry</button>
    const seenBy = others.filter((u) => u.lastReadMessageId && u.lastReadMessageId >= m.id)
    if (conv.type === 'DIRECT') {
      const o = others[0]
      if (seenBy.length) return <span className="tick seen" title="Seen">✓✓</span>
      if (o?.lastDeliveredMessageId && o.lastDeliveredMessageId >= m.id) return <span className="tick" title="Delivered">✓✓</span>
      return <span className="tick" title="Sent">✓</span>
    }
    if (m.id === lastMine?.id && seenBy.length) return <span className="tick seen">Seen by {seenBy.length}</span>
    return <span className="tick">✓</span>
  }

  return (
    <section className="chat">
      <header className="chat-head">
        <div>
          <b>{convTitle(conv)}</b>
          {conv.type === 'DIRECT' && conv.peer && (
            <span className={`dot ${online.has(conv.peer.id) ? 'on' : ''}`} title={online.has(conv.peer.id) ? 'Online' : 'Offline'} />
          )}
          {conv.type !== 'DIRECT' && <span className="muted"> · {(members[conv.id] ?? []).length} members</span>}
        </div>
        {conv.type === 'CHANNEL' && conv.name !== 'general' && <button className="link" onClick={() => leave(conv.id)}>Leave</button>}
      </header>
      {status !== 'online' && <div className="banner">{status === 'connecting' ? 'Connecting…' : 'Offline. Reconnecting, your messages will be sent when you are back.'}</div>}

      <div className="messages" ref={box} onScroll={onScroll}>
        {hasMore[conv.id] && <div className="muted center">Scroll up for older messages</div>}
        {!list && <div className="muted center">Loading…</div>}
        {list?.length === 0 && <div className="muted center">No messages yet. Say hello!</div>}
        {list?.map((m) => {
          const mine = m.senderId === me
          return (
            <div key={m.clientMessageId || m.id} className={`msg ${mine ? 'mine' : ''} ${m.status ?? ''}`}>
              {!mine && conv.type !== 'DIRECT' && <div className="sender">{names[m.senderId] ?? '…'}</div>}
              <div className="bubble">{m.content}</div>
              <div className="meta">
                {new Date(m.createdAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })} {mine && ticks(m)}
              </div>
            </div>
          )
        })}
      </div>

      <div className="typing">{typingNames.length > 0 && `${typingNames.join(', ')} ${typingNames.length > 1 ? 'are' : 'is'} typing…`}</div>
      <div className="composer">
        <textarea
          rows={1} placeholder={`Message ${convTitle(conv)}`} value={text}
          onChange={(e) => onChange(e.target.value)}
          onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); submit() } }}
        />
        <button onClick={submit} disabled={!text.trim()}>Send</button>
      </div>
    </section>
  )
}
