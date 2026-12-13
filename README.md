# ChaiTalk ☕

*Where your team talks, real-time.* A Slack-style team chat: workspaces, channels, DMs and groups, with live messages,
typing, seen/delivered ticks, unread badges and presence.

**Stack:** Java 21 + Spring Boot 3 (REST + WebSocket/STOMP, JWT) · MongoDB · React + TypeScript (Vite) · Mailpit (local OTP mail) · Redis (pub/sub, presence, rate limits) · Nginx.

Branches: `main` = stable, `develop` = work in progress.

## Status: v1 (core real-time) complete

| Step | What | Where |
|---|---|---|
| 1 | Project setup, one error format, request-id logging, health check, docker-compose | `common/`, `docker-compose.yml`, `/api/ping`, `/actuator/health` |
| 2 | Auth: register + email OTP, login, refresh-token rotation, logout, forgot/reset password, sessions page | `auth/`, `pages/AuthPages.tsx`, `pages/SessionsPage.tsx` |
| 3 | Workspaces, invites (accept/reject, roles), public/private channels, join/leave | `workspace/`, `chat/ChatService` |
| 4 | DMs, groups, REST messaging, cursor pagination | `chat/` |
| 5 | WebSocket: live messages, typing, delivered/seen, unread, presence | `realtime/`, `lib/realtime.ts`, `lib/chat.tsx` |
| 6 | Reliability: reconnect with backoff+jitter, missed-message sync, auto-retry of unsent messages, multi-tab | `lib/chat.tsx`, `lib/realtime.ts`, `lib/api.ts` |

## Status: v2 (chat features) complete

| Step | What | Where |
|---|---|---|
| 7 | Reply (with quoted preview), edit, delete (soft), emoji reactions, pins. All update live for everyone | `chat/MessageService`, `chat/MessageMapper`, `pages/ChatView.tsx` |
| 8 | Images and files (up to 10 MB), image preview, profile picture | `files/`, `components.tsx` |
| 9 | Message search (members only) and pinned-messages list | `MessageService.search`, `Shell.tsx` |

## Status: v3 (production) complete

| Step | What | Where |
|---|---|---|
| 10 | Scale out: 2 backend instances, Redis pub/sub fan-out, shared presence and rate limit | `realtime/`, `config/Redis*` |
| 11 | @mention / reply / invite notifications (bell + optional desktop popups), settings, mute, block, dark theme | `notify/`, `block/`, `pages/Shell.tsx` |
| 12 | Dockerfiles, Nginx load balancer + WebSocket proxy, full compose stack, GitHub Actions CI | `*/Dockerfile`, `frontend/nginx.conf`, `docker-compose.full.yml`, `.github/workflows/ci.yml` |

### Architecture

```
            browser ──HTTP/WS──► Nginx (:8088) ──round-robin──► backend1 ┐
                                    │ serves the React build   backend2 ┤──► MongoDB   (data)
                                    │                                    ├──► Redis     (pub/sub, presence, rate limit)
                                    └ /api  /ws                          └──► shared volume or MinIO (files)
```
A message sent to backend1 is saved in MongoDB, published on Redis channel `chaitalk:events`, and **every** instance delivers it to
the sockets it holds. So Alice on backend1 and Bob on backend2 see each other live. No sticky sessions are needed.

## Run it

**Everything in containers (2 backends behind Nginx):**
```bash
docker compose -f docker-compose.full.yml up --build     # app: http://localhost:8088, OTP mail: http://localhost:8025
# Docker Hub rate-limited?  REGISTRY=mirror.gcr.io/library/ docker compose -f docker-compose.full.yml up --build
```
Set `JWT_SECRET` (32+ chars) in your environment for anything other than a demo.

**For development (hot reload):**

```bash
docker compose up -d            # MongoDB, Redis, Mailpit (OTP inbox: http://localhost:8025)
cd backend && mvn spring-boot:run
cd frontend && npm install && npm run dev      # http://localhost:5173
```
Open two browsers (one incognito), register two users (the OTP arrives in Mailpit), create a workspace in one,
invite the other by email.

