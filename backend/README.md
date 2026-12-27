# ProjectFlow backend

Java 21, Spring Boot 4.1, PostgreSQL, Redis. Needs JDK 21, Maven 3.9+ and Docker.

## Run

```bash
# from the repository root, after filling in .env
docker compose up -d
set -a; source .env; set +a      # Spring does not read .env by itself
cd backend
mvn spring-boot:run              # http://localhost:8080, Flyway runs on startup
mvn test                         # Testcontainers, needs Docker
```

Use hex passwords (`openssl rand -hex 24`) so that `source` needs no quoting.
If you loaded `V1__init.sql` by hand, run `docker compose down -v` first.

## API

| Method and path | Minimum role |
|---|---|
| `POST /api/auth/{register,login,refresh,logout}` | public |
| `GET, POST /api/workspaces` | signed in |
| `PUT /api/workspaces/{id}/members`, `DELETE .../members/{userId}` | ADMIN (ownership changes: OWNER) |
| `GET /api/workspaces/{id}/audit` | ADMIN |
| `GET /api/workspaces/{id}/workflows` | VIEWER |
| `POST /api/workspaces/{id}/workflows` | MEMBER |
| `GET /api/workflows/{id}`, `/ready`, `/history`, `/events` (SSE) | VIEWER |
| `POST /api/workflows/{id}/status` | ADMIN |
| `POST, DELETE /api/workflows/{id}/edges` | MEMBER |
| `POST /api/workflows/{id}/tasks` (Idempotency-Key) | MEMBER |
| `POST /api/tasks/{id}/transitions` (Idempotency-Key) | MEMBER (assigned tasks: assignee or ADMIN) |

Updates send the `version` last read; a stale one returns `409`.

## Try it

```bash
TOKEN=$(curl -s localhost:8080/api/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"a@example.com","password":"a-long-password","displayName":"Ada"}' | jq -r .accessToken)

curl -s localhost:8080/api/workspaces -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"name":"Demo"}'
```

## Task states

`BLOCKED` and `READY` are set by the engine. Users move `READY -> IN_PROGRESS -> COMPLETED | FAILED`,
release back to `READY`, retry a `FAILED` task, or cancel. Tasks move only while the workflow is `ACTIVE`.
A cancelled predecessor keeps its successors blocked until the edge is removed.

## Known limits

- No rate limiting on login.
- Two simultaneous refreshes with one token count as reuse and end the session.
- Events can be lost if Redis or the process fails; clients should refetch on reconnect.
- `/events` needs the `Authorization` header, so browsers must use a fetch-based SSE client, not `EventSource`.
- List endpoints are not paginated; history returns the latest 200 entries.
