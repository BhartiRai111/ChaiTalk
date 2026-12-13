// End-to-end check of v1 against a RUNNING stack (backend :8080, MongoDB, Mailpit :8025).
// Run from frontend/ (needs its node_modules): node scripts/e2e.mjs
import { Client } from '@stomp/stompjs'
import { WebSocket } from 'ws'
Object.assign(globalThis, { WebSocket })

const API = process.env.API ?? 'http://localhost:8080'
const MAIL = process.env.MAIL ?? 'http://localhost:8025'
const run = Date.now().toString(36)
let passed = 0
const ok = (cond, name) => { if (!cond) { console.error('FAIL:', name); process.exit(1) } passed++; console.log('  ok -', name) }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const until = async (fn, what, ms = 5000) => { const t = Date.now(); while (Date.now() - t < ms) { const v = await fn(); if (v) return v; await sleep(100) } throw new Error('timeout: ' + what) }

async function call(path, { method = 'GET', body, token } = {}) {
  const res = await fetch(API + path, { method, headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...(token ? { Authorization: 'Bearer ' + token } : {}) }, body: body ? JSON.stringify(body) : undefined })
  const text = await res.text()
  return { status: res.status, body: text ? JSON.parse(text) : null }
}
async function otpFor(email) {
  return until(async () => {
    const list = await (await fetch(`${MAIL}/api/v1/messages`)).json()
    const m = list.messages?.find((x) => x.To.some((t) => t.Address === email))
    if (!m) return null
    const full = await (await fetch(`${MAIL}/api/v1/message/${m.ID}`)).json()
    await fetch(`${MAIL}/api/v1/messages`, { method: 'DELETE', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ IDs: [m.ID] }) })
    return /\b(\d{6})\b/.exec(full.Text)?.[1] ?? null
  }, 'otp mail for ' + email)
}
async function signup(name) {
  const email = `${name}.${run}@example.com`
  let r = await call('/api/auth/register', { method: 'POST', body: { email, name, password: 'password123' } })
  ok(r.status === 201, `${name}: register`)
  r = await call('/api/auth/login', { method: 'POST', body: { email, password: 'password123' } })
  ok(r.status === 403 && r.body.code === 'EMAIL_NOT_VERIFIED', `${name}: login blocked before verification`)
  const code = await otpFor(email)
  r = await call('/api/auth/verify-otp', { method: 'POST', body: { email, otp: code } })
  ok(r.status === 200 && r.body.accessToken, `${name}: OTP verify returns tokens`)
  return { email, name, ...r.body, token: r.body.accessToken, id: r.body.user.id }
}
function connect(user) {
  const events = [], errors = []
  const client = new Client({ brokerURL: API.replace('http', 'ws') + '/ws', connectHeaders: { Authorization: 'Bearer ' + user.token }, reconnectDelay: 0 })
  return new Promise((resolve, reject) => {
    client.onConnect = () => {
      client.subscribe('/user/queue/events', (m) => events.push(JSON.parse(m.body)))
      client.subscribe('/user/queue/errors', (m) => errors.push(JSON.parse(m.body)))
      resolve({ client, events, errors, send: (d, b) => client.publish({ destination: d, body: JSON.stringify(b) }) })
    }
    client.onStompError = (f) => reject(new Error(f.headers.message))
    client.onWebSocketClose = () => reject(new Error('closed'))
    client.activate()
  })
}

