# PingMe

A reminder service that stores scheduled work as rows in PostgreSQL and delivers it with a
database-backed job queue — retries, exponential backoff, dead-lettering and stuck-job recovery
included.

Built as a modular monolith on Clean / Hexagonal architecture. The point of the project is the
*shape*: a framework-free domain, ports owned by the layer that uses them, and a producer/consumer
pipeline you can read end to end.

---

## Quickstart

Requires **JDK 25** and a running **PostgreSQL 16**.

```bash
docker run --name pingme-db -e POSTGRES_DB=pingme -e POSTGRES_USER=pingme \
  -e POSTGRES_PASSWORD=pingme -p 5432:5432 -d postgres:16-alpine
```

```bash
./mvnw spring-boot:run
```

Flyway creates the schema on startup. The app listens on `http://localhost:8080`.

```bash
curl -s localhost:8080/health
```

### Send yourself a reminder

```bash
curl -s -X POST localhost:8080/users -H 'Content-Type: application/json' \
  -d '{"name":"Ada","email":"ada@example.com"}'
```

```bash
curl -s -X POST localhost:8080/reminders -H 'Content-Type: application/json' \
  -d '{"userId":1,"title":"Stand up","description":"Stretch your legs","scheduledTime":"2026-01-01T09:00:00Z"}'
```

Set `scheduledTime` in the past to see delivery immediately. Within ~40s the notification is printed
to the application log:

```
═══════════════════════════════════════════
  REMINDER NOTIFICATION
  To:        ada@example.com (Ada)
  Subject:   Reminder: Stand up
  ...
═══════════════════════════════════════════
```

---

## API

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/users` | Register a user. 409 on duplicate email |
| `POST` | `/reminders` | Schedule a reminder. 404 if the user does not exist |
| `GET` | `/reminders` | List all reminders, or one user's with `?userId=1` |
| `GET` | `/reminders/{id}` | Fetch one reminder. 404 if unknown |
| `DELETE` | `/reminders/{id}` | Delete a reminder and its jobs (cascade) |
| `GET` | `/health` | Liveness probe |
| `GET` | `/hello` | Smoke-test endpoint |

Full spec: [`docs/pingme-openapi.json`](docs/pingme-openapi.json) — importable into Apidog, Postman
or Swagger UI.

Errors share one shape:

```json
{ "timestamp": "2026-01-01T09:00:00Z", "status": 404, "error": "Not Found", "message": "User not found: 7" }
```

---

## How it works

Two background loops, deliberately split so slow I/O never blocks the clock.

```
POST /reminders ──▶ reminders row (PENDING)
                          │
   scheduler (30s) ───────┤  claim due rows: FOR UPDATE SKIP LOCKED
                          ▼  PENDING → PROCESSING, insert job
                    reminder_jobs row (QUEUED)
                          │
   worker (10s) ──────────┤  claim eligible jobs, then per job:
                          ▼
                   NotificationSender.send(...)
                   ├─ ok        → job COMPLETED, reminder SENT
                   ├─ transient → job back to QUEUED with backoff
                   └─ permanent → job FAILED, reminder FAILED
```

**The queue is a table.** `reminder_jobs` plays the part of RabbitMQ or SQS, so the
producer/consumer pattern is visible without extra infrastructure. `SELECT … FOR UPDATE SKIP LOCKED`
is what makes it safe to run more than one instance: two processes never claim the same row.

**Retries.** A transient failure pushes `next_attempt_at` into the future —
`min(30s × 2^(n-1), 10m)` — and returns the job to `QUEUED`. After 3 attempts it is dead-lettered.
A `PermanentNotificationException` skips retries entirely. The channel decides which it is by
throwing `TransientNotificationException` or `PermanentNotificationException`; the worker just obeys.

**Dead letter queue.** `FAILED` job rows *are* the DLQ. They are never deleted and carry
`attempt_count` and `last_error` for inspection. There is no read API for them yet — use `psql`.

**Stuck-job recovery.** A job still `PROCESSING` 5 minutes after it was claimed is assumed abandoned
(crash, redeploy) and is requeued or dead-lettered. This is a visibility timeout, and it is why
delivery is **at-least-once**: a crash between send and commit can produce a duplicate.

**Side effects are events.** `ReminderCreatedEvent` and `ReminderSentEvent` are published inside the
transaction but delivered `AFTER_COMMIT`, so rolled-back work is never observed. The audit listener
runs synchronously; notification receipts run on a bounded `@Async` pool. These events are in-memory
only — a JVM kill loses anything still queued.

---

## Architecture

Top-level packages are **business capabilities**, not technical layers:

```
com.pingme
├── user            who owns reminders
├── reminder        the core lifecycle: create → claim → queue → deliver → retry
├── notification    how a message reaches a person
├── audit           an observer that records what happened
└── shared          the few genuinely cross-cutting pieces
```

Inside each module, dependencies point **inwards**:

```
   api ──────────▶ application ──────────▶ domain
                        ▲                    ▲
                        └── infrastructure ──┘
