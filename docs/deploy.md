# Deploying JobTracker

JobTracker runs on [Render](https://render.com) as one Docker web service and one managed Postgres database, both
described in [`render.yaml`](../render.yaml). [configuration.md](configuration.md) explains every setting; this page is
the order to do things in.

## What it costs

Prices as of December 2026. Check Render's pricing page before you start.

| Piece | Plan | Monthly |
|---|---|---|
| Web service | `0.5c-512mb` (512 MB, half a CPU) | $7 |
| Postgres | `0.1c-256mb` (256 MB, 100 connections), 5 GB disk | $6, plus about $1.50 for the disk |
| Domain | any registrar | about $1 |
| Resend | free tier | $0 |

`render.yaml` asks for a 5 GB disk. Left out, Render gives this plan 15 GB, and a disk can grow but never shrink. The
local database held 35,000 postings in 29 MB after two weeks, so 5 GB leaves plenty of room.

On Render's free Hobby workspace the database keeps 3 days of point-in-time recovery, and you can download logical
exports, which Render keeps for 7 days.

## Memory

512 MB is enough with the JVM settings in the `Dockerfile`, which cap the heap at half the container, use the serial
garbage collector and skip the optimizing compiler. A full sync of 171 companies, measured locally with Render's limits
(`--memory=512m --cpus=0.5`), peaked at about 420 MB of process memory and started in 11 seconds. With the JVM's
defaults it reached the 512 MB ceiling.

If Render's events show the service restarting with out-of-memory errors, move to `1c-2g` and drop
`-XX:TieredStopAtLevel=1` and the heap cap from `JAVA_TOOL_OPTIONS`.

## First deploy

Do these in order. Each step needs something from the one before.

1. **Pick the address.** Buy a domain and choose the app's address, such as `jobtracker.example.com`. This is
   `JOBTRACKER_BASE_URL`.

2. **Set up email in Resend.** Add a sending domain, such as `send.example.com`, and create the DNS records Resend
   lists at your registrar. Wait until Resend shows the domain as verified. Create an API key with sending access to
   that domain only. The sender is `JobTracker <alerts@send.example.com>`, which becomes `JOBTRACKER_EMAIL_FROM`.

3. **Create a production Google sign-in client.** Keep it separate from the one you use locally.
   - In Google Cloud, create a project for JobTracker and set up the OAuth consent screen as External. Testing mode is
     fine while you test, but don't count on its test-user list to keep people out: Google lets apps that ask only for
     sign-in scopes, as JobTracker does, accept any Google account. `JOBTRACKER_ALLOWED_EMAILS` is what keeps the app
     private.
   - Create an OAuth client ID of type Web application, with the authorized redirect URI
     `https://jobtracker.example.com/login/oauth2/code/google`.
   - Its client ID and secret are `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`.

4. **Create the Render blueprint.** In Render, choose New, then Blueprint, and pick this repository. Render reads
   `render.yaml`, creates the database and the web service, and asks for the values marked `sync: false`:
   - `JOBTRACKER_BASE_URL`, `JOBTRACKER_EMAIL_FROM`, `RESEND_API_KEY`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`
   - `JOBTRACKER_ALLOWED_EMAILS`: your address and your testers', separated by commas
   - `JOBTRACKER_CONTACT_EMAIL`: where feedback and privacy requests should go
   - `JOBTRACKER_HEARTBEAT_URL`: the ping URL from [Monitoring](#monitoring), or leave it empty until then

   `DATABASE_URL` comes from the database automatically. Render asks for these values only the first time. Add any new
   secret later under the service's Environment settings.

   If a value is missing or wrong, the deploy fails and the log lists every problem at once, starting with
   `JobTracker is not configured to start`.

5. **Point the domain at Render.** Under the service's Custom Domains, add `jobtracker.example.com`, then create the
   CNAME record Render shows at your registrar. Render issues the TLS certificate itself.

6. **Pass the Milestone A gate.**
   - Sign in with an address on the list. Then try one that isn't: it should land on the welcome page with "isn't on
     the tester list".
   - **Email delivery.** Resend shows the sending domain as verified. After the next step, Resend's Emails log shows
     the alert as delivered.
   - **An alert, end to end.** Save an instant alert for a broad search: every role, any level. Alerts cover only jobs
     discovered after the search was saved, and never a company's first sync, so nothing arrives at once. A sync runs
     every 15 minutes, and the email goes out within a minute of a sync that finds a matching new job. Across 171
     companies that is usually within an hour. If a few syncs pass with nothing, look at the alert's state before
     suspecting email, after allowing your IP on the database as in the restore test:

     ```sql
     SELECT status, delivery, send_after, attempts, created_at FROM notification_log ORDER BY created_at DESC LIMIT 10;
     ```

     No rows means nothing matched yet. `PENDING` rows that stay past their `send_after` point at email.
   - Open the email's job link, then its unsubscribe link in a private window, where you aren't signed in.
   - Do the restore test below and record it.

## Every deploy after that

`autoDeployTrigger: checksPass` makes Render deploy `main` only after every GitHub Actions check on the commit passes.
So the path is: merge a pull request, CI builds and tests it and checks the Docker image, then Render deploys.

Deploys don't take the site down. The old instance keeps serving until the new one answers `/readyz`, then gets about
a minute to finish. While both run, the advisory locks stop them syncing or sending email at the same time
([configuration.md](configuration.md#database-connections)).

Flyway migrates the database when the new instance starts, while the old one is still running. So a migration must
keep working for the previous release: add columns and tables, and remove old ones only in a later release.

**Rollback:** in the service's Events or Deploys list, choose an earlier deploy and roll back. This rolls back the code,
not the database, which is the other reason migrations stay backward compatible.

## Backups and the restore test

Render takes the backups. Prove once that a restore works, and repeat after any database change you're nervous about.
Comparing table counts alone proves little, because ingestion keeps changing them, so the test follows a few records
you made on purpose.

1. **Make marker records.** Signed in to production, track a job, add a note such as `restore test 2026-12-20`, move
   it to Applied, and save an alert. Note the time.
2. **Restore.** A few minutes later, in the database's Recovery page, start a point-in-time recovery to a moment after
   the markers. Render creates a new database; production is untouched. Never point the web service at the restored
   copy: it holds the same pending alerts, which would be emailed a second time.
3. **Connect.** The new database copies the allow list, which `render.yaml` leaves empty, so it accepts no outside
   connections. Add your current IP address to the restored database only, and connect with its external URL:

   ```bash
   psql "<external URL of the restored database>"
   ```

4. **Find the markers.**

   ```sql
   SELECT a.id, a.status, a.notes, a.applied_at,
          (SELECT string_agg(e.to_status, ' > ' ORDER BY e.occurred_at, e.id) FROM application_events e
            WHERE e.application_id = a.id) AS history
   FROM applications a WHERE a.notes LIKE 'restore test%';

   SELECT id, created_at FROM alert_subscriptions ORDER BY created_at DESC LIMIT 3;

   SELECT max(version::int) AS schema FROM flyway_schema_history;
   ```

   The application should show status `APPLIED`, your note, an applied date and the history `SAVED > APPLIED`. Your
   alert should be in the list, and the schema should match production's latest migration.
5. **Record and clean up.** Write the result in [restore-log.md](restore-log.md), including how long the restore
   took. Delete the restored database, since it bills like any other, and the marker application and alert in
   production.

Also download a logical export from the Recovery page now and then, and keep it somewhere other than Render. Render
keeps exports for 7 days.

## Removing a tester

Take their address off `JOBTRACKER_ALLOWED_EMAILS`, which redeploys the app, so they can't sign in again. Their saved
searches would keep emailing them, though, so delete those too. Pending alerts for deleted searches are never sent.

```sql
DELETE FROM alert_subscriptions
WHERE user_id = (SELECT id FROM users WHERE lower(email) = lower('tester@example.com'));
```

Their account and applications stay, in case you invite them back. To remove everything, delete the row from `users`
instead; the rest goes with it.

## Monitoring

Two things can go wrong quietly: the app stops, or it keeps serving while syncs stop, so jobs go stale. A dead man's
switch catches both. The app pings an outside service after every sync that synced any board, and the service emails
you when the pings stop.

1. Create a free account at [Healthchecks.io](https://healthchecks.io) and add a check named JobTracker sync.
   Set the period to 30 minutes and the grace time to 30 minutes. A sync takes 3 to 5 minutes and runs 15 minutes
   after the last one ended, so one ping arrives about every 20 minutes, and you hear about it within an hour of the
   last good sync.
2. Copy the check's ping URL, which looks like `https://hc-ping.com/<uuid>`, into `JOBTRACKER_HEARTBEAT_URL` under the
   service's Environment settings. Saving redeploys the app.
3. Within half an hour the check turns green. If it doesn't, the log has a line starting `Heartbeat ping`.

The ping carries no data about users or jobs. Treat the URL as a secret anyway: anyone who has it can mark the check
healthy. The app never writes it to the log, and tests and the local profile ignore `JOBTRACKER_HEARTBEAT_URL`, so a
local run can't keep the production check green while production is down. To try the ping locally, use a separate
check and set `JOBTRACKER_LOCAL_HEARTBEAT_URL`.

A board that comes back empty after listing jobs is held back for one run and doesn't count toward the ping. The ping
only says some boards synced. If one provider breaks while the others work, the check stays green, so look at
`sync.boards.stale` now and then. It counts boards with no clean sync in 24 hours.

In Render, also turn on email notifications for failed deploys and failed health checks, under the workspace's
Notifications settings.

To look closer, open the service's Shell in Render:

```bash
curl -s localhost:8081/actuator/health
curl -s localhost:8081/actuator/metrics/sync.boards.stale
```

[configuration.md](configuration.md#health-checks) lists every metric.

## Opening to everyone

For the public launch in Milestone C:

- Set `JOBTRACKER_INVITE_ONLY=false`. The jobs page becomes public again and anyone with a Google account can sign in.
- Publish the Google OAuth consent screen, so Google stops limiting sign-in to test users. The consent screen asks for
  the home page, privacy policy and terms links: `https://jobtracker.example.com/welcome`, `/privacy` and `/terms`.
  All three are public even while the app is invite-only.
- Read the privacy page and terms once more and make sure they still describe what the app does.
