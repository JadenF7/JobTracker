# Configuration

JobTracker reads its settings from environment variables. The base configuration has no localhost addresses or test
senders, and it refuses to start if a required setting is missing. Development conveniences live in the `local` profile.

## Running locally

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

The `local` profile uses `http://localhost:8080` as the base URL and Resend's test sender, and sets email delivery to
`LOG`: emails are written to the log and never sent, even if `RESEND_API_KEY` is set in your shell. Docker Compose
starts Postgres from `compose.yaml`. You still need `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`.

Never point a local run at the production database. Local runs ingest jobs, relabel postings and match alerts like
production does.

`TestJobTrackerApplication` runs the app against a Testcontainers database and turns on the `local` profile itself.

## Startup checks

Every start checks the configuration and names every problem in one error, before anything connects:

| Check | Without a profile | `prod` |
|---|---|---|
| Google client ID and secret set | Yes | Yes |
| Base URL set, http or https, only a scheme and host (a trailing `/` is fine) | Yes | Yes |
| Sender is an email address, alone or as `Name <address>` | Yes | Yes |
| Resend key set when delivery is `RESEND` (the default) | Yes | Yes |
| Base URL uses https and is not localhost | | Yes |
| Sender is not Resend's test address | | Yes |
| Delivery is not `LOG` | | Yes |
| Database URL, user and password each set | | Yes |

So a start without a profile fails when the local settings are missing, but can succeed when everything it needs is
supplied. Only `prod` adds the production rules. The checks only look at syntax: they don't contact Resend, so a
sender's domain must be verified in Resend before deploying. JobTracker doesn't support running under a path such as
`/app`.

## Production

The Docker image sets `SPRING_PROFILES_ACTIVE=prod`. Build and run it with:

```bash
docker build -t jobtracker .
```

```bash
docker run --env-file jobtracker.env -p 8080:8080 jobtracker
```

Copy `.env.example` to `jobtracker.env` and fill it in. Git and the Docker build ignore `.env` and `*.env` files, and
`.env.example` stays empty. Every variable below is required in production:

| Variable | Example | Purpose |
|---|---|---|
| `DATABASE_URL` | `postgresql://jobtracker:secret@db.example.com:5432/jobtracker` | Production database. Render sets this for you. Alternatively set the three `SPRING_DATASOURCE_*` variables below, which win if both are present |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://db.example.com:5432/jobtracker` | Production database, in JDBC form, without credentials |
| `SPRING_DATASOURCE_USERNAME` | `jobtracker` | Database user |
| `SPRING_DATASOURCE_PASSWORD` | | Database password |
| `GOOGLE_CLIENT_ID` | | Google sign-in client |
| `GOOGLE_CLIENT_SECRET` | | Google sign-in secret |
| `JOBTRACKER_BASE_URL` | `https://jobtracker.example.com` | The address users open. Used in email links. Must be https |
| `JOBTRACKER_EMAIL_FROM` | `JobTracker <alerts@example.com>` | Alert sender, on a domain verified in Resend before deploying |
| `RESEND_API_KEY` | | Sends alert emails |
| `JOBTRACKER_ALLOWED_EMAILS` | `you@gmail.com,friend@gmail.com` | Google addresses allowed to sign in while the app is invite-only |
| `JOBTRACKER_CONTACT_EMAIL` | `help@example.com` | Where feedback and privacy requests go. Shown in every page's footer and on the privacy page |

Optional:

| Variable | Default | Purpose |
|---|---|---|
| `JOBTRACKER_INVITE_ONLY` | `true` in production, `false` elsewhere | When true, only `JOBTRACKER_ALLOWED_EMAILS` can sign in and every page except the ones below needs sign-in |
| `JOBTRACKER_HEARTBEAT_URL` | none | An https ping URL, such as a Healthchecks.io check, called after each sync that synced any board. Ignored by the local profile, which uses `JOBTRACKER_LOCAL_HEARTBEAT_URL` instead. See [monitoring](deploy.md#monitoring) |
| `PORT` | `8080` | Port the app listens on in production |

## Invite-only access

While JobTracker is in private testing, production runs invite-only:

- Anonymous visitors land on `/welcome`, which explains that the app is invite-only and offers Google sign-in.
- Google sign-in succeeds only for a verified address on `JOBTRACKER_ALLOWED_EMAILS`, compared without regard to case.
  Anyone else returns to `/welcome` with an explanation, and no account is created for them.
- `/welcome`, `/privacy`, `/terms`, `/livez`, `/readyz`, `/js/**`, `/error` and the unsubscribe links stay open, so every alert email can be
  unsubscribed from without signing in.
- Removing an address takes effect at the next sign-in. Sessions live in memory, and changing an environment variable on
  Render redeploys the app, so in practice everyone signs in again.
- Removing an address doesn't stop that person's alert emails. [deploy.md](deploy.md#removing-a-tester) shows how to
  delete their saved searches too.
- Every listed entry must be a full email address, or production refuses to start. The message counts the bad entries
  without printing them.

Set `JOBTRACKER_INVITE_ONLY=false` for the public launch. Starting production invite-only with an empty list fails with a
message naming the variable.

The `prod` profile also:

- trusts `X-Forwarded-*` headers from the platform's proxy (`server.forward-headers-strategy: native`), so sign-in
  redirects use https behind a TLS-terminating proxy. If Google rejects the redirect with an http address, the proxy's
  address is outside Tomcat's internal ranges and the strategy needs adjusting for that host.
- marks the session cookie `Secure`.

## Health checks

`/livez` and `/readyz` are served on the main port, so a platform can check them without reaching the management
port. The management server stays on `127.0.0.1:8081` unless `MANAGEMENT_ADDRESS` and `MANAGEMENT_PORT` say otherwise.

The full report at `/actuator/health` on the management port adds `syncFreshness`. It is `DOWN` when no board has synced
cleanly for `jobtracker.monitoring.stale-after` (1 hour), and `UNKNOWN` before the first sync. `/readyz` ignores it on
purpose: stale job data is no reason to restart the app or stop serving it.

Metrics at `/actuator/metrics/<name>` on the management port:

| Metric | Meaning |
|---|---|
| `jobs.active` | Active job postings |
| `sync.last.success.age` | Seconds since any board last synced cleanly, or -1 if none has |
| `sync.boards.stale` | Active boards without a clean sync in 24 hours |
| `sync.last.run.failed` | Boards that failed in the last sync run |
| `alerts.pending` | Alert emails waiting to be sent |
| `alerts.sent`, `alerts.failed` | Alert emails sent, and failed by outcome |

## Database connections

Ingestion and the alert sender each hold a Postgres session-level advisory lock while they run, so two instances never
run the same job at once, for example during a rolling deploy. The lock lives on one pooled connection for the whole
job.

- Connect directly or through a session-mode pooler. A transaction-mode pooler, such as PgBouncer in transaction mode,
  hands each statement to a different server session and breaks these locks.
- Each running job uses one connection for its whole run, so the pool needs room for both jobs plus web requests.
- If releasing a lock fails, JobTracker evicts that connection from the pool so Postgres ends the session and frees the
  lock. It logs this as an error.

## Email delivery

Every alert email is a batch of alerts with a stored batch ID, and its Resend idempotency key is built from that ID.
A retry resends exactly the same batch under the same key, so Resend delivers it once. Alerts that become due during a
retry wait for the next run, about a minute later.

Resend remembers idempotency keys for 24 hours. If JobTracker is down for longer than that in the middle of a retry,
the retry can deliver a batch a second time. Delivery is at least once, not exactly once.
