package com.jobtracker.locations;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

@Component
class LocationBackfill {

    private static final Logger log = LoggerFactory.getLogger(LocationBackfill.class);
    private static final int BATCH_SIZE = 500;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final JobLocationStore store;

    LocationBackfill(JdbcTemplate jdbc, PlatformTransactionManager transactionManager, JobLocationStore store) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.store = store;
    }

    @EventListener(ApplicationReadyEvent.class)
    void resolveOnStartup() {
        int resolved = resolveOutdated();
        if (resolved > 0) {
            log.info("Resolved locations for {} postings from their text with resolver version {}; the next sync"
                    + " adds what each job board sends", resolved, LocationResolver.VERSION);
        }
    }

    int resolveOutdated() {
        int total = 0;
        long afterId = 0;
        while (true) {
            List<Stored> batch = jdbc.query("""
                            SELECT id, location FROM job_postings
                            WHERE location_version < ? AND id > ?
                            ORDER BY id LIMIT ?""",
                    (rs, rowNum) -> new Stored(rs.getLong("id"), rs.getString("location")),
                    LocationResolver.VERSION, afterId, BATCH_SIZE);
            if (batch.isEmpty()) {
                return total;
            }
            List<JobLocationStore.Change> changes = batch.stream()
                    .map(row -> new JobLocationStore.Change(row.id(),
                            LocationResolver.resolve(row.location(), ProviderData.none())))
                    .toList();
            Integer applied = transactions.execute(status -> store.replaceIfOutdated(changes));
            total += applied == null ? 0 : applied;
            afterId = batch.getLast().id();
        }
    }

    private record Stored(long id, String location) {
    }
}