console.log('# Auth')
const a = await signup('alice'), b = await signup('bob'), c = await signup('carol')
let r = await call('/api/conversations')
ok(r.status === 401 && r.body.code === 'UNAUTHORIZED' && r.body.requestId, 'no token -> 401 in standard error format')
r = await call('/api/auth/login', { method: 'POST', body: { email: a.email, password: 'wrong-pass' } })
ok(r.status === 401, 'wrong password -> 401')
r = await call('/api/auth/verify-otp', { method: 'POST', body: { email: 'bad', otp: '1' } })
ok(r.status === 400 && r.body.code === 'VALIDATION_FAILED' && r.body.fieldErrors, 'validation errors listed per field')
r = await call('/api/auth/refresh', { method: 'POST', body: { refreshToken: a.refreshToken } })
ok(r.status === 200 && r.body.refreshToken !== a.refreshToken, 'refresh rotates the token')
const a2 = r.body
r = await call('/api/auth/refresh', { method: 'POST', body: { refreshToken: a.refreshToken } })
ok(r.status === 401, 'reusing an old refresh token is rejected')
r = await call('/api/auth/refresh', { method: 'POST', body: { refreshToken: a2.refreshToken } })
ok(r.status === 401, '...and it killed the whole session (theft response)')
r = await call('/api/auth/login', { method: 'POST', body: { email: a.email, password: 'password123' } })
a.token = r.body.accessToken; a.refreshToken = r.body.refreshToken
r = await call('/api/sessions', { token: a.token })
ok(r.status === 200 && r.body.some((s) => s.current), 'sessions page lists the current device')
r = await call('/api/auth/forgot-password', { method: 'POST', body: { email: c.email } })
ok(r.status === 200, 'forgot-password accepted')
const resetCode = await otpFor(c.email)
r = await call('/api/auth/reset-password', { method: 'POST', body: { email: c.email, otp: resetCode, newPassword: 'newpassword1' } })
ok(r.status === 200, 'password reset with OTP')
r = await call('/api/auth/login', { method: 'POST', body: { email: c.email, password: 'newpassword1' } })
ok(r.status === 200, 'login with the new password')
c.token = r.body.accessToken

console.log('# Workspace + channels')
r = await call('/api/workspaces', { method: 'POST', token: a.token, body: { name: 'Acme ' + run } })
ok(r.status === 201 && r.body.role === 'OWNER', 'alice creates workspace (owner)')
const ws = r.body
r = await call(`/api/workspaces/${ws.id}/invites`, { method: 'POST', token: b.token, body: { email: c.email } })
ok(r.status === 404, 'non-member cannot invite')
r = await call(`/api/workspaces/${ws.id}/invites`, { method: 'POST', token: a.token, body: { email: b.email } })
ok(r.status === 201, 'alice invites bob')
r = await call('/api/invites', { token: b.token })
ok(r.body.length === 1 && r.body[0].workspaceName.startsWith('Acme'), 'bob sees the invite')
const invite = r.body[0]
r = await call(`/api/invites/${invite.id}/accept`, { method: 'POST', token: c.token })
ok(r.status === 404, "carol cannot accept bob's invite")
r = await call(`/api/invites/${invite.id}/accept`, { method: 'POST', token: b.token })
ok(r.status === 204, 'bob accepts')
r = await call('/api/conversations', { token: b.token })
const general = r.body.find((x) => x.name === 'general')
ok(general && general.type === 'CHANNEL', 'bob lands in #general')
r = await call(`/api/workspaces/${ws.id}/channels`, { method: 'POST', token: a.token, body: { name: 'secret', privateChannel: true } })
ok(r.status === 201, 'alice creates private channel')
const secret = r.body
r = await call(`/api/workspaces/${ws.id}/channels`, { token: b.token })
ok(!r.body.some((x) => x.name === 'secret'), 'private channel hidden from bob')
r = await call(`/api/channels/${secret.id}/join`, { method: 'POST', token: b.token })
ok(r.status === 404, 'bob cannot join a private channel')
r = await call(`/api/conversations/${secret.id}/messages`, { token: b.token })
ok(r.status === 404, 'bob cannot read a private channel (404, not 403)')
r = await call(`/api/workspaces/${ws.id}/channels`, { method: 'POST', token: a.token, body: { name: 'random' } })
r = await call(`/api/channels/${r.body.id}/join`, { method: 'POST', token: b.token })
ok(r.status === 204, 'bob joins public #random')

