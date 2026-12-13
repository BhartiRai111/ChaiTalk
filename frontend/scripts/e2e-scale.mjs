// Two backend instances + shared Redis/Mongo: users connected to DIFFERENT servers must still talk to each other.
// Run: API1=http://localhost:8081 API2=http://localhost:8082 node scripts/e2e-scale.mjs
import { Client } from '@stomp/stompjs'
import { WebSocket } from 'ws'
Object.assign(globalThis, { WebSocket })

const API1 = process.env.API1 ?? 'http://localhost:8081'
const API2 = process.env.API2 ?? 'http://localhost:8082'
const MAIL = process.env.MAIL ?? 'http://localhost:8025'
const run = Date.now().toString(36)
let passed = 0
const ok = (cond, name) => { if (!cond) { console.error('FAIL:', name); process.exit(1) } passed++; console.log('  ok -', name) }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const until = async (fn, what, ms = 5000) => { const t = Date.now(); while (Date.now() - t < ms) { const v = await fn(); if (v) return v; await sleep(100) } throw new Error('timeout: ' + what) }

async function call(api, path, { method = 'GET', body, token } = {}) {
  const res = await fetch(api + path, { method, headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...(token ? { Authorization: 'Bearer ' + token } : {}) }, body: body ? JSON.stringify(body) : undefined })
  const text = await res.text()
  return { status: res.status, headers: res.headers, body: text ? JSON.parse(text) : null }
}
async function otpFor(email) {
  return until(async () => {
    const list = await (await fetch(`${MAIL}/api/v1/messages`)).json()
    const m = list.messages?.find((x) => x.To.some((t) => t.Address === email))
    if (!m) return null
    const full = await (await fetch(`${MAIL}/api/v1/message/${m.ID}`)).json()
    return /\b(\d{6})\b/.exec(full.Text)?.[1] ?? null
  }, 'otp ' + email)
}
async function signup(api, name) {
  const email = `${name}.${run}@example.com`
  await call(api, '/api/auth/register', { method: 'POST', body: { email, name, password: 'password123' } })
  const r = await call(api, '/api/auth/verify-otp', { method: 'POST', body: { email, otp: await otpFor(email) } })
  return { name, email, token: r.body.accessToken, id: r.body.user.id }
}
function connect(api, user) {
  const events = [], presence = []
  const client = new Client({ brokerURL: api.replace('http', 'ws') + '/ws', connectHeaders: { Authorization: 'Bearer ' + user.token }, reconnectDelay: 0 })
  return new Promise((resolve, reject) => {
    client.onConnect = () => {
      client.subscribe('/user/queue/events', (m) => events.push(JSON.parse(m.body)))
      client.subscribe('/topic/presence', (m) => presence.push(JSON.parse(m.body)))
      resolve({ client, events, presence, send: (d, b) => client.publish({ destination: d, body: JSON.stringify(b) }) })
    }
    client.onStompError = (f) => reject(new Error(f.headers.message))
    client.onWebSocketClose = () => reject(new Error('closed'))
    client.activate()
  })
}

console.log('# Two instances')
const p1 = await call(API1, '/api/ping'), p2 = await call(API2, '/api/ping')
ok(p1.body.instance !== p2.body.instance, `different instances answer (${p1.body.instance} vs ${p2.body.instance})`)
ok(p1.headers.get('x-instance') === p1.body.instance, 'X-Instance header names the serving backend')

const alice = await signup(API1, 'alice'), bob = await signup(API2, 'bob')
ok(!!alice.token && !!bob.token, 'accounts created through different instances share one database')
let r = await call(API1, '/api/workspaces', { method: 'POST', token: alice.token, body: { name: 'Scale ' + run } })
const ws = r.body
await call(API1, `/api/workspaces/${ws.id}/invites`, { method: 'POST', token: alice.token, body: { email: bob.email } })
r = await call(API2, '/api/invites', { token: bob.token })
await call(API2, `/api/invites/${r.body[0].id}/accept`, { method: 'POST', token: bob.token })
r = await call(API2, '/api/conversations', { token: bob.token })
const general = r.body.find((c) => c.name === 'general')

console.log('# Cross-server real-time')
const A = await connect(API1, alice)   // alice's socket lives on server 1
const B = await connect(API2, bob)     // bob's socket lives on server 2
await sleep(300)
A.send('/app/chat.send', { conversationId: general.id, content: 'hello across servers', clientMessageId: 'cs-' + run + '-1' })
const got = await until(() => B.events.find((e) => e.type === 'MESSAGE_NEW'), 'bob (server 2) receives alice (server 1) message')
ok(got.data.content === 'hello across servers', 'message sent on server 1 reaches a socket on server 2')
ok(!!(await until(() => A.events.find((e) => e.type === 'MESSAGE_NEW'), 'echo')), 'sender still gets her own echo')
ok(typeof got.data.createdAt === 'string' && got.data.createdAt.includes('T'), 'timestamps survive Redis as ISO strings')
B.send('/app/chat.send', { conversationId: general.id, content: 'reply from server 2', clientMessageId: 'cs-' + run + '-2' })
ok(!!(await until(() => A.events.find((e) => e.type === 'MESSAGE_NEW' && e.data.content === 'reply from server 2'), 'reverse')), 'and the reverse direction works')
B.send('/app/chat.typing', { conversationId: general.id, typing: true })
ok(!!(await until(() => A.events.find((e) => e.type === 'TYPING' && e.data.userId === bob.id), 'typing')), 'typing indicator crosses servers')
await call(API1, `/api/conversations/${general.id}/messages`, { method: 'POST', token: alice.token, body: { content: 'sent via REST on server 1', clientMessageId: 'cs-' + run + '-3' } })
const restMsg = await until(() => B.events.find((e) => e.type === 'MESSAGE_NEW' && e.data.content === 'sent via REST on server 1'), 'rest')
ok(!!restMsg, 'a REST send on server 1 is pushed to a socket on server 2')
B.send('/app/chat.read', { conversationId: general.id, messageId: restMsg.data.id })
ok(!!(await until(() => A.events.find((e) => e.type === 'READ' && e.data.userId === bob.id), 'read')), 'read receipt crosses servers')

console.log('# Presence across servers')
ok(A.presence.some((p) => p.userId === bob.id && p.online), "alice's server saw bob come online on the other server")
r = await call(API1, `/api/presence?userIds=${bob.id}`, { token: alice.token })
ok(r.body.includes(bob.id), "server 1 reports bob (connected to server 2) as online")
const B2 = await connect(API1, bob)
B.client.deactivate(); await sleep(600)
r = await call(API1, `/api/presence?userIds=${bob.id}`, { token: alice.token })
ok(r.body.includes(bob.id), 'bob stays online while his second tab (other server) is open')
B2.client.deactivate(); await sleep(800)
r = await call(API1, `/api/presence?userIds=${bob.id}`, { token: alice.token })
ok(!r.body.includes(bob.id), 'offline once the last socket on any server is gone')
ok(A.presence.some((p) => p.userId === bob.id && !p.online), 'offline broadcast reached alice')

console.log('# Shared rate limit')
let limited = 0
for (let i = 0; i < 40; i++) {
  const r2 = await call(i % 2 ? API1 : API2, '/api/auth/login', { method: 'POST', body: { email: 'nobody@example.com', password: 'whatever12' } })
  if (r2.status === 429) limited++
}
ok(limited >= 8, `limit of 30/min is shared by both instances (20 requests each, ${limited} blocked)`)

A.client.deactivate()
console.log(`\n${passed} checks passed`)
process.exit(0)