Run two instances locally in Redis mode (what the full stack does):
```bash
for p in 1 2; do SERVER_PORT=808$p REALTIME_MODE=redis REDIS_HEALTH=true INSTANCE_ID=app$p java -jar backend/target/chaitalk-backend-0.1.0.jar & done
cd frontend && API1=http://localhost:8081 API2=http://localhost:8082 npm run e2e:scale   # 16 checks: cross-server delivery, presence, shared rate limit
```

Tests: `cd backend && mvn test` (44 unit tests, no DB needed).
End-to-end (needs MongoDB + Mailpit + a backend running): `cd frontend && API=http://localhost:8080 npm run e2e` — 122 checks over REST + WebSocket.
CI (`.github/workflows/ci.yml`) runs the unit tests, the frontend build and both e2e suites against two real instances on every push.

Files are stored on local disk by default (`backend/data/files`). To use MinIO (S3-compatible, in docker-compose) start the backend
with `STORAGE_TYPE=minio`. Note: the MinIO adapter is written against the official SDK but was not run in the development sandbox.

## Design decisions (the interview part)

- **One `conversations` collection** for DIRECT / GROUP / CHANNEL (`type` field) instead of three models: membership,
  read state and unread logic live in one place. A DM pair is made unique by `directKey = "<lowId>:<highId>"` + a unique index.
- **Cursor pagination on a per-conversation sequence, not `createdAt`.** Two messages in the same millisecond make `createdAt` cursors
  skip or duplicate. A message id is `<conversationId>:<12-digit sequence>`, the sequence taken with an atomic `findAndModify $inc`
  on the conversation, so ids sort in send order. `?before=<id>` loads older pages, `?after=<id>` catches up after a reconnect.
  *(v1 used plain ObjectIds. The two-instance test showed they are only time-ordered per process, so messages written by different
  servers could sort wrongly and be skipped by `after=` — fixed in v3 step 10.)*
- **Unread is a counter, not a COUNT().** Each member document has `unreadCount`: `$inc` on send, recomputed only when the user reads.
  At 10k users a COUNT per conversation per page load is what would fall over first.
- **Idempotent sends.** Every message carries a client-generated `clientMessageId` with a unique index
  `(conversationId, senderId, clientMessageId)`. Network retries (socket *and* REST) can never create duplicates.
- **Optimistic UI + outbox.** A message shows instantly as "sending"; the server echo (carrying the same `clientMessageId`) confirms it.
  Unconfirmed messages are retried with growing delay, then marked "failed · retry".
- **Reconnect storms.** Clients reconnect with exponential backoff + jitter; on connect they refetch only what they missed.
- **Refresh tokens rotate, with reuse detection.** Token = `<sessionId>.<secret>`, only hashes stored. Presenting an already-used token
  revokes that session (theft signal). Across tabs, refreshes are serialised with a Web Lock so two tabs do not trip this.
- **Auth for WebSockets** happens on the STOMP `CONNECT` frame (browsers cannot set headers on the handshake); subscriptions are
  restricted to `/user/queue/*` and `/topic/presence`.
- **Non-members get 404, not 403**, so private channels cannot be probed. Login errors never reveal whether an email exists.
- **Delivered ticks only in DMs**; groups show "Seen by N". Per-member delivery tracking in groups costs far more than it tells you.
- **Typing events are throttled** client-side (≤1 per 2 s) and expire on their own after 4 s.
- **Presence counts sockets per user**, so closing one tab does not flip you offline.

### "What breaks at 10,000 users?"
Polling breaks the DB first (5,000 requests/s, most answering "nothing new"). WebSockets keep idle connections cheap; what hurts is
**fan-out across servers**: user A on server 1 and user B on server 2. All server→user pushes go through one class,
`RealtimeNotifier`; with `REALTIME_MODE=redis` it publishes to Redis pub/sub so every instance delivers to its own sockets (done, tested with two JVMs).
Also needed: an upgrade-aware load balancer (Nginx, done), `ulimit` for file descriptors, heartbeats (on: 10 s), backoff+jitter on reconnect (done).
Next limit after that: one Redis channel carries every event, so each instance filters all of them. Sharding by user/workspace or Redis Streams/Kafka is the next step.