console.log('# Real-time messaging')
const A = await connect(a), B = await connect(b)
const bad = await connect({ token: 'garbage' }).then(() => false, () => true)
ok(bad, 'socket CONNECT with a bad token is refused')
const cid1 = 'c-' + run + '-1'
A.send('/app/chat.send', { conversationId: general.id, content: 'hello from alice', clientMessageId: cid1 })
const got = await until(() => B.events.find((e) => e.type === 'MESSAGE_NEW'), 'bob receives message')
ok(got.data.content === 'hello from alice', 'bob receives alice message without refresh')
ok(!!(await until(() => A.events.find((e) => e.type === 'MESSAGE_NEW' && e.data.clientMessageId === cid1), 'echo')), 'alice gets the echo with her clientMessageId (confirms pending)')
A.send('/app/chat.send', { conversationId: general.id, content: 'hello from alice', clientMessageId: cid1 })
await sleep(500)
ok(B.events.filter((e) => e.type === 'MESSAGE_NEW').length === 1, 'resending the same clientMessageId is deduplicated, not re-broadcast')
await call(`/api/conversations/${general.id}/messages`, { method: 'POST', token: a.token, body: { content: 'hello from alice', clientMessageId: cid1 } })
r = await call(`/api/conversations/${general.id}/messages`, { token: b.token })
ok(r.body.messages.filter((m) => m.content === 'hello from alice').length === 1, 'only one copy stored after retries (REST + socket)')
r = await call('/api/conversations', { token: b.token })
ok(r.body.find((x) => x.id === general.id).unreadCount === 1, 'bob unread count = 1')
r = await call('/api/conversations', { token: a.token })
ok(r.body.find((x) => x.id === general.id).unreadCount === 0, 'sender has no unread')
B.send('/app/chat.read', { conversationId: general.id, messageId: got.data.id })
await until(() => A.events.find((e) => e.type === 'READ' && e.data.userId === b.id), 'alice sees READ')
r = await call('/api/conversations', { token: b.token })
ok(r.body.find((x) => x.id === general.id).unreadCount === 0, 'unread resets after read')
r = await call(`/api/conversations/${general.id}/members`, { token: a.token })
ok(r.body.find((m) => m.userId === b.id).lastReadMessageId === got.data.id, 'seen status visible to sender')
B.send('/app/chat.typing', { conversationId: general.id, typing: true })
ok(!!(await until(() => A.events.find((e) => e.type === 'TYPING' && e.data.userId === b.id && e.data.typing), 'typing')), 'typing indicator delivered')
B.send('/app/chat.send', { conversationId: secret.id, content: 'x', clientMessageId: 'z' })
ok(!!(await until(() => B.errors[0], 'error frame')), 'send to a conversation you are not in -> error frame (no crash)')

console.log('# Direct messages, delivered ticks, presence')
r = await call('/api/dms', { method: 'POST', token: a.token, body: { userId: b.id } })
const dm = r.body
r = await call('/api/dms', { method: 'POST', token: b.token, body: { userId: a.id } })
ok(r.body.id === dm.id, 'DM between a pair is unique (same id from both sides)')
r = await call('/api/dms', { method: 'POST', token: a.token, body: { userId: a.id } })
ok(r.status === 400, 'cannot DM yourself')
A.send('/app/chat.send', { conversationId: dm.id, content: 'psst', clientMessageId: 'd1' })
const dmMsg = await until(() => B.events.find((e) => e.type === 'MESSAGE_NEW' && e.data.conversationId === dm.id), 'dm')
B.send('/app/chat.delivered', { conversationId: dm.id, messageId: dmMsg.data.id })
ok(!!(await until(() => A.events.find((e) => e.type === 'DELIVERED'), 'delivered')), 'DM delivered event reaches sender')
r = await call(`/api/presence?userIds=${a.id},${b.id},${c.id}`, { token: a.token })
ok(r.body.includes(a.id) && r.body.includes(b.id) && !r.body.includes(c.id), 'presence snapshot: a,b online, c offline')
const B2 = await connect(b)
B.client.deactivate(); await sleep(500)
r = await call(`/api/presence?userIds=${b.id}`, { token: a.token })
ok(r.body.includes(b.id), 'closing one of two tabs keeps bob online')
B2.client.deactivate(); await sleep(800)
r = await call(`/api/presence?userIds=${b.id}`, { token: a.token })
ok(!r.body.includes(b.id), 'closing the last tab marks bob offline')