```

| Layer | Holds | Rule |
|---|---|---|
| `api` | Controllers, request/response DTOs | Sees `application` only — a controller cannot reach the database |
| `application` | Use cases, transaction boundaries, event publishing | Orchestrates; owns no business rules |
| `domain` | Entities, value objects, state machines, repository **ports** | Imports no framework. Unit-testable in milliseconds |
| `infrastructure` | JPA adapters, mappers, schedulers, `@ConfigurationProperties` | Implements ports the domain declares |

A module may depend on another module's published **application contract** (`UserDirectory`) or a
**domain event** — never on its infrastructure, entities or tables. The reminder module stores a bare
`userId`; it has never seen a `User` object.

Every module's `package-info.java` documents its own boundary. Start with
[`com.pingme`](src/main/java/com/pingme/package-info.java) for the module map and the reasoning
behind the dependency rule.

**What this costs:** a JPA-free domain means hand-written mappers and no Hibernate dirty checking,
so application services call `save(...)` explicitly. That is more code. The trade is deliberate —
explicit persistence at the boundary, in exchange for a domain no framework can reach into.

---

## Configuration

Every key is overridable by environment variable. Database first:

| Variable | Default |
|---|---|
| `PINGME_DB_URL` | `jdbc:postgresql://localhost:5432/pingme` |
| `PINGME_DB_USER` | `pingme` |
| `PINGME_DB_PASSWORD` | `pingme` |

Then the loops, in [`application.properties`](src/main/resources/application.properties) — each key
is annotated there with why it has the value it has:

| Property | Default | Meaning |
|---|---|---|
| `pingme.scheduler.interval` | `30s` | How often due reminders are claimed |
| `pingme.scheduler.batch-size` | `100` | Rows claimed per tick |
| `pingme.worker.interval` | `10s` | How often the queue is drained |
| `pingme.worker.batch-size` | `50` | Jobs claimed per tick |
| `pingme.worker.processing-timeout` | `5m` | Visibility timeout for stuck jobs |
| `pingme.retry.max-attempts` | `3` | Counting the first try |
| `pingme.retry.initial-backoff` | `30s` | Delay before attempt 2 |
| `pingme.retry.multiplier` | `2.0` | Growth per attempt |
| `pingme.retry.max-backoff` | `10m` | Backoff ceiling |

Bad values fail at startup, not at the first tick. Set `pingme.scheduler.enabled=false` or
`pingme.worker.enabled=false` to run the API with the background work switched off.

### Watching a failure happen

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments=--pingme.notification.console.simulate-failures=true
```

With that flag on, the console sender fails on purpose for reminder titles containing:

| Marker in the title | Behaviour |
|---|---|
| `[fail-transient]` | Fails every time — watch it retry, back off, then dead-letter |
| `[fail-permanent]` | Fails once, dead-lettered immediately, no retry |
| `[flaky]` | Fails about half the time — usually succeeds on a retry |

Keep it `false` outside local experiments.

---

## Tests

```bash
./mvnw test
```

**Docker must be running** — the integration tests start a real `postgres:16-alpine` via
Testcontainers rather than mocking the database, because the behaviour under test *is* database
behaviour: row locks, `SKIP LOCKED`, after-commit event timing.

| Test | Covers |
|---|---|
| `RetryPolicyTest` | Backoff maths. Pure unit test — no Spring, no database |
| `ReminderClaimServiceTest` | Claim semantics, batch limits, and a concurrency test proving `SKIP LOCKED` works |
| `ReminderJobRetryTest` | Retry, backoff, dead-lettering, stuck-job recovery |
| `ReminderEventsTest` | After-commit semantics: rolled-back work publishes nothing a listener sees |
| `ReminderApiIntegrationTest` | Full HTTP CRUD, plus the 404 and 409 paths |
| `PingMeApplicationTests` | Context loads; scheduler and worker are actually registered |

---

## Database

Flyway owns all DDL; Hibernate is set to `validate` and will refuse to start if entities and schema
disagree. Migrations in [`src/main/resources/db/migration`](src/main/resources/db/migration):

| Migration | Adds |
|---|---|
| `V1` | `users` |
| `V2` | `reminders` + status constraint and lookup indexes |
| `V3` | Partial index on pending reminders — the claim path |
| `V4` | `reminder_jobs`, the queue table |
| `V5` | Retry columns: `attempt_count`, `last_error`, `next_attempt_at`, `started_at` |
| `V6` | `ON DELETE CASCADE` so deleting a reminder deletes its jobs |

Each file carries its own rationale in comments, including the trade-offs rejected.

---

## Known limitations

This is a learning project, and some gaps are deliberate:

- **No authentication or authorisation.** Any caller can create or read any user's reminders.
- **No read API for dead-lettered jobs.** `FAILED` jobs and their `last_error` are visible only
  through `psql`.
- **Console delivery only.** `NotificationSender` is the port; email, SMS and push would each be a
  new adapter in `notification.infrastructure`.
- **At-least-once delivery**, not exactly-once. See stuck-job recovery above.
- **Deleting a reminder deletes its delivery history**, dead-lettered jobs included. A system
  needing a permanent audit trail would soft-delete instead.
- **Events are not durable.** Anything queued on the async executor is lost if the process dies.
