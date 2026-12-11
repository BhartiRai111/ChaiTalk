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

A.client.deactivate()
console.log(`\n${passed} checks passed`)
process.exit(0)