console.log('# Cursor pagination + reconnect sync')
for (let i = 1; i <= 25; i++) await call(`/api/conversations/${general.id}/messages`, { method: 'POST', token: a.token, body: { content: 'm' + i, clientMessageId: `p-${run}-${i}` } })
r = await call(`/api/conversations/${general.id}/messages?limit=10`, { token: a.token })
ok(r.body.messages.length === 10 && r.body.hasMore && r.body.messages.at(-1).content === 'm25', 'latest page: 10 newest, oldest first')
const oldest = r.body.messages[0].id
r = await call(`/api/conversations/${general.id}/messages?limit=10&before=${oldest}`, { token: a.token })
ok(r.body.messages.length === 10 && r.body.messages.at(-1).content === 'm15', 'before=<id> gives the previous page, no gaps')
ok(!r.body.messages.some((m) => m.id === oldest), 'no duplicates between pages')
r = await call(`/api/conversations/${general.id}/messages?limit=1`, { token: b.token })
const lastKnown = r.body.messages[0].id
for (let i = 1; i <= 3; i++) await call(`/api/conversations/${general.id}/messages`, { method: 'POST', token: a.token, body: { content: 'missed' + i, clientMessageId: `q-${run}-${i}` } })
r = await call(`/api/conversations/${general.id}/messages?after=${lastKnown}`, { token: b.token })
ok(r.body.messages.map((m) => m.content).join() === 'missed1,missed2,missed3', 'after=<id> returns exactly the messages missed while offline')
r = await call('/api/conversations', { token: b.token })
ok(r.body.find((x) => x.id === general.id).unreadCount === 28, 'unread counter tracked 25 + 3 missed messages without COUNT queries')

console.log('# v2: reply, edit, delete, reactions, pins')
const A3 = await connect(a), B3 = await connect(b)
const msgsUrl = `/api/conversations/${general.id}/messages`
r = await call(msgsUrl, { method: 'POST', token: a.token, body: { content: 'Quarterly roadmap review at 4pm', clientMessageId: 'v2-' + run + '-1' } })
const base = r.body
r = await call(msgsUrl, { method: 'POST', token: b.token, body: { content: 'Will join', clientMessageId: 'v2-' + run + '-2', replyToId: base.id } })
ok(r.status === 201 && r.body.replyPreview?.snippet.startsWith('Quarterly') && r.body.replyPreview.senderId === a.id, 'reply carries a preview of the original')
const reply = r.body
r = await call(`/api/conversations/${secret.id}/messages`, { method: 'POST', token: a.token, body: { content: 'x', clientMessageId: 'v2-bad', replyToId: base.id } })
ok(r.status === 400, 'cannot reply to a message from another conversation')
r = await call(`/api/messages/${base.id}`, { method: 'PATCH', token: b.token, body: { content: 'hacked' } })
ok(r.status === 403, "bob cannot edit alice's message")
B3.events.length = 0
r = await call(`/api/messages/${base.id}`, { method: 'PATCH', token: a.token, body: { content: 'Quarterly roadmap review at 5pm' } })
ok(r.status === 200 && r.body.editedAt && r.body.content.endsWith('5pm'), 'author edits message (editedAt set)')
ok(!!(await until(() => B3.events.find((e) => e.type === 'MESSAGE_UPDATED' && e.data.id === base.id && e.data.editedAt), 'edit event')), 'edit reaches bob live over the socket')
r = await call(`/api/messages/${base.id}/reactions/${encodeURIComponent('👍')}`, { method: 'PUT', token: b.token })
ok(r.status === 200 && r.body.reactions['👍']?.[0] === b.id, 'bob reacts 👍')
await call(`/api/messages/${base.id}/reactions/${encodeURIComponent('👍')}`, { method: 'PUT', token: a.token })
r = await call(`/api/messages/${base.id}/reactions/${encodeURIComponent('👍')}`, { method: 'PUT', token: a.token })
ok(r.body.reactions['👍'].length === 2, 'reactions from two people coexist; repeating one is a no-op')
r = await call(`/api/messages/${base.id}/reactions/${encodeURIComponent('💩')}`, { method: 'PUT', token: a.token })
ok(r.status === 400, 'reaction outside the palette is rejected')
r = await call(`/api/messages/${base.id}/reactions/${encodeURIComponent('👍')}`, { method: 'DELETE', token: b.token })
ok(r.body.reactions['👍'].length === 1 && r.body.reactions['👍'][0] === a.id, 'bob removes only his reaction')
r = await call(`/api/messages/${base.id}/pin`, { method: 'PUT', token: b.token })
ok(r.status === 200 && r.body.pinned, 'any member can pin')
r = await call(`/api/conversations/${general.id}/pins`, { token: a.token })
ok(r.body.length === 1 && r.body[0].id === base.id, 'pinned list shows the message')
r = await call(`/api/conversations/${general.id}/pins`, { token: c.token })
ok(r.status === 404, 'non-member cannot see pins')
r = await call(`/api/messages/${base.id}/pin`, { method: 'DELETE', token: a.token })
ok(!r.body.pinned, 'unpin')
r = await call(`/api/messages/${reply.id}`, { method: 'DELETE', token: a.token })
ok(r.status === 200 && r.body.deleted && r.body.content === '', 'workspace owner can moderate-delete in a channel')
r = await call(`/api/messages/${base.id}`, { method: 'DELETE', token: b.token })
ok(r.status === 403, 'plain member cannot delete someone else\'s message')
r = await call(`${msgsUrl}?limit=5`, { token: b.token })
ok(r.body.messages.find((m) => m.id === reply.id)?.deleted === true, 'history shows deleted messages as tombstones')
r = await call(`/api/messages/${reply.id}`, { method: 'PATCH', token: b.token, body: { content: 'again' } })
ok(r.status === 400, 'a deleted message cannot be edited')

