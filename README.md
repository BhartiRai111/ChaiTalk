# ChaiTalk ☕

*Where your team talks, real-time.* A Slack-style team chat: workspaces, channels, DMs and groups, with live messages,
typing, seen/delivered ticks, unread badges and presence.

**Stack:** Java 21 + Spring Boot 3 (REST + WebSocket/STOMP, JWT) · MongoDB · React + TypeScript (Vite) · Mailpit (local OTP mail) · Redis (arrives in v3).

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

v3 (2 instances + Redis pub/sub + Nginx, notifications, blocking, dark theme, CI) is next.

## Run it

```bash
docker compose up -d            # MongoDB, Redis, Mailpit (OTP inbox: http://localhost:8025)
cd backend && mvn spring-boot:run
cd frontend && npm install && npm run dev      # http://localhost:5173
```
Open two browsers (one incognito), register two users (the OTP arrives in Mailpit), create a workspace in one,
invite the other by email.

Tests: `cd backend && mvn test` (31 unit tests, no DB needed).
End-to-end (needs the stack above running): `cd frontend && npm run e2e` — 92 checks over REST + WebSocket.

Files are stored on local disk by default (`backend/data/files`). To use MinIO (S3-compatible, in docker-compose) start the backend
with `STORAGE_TYPE=minio`. Note: the MinIO adapter is written against the official SDK but was not run in the development sandbox.

## Design decisions (the interview part)

- **One `conversations` collection** for DIRECT / GROUP / CHANNEL (`type` field) instead of three models: membership,
  read state and unread logic live in one place. A DM pair is made unique by `directKey = "<lowId>:<highId>"` + a unique index.
- **Cursor pagination on `_id`, not `createdAt`.** Two messages in the same millisecond make `createdAt` cursors skip or duplicate;
  ObjectIds are unique and time-ordered. `?before=<id>` loads older pages, `?after=<id>` catches up after a reconnect.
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
`RealtimeNotifier`; in v3 it publishes to Redis pub/sub so every instance delivers to its own sockets. Also needed: sticky/upgrade-aware
load balancer (Nginx), `ulimit` for file descriptors, heartbeats (already on: 10 s), backoff+jitter on reconnect (already done).

### v2 decisions
- **Soft delete.** The row stays (replies that quote it, pagination cursors and unread math keep working); content, files, reactions and pin are wiped. Deleted messages leave search.
- **Reactions use atomic `$addToSet` / `$pull`**, restricted to a fixed 8-emoji palette (safe as Mongo field names, predictable UI). Two people reacting at the same moment never lose one.
- **One `MESSAGE_UPDATED` event** carries the full new message for edit, delete, reaction and pin, so the client has a single code path. After a reconnect the newest page is refetched so changes made while offline are not missed.
- **Reply previews are resolved server-side in one query per page** (no N+1) and show the original's snippet even after it was edited.
- **Files are never public.** Metadata + access rules live in MongoDB: an upload is private to its uploader until it is attached to a message, then readable only by that conversation's members (404 for everyone else). Avatars are readable by any signed-in user.
- **Upload hardening:** allow-list of types (no SVG/HTML), images must match their magic bytes, storage keys are server-generated UUIDs (no path traversal), non-images are always served as `application/octet-stream` + `attachment`, `nosniff` on everything. Because `<img>` cannot send an Authorization header, the UI fetches the bytes and shows a blob URL.
- **Search** is a MongoDB text index with language `none` (no English stemming; better for Hinglish). It matches whole words, not substrings, and the member filter is part of the query so other rooms never leak.
- **Idempotent sends still hold with attachments:** `claim()` of an already-attached file in the same conversation is a no-op, so a retried send returns the stored message.

## Known limits in v1/v2
- Presence, rate limiting and the STOMP broker are per-instance (in-memory) until v3.
- Access tokens (15 min) are not checked against revoked sessions on every request; revoking a device takes effect at its next refresh.
- Presence is broadcast to everyone connected; scoping it to people who share a workspace is a v3 task.
- Search results open the conversation but do not scroll to the matched message (needs an "around this id" page query).
- A file uploaded but never sent stays orphaned in storage (a cleanup job is a v3 chore).
- Search matches whole words only (no prefix/substring); a dedicated engine would be the next step.