### v2 decisions
- **Soft delete.** The row stays (replies that quote it, pagination cursors and unread math keep working); content, files, reactions and pin are wiped. Deleted messages leave search.
- **Reactions use atomic `$addToSet` / `$pull`**, restricted to a fixed 8-emoji palette (safe as Mongo field names, predictable UI). Two people reacting at the same moment never lose one.
- **One `MESSAGE_UPDATED` event** carries the full new message for edit, delete, reaction and pin, so the client has a single code path. After a reconnect the newest page is refetched so changes made while offline are not missed.
- **Reply previews are resolved server-side in one query per page** (no N+1) and show the original's snippet even after it was edited.
- **Files are never public.** Metadata + access rules live in MongoDB: an upload is private to its uploader until it is attached to a message, then readable only by that conversation's members (404 for everyone else). Avatars are readable by any signed-in user.
- **Upload hardening:** allow-list of types (no SVG/HTML), images must match their magic bytes, storage keys are server-generated UUIDs (no path traversal), non-images are always served as `application/octet-stream` + `attachment`, `nosniff` on everything. Because `<img>` cannot send an Authorization header, the UI fetches the bytes and shows a blob URL.
- **Search** is a MongoDB text index with language `none` (no English stemming; better for Hinglish). It matches whole words, not substrings, and the member filter is part of the query so other rooms never leak.
- **Idempotent sends still hold with attachments:** `claim()` of an already-attached file in the same conversation is a no-op, so a retried send returns the stored message.

### v3 decisions
- **Two modes, one interface.** `REALTIME_MODE=local` (default, zero dependencies) or `redis`. Presence and rate limiting have the same two implementations behind interfaces, so unit tests and a laptop run need no Redis.
- **Presence in Redis** is a sorted set per user (one entry per socket, scored by expiry) refreshed by a 15 s heartbeat. If a whole server dies its sockets age out in ≤45 s instead of leaving users "online" forever.
- **Shared rate limit.** A per-IP counter in Redis, so hammering both instances still hits one limit (test: 40 requests split over two servers, 14 blocked at 30/min). Behind Nginx the real client IP comes from `X-Forwarded-For` (`FORWARD_HEADERS=native`, trusted only from private-network proxies; Nginx *overwrites* the header so clients cannot spoof it).
- **Notifications are for mentions, replies and invites**, not every message: a list of everything is noise. Rules: you never notify yourself; DMs use unread badges (and optional desktop popups); a muted conversation suppresses everything; someone you blocked never notifies you; a reply that also @mentions you counts once, as a mention. Mentions match whole names (`@Asha Rao` ≠ `@Asha Raoul`, `me@bob.com` is not a mention).
- **Blocking is a DM-level rule** enforced on the server (either direction → 403), and the blocker's UI replaces the composer with an "Unblock" notice.
- **Settings live on the account** (including the theme), so dark mode follows you to another device; the theme is also cached in `localStorage` so there is no light-mode flash on load.
- **Files across instances:** the full compose stack mounts one shared volume into both backends; with MinIO (`STORAGE_TYPE=minio`) that is not needed.

## Known limits
- Access tokens (15 min) are not checked against revoked sessions on every request; revoking a device takes effect at its next refresh.
- Blocking only stops DMs and notifications. A blocked user's messages are still visible in shared channels and groups.
- A send the server refuses permanently (e.g. you were blocked) is marked failed by matching the error to the oldest in-flight message; errors carry no message id.
- MongoDB runs as a single node here. Real production wants a replica set (and `retryWrites`), which this code already tolerates.
- Access tokens (15 min) are not checked against revoked sessions on every request; revoking a device takes effect at its next refresh.
- Presence is broadcast to everyone connected; scoping it to people who share a workspace is a future task.
- Search results open the conversation but do not scroll to the matched message (needs an "around this id" page query).
- A file uploaded but never sent stays orphaned in storage (a cleanup job is a future chore).
- Search matches whole words only (no prefix/substring); a dedicated engine would be the next step.