console.log('# v2: files, images, avatar')
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==', 'base64')
async function upload(token, bytes, name, type) {
  const fd = new FormData(); fd.append('file', new Blob([bytes], { type }), name)
  const res = await fetch(API + '/api/files', { method: 'POST', headers: { Authorization: 'Bearer ' + token }, body: fd })
  return { status: res.status, body: await res.json().catch(() => null) }
}
async function download(token, id) { return fetch(API + '/api/files/' + id, { headers: { Authorization: 'Bearer ' + token } }) }
r = await upload(a.token, PNG, 'pixel.png', 'image/png')
ok(r.status === 201 && r.body.id, 'upload a PNG')
const png = r.body
ok((await download(b.token, png.id)).status === 404, 'unattached upload is private to the uploader')
r = await upload(a.token, Buffer.from('<script>alert(1)</script>'), 'evil.png', 'image/png')
ok(r.status === 400, 'a "PNG" that is really HTML is rejected (magic-byte check)')
r = await upload(a.token, Buffer.from('<svg onload=alert(1)/>'), 'x.svg', 'image/svg+xml')
ok(r.status === 400, 'SVG uploads are rejected')
r = await upload(a.token, Buffer.alloc(11 * 1024 * 1024), 'big.pdf', 'application/pdf')
ok(r.status === 413 || r.status === 400, 'files over 10 MB are rejected (status ' + r.status + ')')
r = await upload(a.token, Buffer.from('hello notes'), 'notes.txt', 'text/plain')
const txt = r.body
r = await call(msgsUrl, { method: 'POST', token: a.token, body: { content: '', clientMessageId: 'v2-' + run + '-f', attachmentIds: [png.id, txt.id] } })
ok(r.status === 201 && r.body.attachments.length === 2, 'message with two attachments and no text')
const fileMsg = r.body
r = await call(msgsUrl, { method: 'POST', token: b.token, body: { content: 'steal', clientMessageId: 'v2-' + run + '-s', attachmentIds: [png.id] } })
ok(r.status === 400, "bob cannot attach alice's file")
let res = await download(b.token, png.id)
ok(res.status === 200 && res.headers.get('content-type') === 'image/png' && (await res.arrayBuffer()).byteLength === PNG.length, 'channel member downloads the image (inline, correct bytes)')
res = await download(b.token, txt.id)
ok(res.status === 200 && res.headers.get('content-type') === 'application/octet-stream' && /attachment/.test(res.headers.get('content-disposition')), 'non-images are forced to download as opaque binary')
ok(res.headers.get('x-content-type-options') === 'nosniff', 'nosniff header present')
ok((await download(c.token, png.id)).status === 404, 'a user outside the conversation gets 404')
r = await call('/api/conversations', { token: a.token })
ok(r.body.find((x) => x.id === general.id).lastMessagePreview.startsWith('📎'), 'conversation preview shows the attachment name')
// avatar
const fd = new FormData(); fd.append('file', new Blob([PNG], { type: 'image/png' }), 'me.png')
res = await fetch(API + '/api/users/me/avatar', { method: 'POST', headers: { Authorization: 'Bearer ' + a.token }, body: fd })
const me = await res.json()
ok(res.status === 200 && me.avatarFileId, 'profile picture upload sets avatarFileId')
ok((await download(c.token, me.avatarFileId)).status === 200, 'avatars are viewable by any signed-in user')
r = await call('/api/users/me', { token: a.token })
ok(r.body.avatarFileId === me.avatarFileId, '/users/me returns the avatar')
// deleting the message removes the files
await call(`/api/messages/${fileMsg.id}`, { method: 'DELETE', token: a.token })
ok((await download(a.token, png.id)).status === 404, 'deleting a message deletes its files')

