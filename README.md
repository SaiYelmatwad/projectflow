# ProjectFlow

A workflow and task orchestration engine: tasks form a dependency graph (DAG), unblock automatically
as their predecessors complete, and update live in the browser.

**Stack:** Java 21, Spring Boot 4.1, Spring Security (JWT), PostgreSQL 17, Redis 7, React, TypeScript

```mermaid
flowchart LR
  B[React app] -->|REST and SSE| N[nginx]
  N --> A[Spring Boot API]
  A -->|source of truth| P[(PostgreSQL)]
  A -->|cache and pub/sub| R[(Redis)]
```

It is a modular monolith on purpose: completing a task and unblocking its successors is one local transaction.

## Quick start (Docker only)

```bash
cp .env.example .env
# fill in POSTGRES_PASSWORD and REDIS_PASSWORD (openssl rand -hex 24)
# and JWT_SECRET (openssl rand -base64 48)
docker compose --profile app up -d --build --wait
```

Open http://localhost:3000. Stop with `docker compose --profile app down` (add `-v` to delete the data).

## Development

Needs JDK 21, Maven 3.9+, Node 24 and Docker.

```bash
docker compose up -d                      # PostgreSQL and Redis only
set -a; source .env; set +a
(cd backend && mvn spring-boot:run)       # terminal 1, port 8080
(cd frontend && npm ci && npm run dev)    # terminal 2, port 5173
```

## Tests

```bash
(cd backend && mvn verify)                                        # needs Docker (Testcontainers)
(cd frontend && npm ci && npm run lint && npm test && npm run build)
```

| Area | Test |
|---|---|
| Cycle rejection, including two opposing concurrent inserts | `OrchestrationTest`, `ConcurrencyTest` |
| 401, 403 and 404 enforcement over real HTTP | `ApiSecurityTest` |
| Sequential and concurrent idempotent retries | `ApiSecurityTest`, `ConcurrencyTest` |
| Racing transitions, simultaneous predecessor completion | `ConcurrencyTest`, `OrchestrationTest` |
| Loading, error, empty, read-only and cycle-error views | `frontend/src/test` |

CI (`.github/workflows/ci.yml`) runs both suites, builds the images and smoke tests them through nginx.

## Design decisions

- **Cycles:** the service checks for a friendly `409`; a database trigger guarantees it, using a recursive
  query under a per-workflow advisory lock. Cost is `O(V+E)` per edge insert.
- **User edits:** optimistic locking with `version`. No lock is held while a person thinks.
- **Unblocking:** versions cannot catch two predecessors finishing at once, because they update different rows.
  Completions take a shared advisory lock, lock the successors in id order, then re-check them in a new
  statement under `READ COMMITTED`. Graph edits take the lock exclusively.
- **Idempotency:** the key row and the business write commit together. A duplicate waits, then replays.
- **Auth:** 15-minute access JWT without roles, held in memory; rotating refresh token in an `HttpOnly`,
  `SameSite=Strict` cookie, stored hashed. Roles are read from the database on each request.
- **Redis:** cache-aside for graph reads (30s TTL, evicted after commit) and pub/sub for fan-out.
  Events are hints; clients refetch.

## Implemented and known limitations

| Area | Implemented | Limitation |
|---|---|---|
| Task retries | A `FAILED` task can be moved back to `READY` by hand | No automatic retry, backoff, attempt limit or dead-letter queue. Tasks are tracked, not executed |
| Events | SSE, Redis fan-out, reconnect with refetch | At-most-once. No replay or outbox. A crash after commit loses the event |
| Ordering | Clients refetch and discard out-of-order responses | No ordering guarantee across concurrent publishers or instances |
| Redis outage | Reads use PostgreSQL; events reach clients of the same instance | Other instances' clients see nothing until they refetch |
| Cache | Evict after commit, 30s TTL | A slow reader can re-cache stale data for up to 30s, including just after an event. No stampede protection |
| Token revocation | Logout revokes the refresh token family; reuse is detected | Access tokens stay valid up to 15 minutes, even for disabled users. No "sign out everywhere" |
| Refresh | Single flight per browser | A lost refresh response, or two clients sharing a token, ends the session |
| Idempotency | Task creation and transitions | Keys expire after 24 hours. Other writes are not covered |
| Graph writes | Safe under concurrency | Serialized per workflow |
| Audit log | Append-only triggers | The table owner can disable them, and the app currently connects as the owner |
| API and UI | Core flows | No pagination, login rate limit, member list or removal in the UI, task edit or delete |
| Operations | Containers with non-root users | No TLS, metrics, readiness endpoint or backups. Not load tested |

## Interview Q&A

**Why database constraints and idempotency keys instead of in-memory locks?**
A `synchronized` block or `ReentrantLock` covers one JVM, so a second instance bypasses it. A lock released
inside a `@Transactional` method is also released before the commit, leaving a window. It does nothing for a
client retrying after a lost response. The database is the one thing every instance shares, and its
transaction-scoped locks last until commit. The price is extra round trips and contention on busy workflows.
Constraints alone are not enough either: unblocking needs explicit locking.

**How would you prevent a thundering herd on a cache miss?**
Today it is not prevented: an event evicts the entry and every viewer refetches at once. In order of effort:
add jitter to client refetches and TTLs; coalesce concurrent loads per instance (single flight); add a short
`SET NX` rebuild lock across instances with a bounded wait and a database fallback. The catch is freshness:
a request made after an invalidation must not join a load that started before it. Keying the cache by a
workflow revision number solves that, but updating one revision row on every completion creates a hot spot.

**Why SSE and not WebSocket?** Updates flow one way, and SSE is plain HTTP. Writes stay ordinary REST calls.

**What would you do for guaranteed delivery?** A transactional outbox relayed to Redis Streams or Kafka,
with consumers that tolerate duplicates.

**What would you change for high throughput?** Measure first. Likely candidates are contention on the
per-workflow lock, loading whole graphs, and SSE sends on the listener thread.

## GitHub push checklist

```bash
git init -b main
git add .
git update-index --chmod=+x scripts/verify-push.sh
bash scripts/verify-push.sh
git status                 # read the file list
git commit -m "ProjectFlow: DAG workflow engine"
git remote add origin git@github.com:<you>/projectflow.git
git push -u origin main
```

- [ ] `.env` is untracked, and `.env.example` has blank secrets
- [ ] No `node_modules/`, `target/` or `dist/` in the file list
- [ ] `frontend/package-lock.json` is committed
- [ ] CI is green before the project goes on a resume
- [ ] If a secret was ever committed, rotate it. Deleting the file does not remove it from history
