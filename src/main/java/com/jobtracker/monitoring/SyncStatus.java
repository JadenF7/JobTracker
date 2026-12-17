package com.jobtracker.monitoring;

import com.jobtracker.ingestion.SyncFinished;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** How fresh the job data is, read from the database so it survives restarts. */
@Component
public class SyncStatus {

    static final Duration BOARD_STALE_AFTER = Duration.ofHours(24);

    private final JdbcClient jdbc;
    private final Clock clock;
    private volatile SyncFinished lastRun;

    SyncStatus(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** When any active board last synced cleanly. */
    public Optional<Instant> lastSuccess() {
        return jdbc.sql("SELECT max(last_success_at) FROM companies WHERE active")
                .query((rs, row) -> Optional.ofNullable(rs.getTimestamp(1)).map(Timestamp::toInstant))
                .single();
    }

    public Optional<Duration> sinceLastSuccess() {
        return lastSuccess().map(at -> Duration.between(at, clock.instant()));
    }

    long activePostings() {
        return jdbc.sql("SELECT count(*) FROM job_postings WHERE active").query(Long.class).single();
    }

    /** Active boards that haven't synced cleanly for a day, or never have. */
    long staleBoards() {
        return jdbc.sql("""
                        SELECT count(*) FROM companies
                        WHERE active AND (last_success_at IS NULL OR last_success_at < ?)""")
                .params(Timestamp.from(clock.instant().minus(BOARD_STALE_AFTER)))
                .query(Long.class).single();
    }

    Optional<SyncFinished> lastRun() {
        return Optional.ofNullable(lastRun);
    }

    @EventListener
    void onSyncFinished(SyncFinished finished) {
        lastRun = finished;
    }
}