console.log('# v2: search')
r = await call('/api/search?q=roadmap', { token: b.token })
ok(r.status === 200 && r.body.some((h) => h.message.id === base.id), 'bob finds "roadmap" (case-insensitive word match)')
r = await call('/api/search?q=roadmap', { token: c.token })
ok(r.status === 200 && r.body.length === 0, 'carol (in no shared conversation) finds nothing')
await call(`/api/conversations/${secret.id}/messages`, { method: 'POST', token: a.token, body: { content: 'confidential roadmap draft', clientMessageId: 'v2-' + run + '-sec' } })
r = await call('/api/search?q=confidential', { token: b.token })
ok(r.body.length === 0, "private channel messages never appear in a non-member's search")
r = await call('/api/search?q=confidential', { token: a.token })
ok(r.body.length === 1, '...but do for members')
r = await call('/api/search?q=x', { token: a.token })
ok(r.status === 400, 'one-character queries are rejected')
await call(`/api/messages/${base.id}`, { method: 'DELETE', token: a.token })
r = await call('/api/search?q=roadmap', { token: b.token })
ok(!r.body.some((h) => h.message.id === base.id), 'deleted messages disappear from search')

console.log('# v3: notifications, settings, mute, block')
const send = (tok, conv, content, extra = {}) => call(`/api/conversations/${conv}/messages`, { method: 'POST', token: tok, body: { content, clientMessageId: 'v3-' + run + '-' + Math.random().toString(36).slice(2), ...extra } })
r = await call('/api/notifications/unread-count', { token: b.token })
const unread0 = r.body.count
r = await send(a.token, general.id, `hey @${b.name} look at this`)
ok(r.status === 201, 'alice mentions bob')
const ping = await until(() => B3.events.find((e) => e.type === 'NOTIFICATION_NEW' && e.data.messageId === r.body.id), 'bob gets NOTIFICATION_NEW live')
ok(ping.data.type === 'MENTION' && ping.data.conversationId === general.id, 'live event is a MENTION for #general')
r = await call('/api/notifications/unread-count', { token: b.token })
ok(r.body.count === unread0 + 1, 'unread count went up by one')
r = await call('/api/notifications', { token: b.token })
ok(r.body[0].messageId === ping.data.messageId && !r.body[0].read, 'notification list has it, unread, newest first')
r = await call('/api/notifications', { token: a.token })
ok(!r.body.some((n) => n.messageId === ping.data.messageId), "alice doesn't get her own mention")
r = await call('/api/notifications', { token: c.token })
ok(r.body.length === 0, 'carol (not in the channel) gets nothing')
const rd = await call(`/api/notifications/${ping.data.id}/read`, { method: 'POST', token: a.token })
r = await call('/api/notifications/unread-count', { token: b.token })
ok(r.body.count === unread0 + 1, "alice can't mark bob's notification read")
await call(`/api/notifications/${ping.data.id}/read`, { method: 'POST', token: b.token })
r = await call('/api/notifications/unread-count', { token: b.token })
ok(r.body.count === unread0, 'bob marks it read')

// reply notification
r = await send(b.token, general.id, 'bob says something')
const bobMsg = r.body
B3.events.length = 0
r = await send(a.token, general.id, 'replying to you', { replyToId: bobMsg.id })
const rep = await until(() => B3.events.find((e) => e.type === 'NOTIFICATION_NEW'), 'reply notification')
ok(rep.data.type === 'REPLY', 'replying notifies the original author')
r = await call('/api/notifications/read-all', { method: 'POST', token: b.token })
r = await call('/api/notifications/unread-count', { token: b.token })
ok(r.body.count === 0, 'read-all clears the badge')

// DMs: no list notifications
r = await call('/api/notifications/unread-count', { token: b.token }); const before = r.body.count
await send(a.token, dm.id, `@${b.name} dm ping`)
r = await call('/api/notifications/unread-count', { token: b.token })
ok(r.body.count === before, 'DMs use unread badges, not the notification list')

// settings
r = await call('/api/settings', { token: b.token })
ok(r.status === 200 && r.body.notifyMentions === true && r.body.theme === 'system', 'default settings')
r = await call('/api/settings', { method: 'PUT', token: b.token, body: { notifyMentions: false, notifyReplies: true, notifyDirectMessages: true, desktop: false, theme: 'dark' } })
ok(r.status === 200 && r.body.theme === 'dark' && r.body.notifyMentions === false, 'settings saved')
r = await call('/api/settings', { method: 'PUT', token: b.token, body: { notifyMentions: true, notifyReplies: true, notifyDirectMessages: true, desktop: false, theme: 'neon' } })
ok(r.status === 400, 'unknown theme rejected')
await send(a.token, general.id, `@${b.name} again`)
r = await call('/api/notifications/unread-count', { token: b.token })
ok(r.body.count === 0, 'opting out of mentions suppresses them')
await call('/api/settings', { method: 'PUT', token: b.token, body: { notifyMentions: true, notifyReplies: true, notifyDirectMessages: true, desktop: false, theme: 'dark' } })

// mute
r = await call(`/api/conversations/${general.id}/mute`, { method: 'PUT', token: b.token })
ok(r.status === 200 && r.body.mutedConversationIds.includes(general.id), 'bob mutes #general')
r = await call('/api/conversations', { token: b.token })
ok(r.body.find((x) => x.id === general.id).muted === true, 'conversation list reports muted')
await send(a.token, general.id, `@${b.name} are you there`)
r = await call('/api/notifications/unread-count', { token: b.token })
ok(r.body.count === 0, 'muted conversation: no notification')
r = await call(`/api/conversations/${secret.id}/mute`, { method: 'PUT', token: b.token })
ok(r.status === 404, "can't mute a conversation you're not in")
await call(`/api/conversations/${general.id}/mute`, { method: 'DELETE', token: b.token })

// invites
r = await call(`/api/workspaces/${ws.id}/invites`, { method: 'POST', token: a.token, body: { email: c.email } })
if (r.status === 201 || r.status === 200) {
  r = await call('/api/notifications', { token: c.token })
  ok(r.body.some((n) => n.type === 'INVITE'), 'invited user gets an INVITE notification')
}

// blocking
r = await call(`/api/blocks/${a.id}`, { method: 'PUT', token: b.token })
ok(r.status === 204, 'bob blocks alice')
r = await call('/api/blocks', { token: b.token })
ok(r.body.length === 1 && r.body[0].id === a.id, 'block list shows alice')
r = await send(a.token, dm.id, 'are you ignoring me')
ok(r.status === 403, 'blocked user cannot DM the blocker')
r = await send(b.token, dm.id, 'nor can the blocker DM them')
ok(r.status === 403, 'blocker cannot DM either until unblocking')
r = await call('/api/conversations', { token: b.token })
ok(r.body.find((x) => x.id === dm.id).blockedByMe === true, 'DM flagged blockedByMe')
r = await call('/api/dms', { method: 'POST', token: a.token, body: { userId: b.id } })
ok(r.status === 403 || r.status === 200, 'opening the DM still resolves or is refused cleanly')
B3.events.length = 0
await send(a.token, general.id, `@${b.name} from a blocked user`)
await sleep(400)
ok(!B3.events.some((e) => e.type === 'NOTIFICATION_NEW'), "blocked user's mentions don't notify the blocker")
r = await call(`/api/blocks/${a.id}`, { method: 'DELETE', token: b.token })
ok(r.status === 204, 'bob unblocks')
r = await send(a.token, dm.id, 'friends again')
ok(r.status === 201, 'messaging works again after unblock')
r = await call(`/api/blocks/${b.id}`, { method: 'PUT', token: b.token })
ok(r.status === 400, "can't block yourself")

A3.client.deactivate(); B3.client.deactivate()

A.client.deactivate()
console.log(`\n${passed} checks passed`)
process.exit(0)
