package com.jobtracker.ingestion;

import com.jobtracker.labels.Labels;
import com.jobtracker.labels.TitleClassifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Arrays;
import java.util.List;

@Component
class LabelBackfill {

    private static final Logger log = LoggerFactory.getLogger(LabelBackfill.class);
    private static final int BATCH_SIZE = 500;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final TitleClassifier classifier;

    LabelBackfill(JdbcTemplate jdbc, PlatformTransactionManager transactionManager, TitleClassifier classifier) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.classifier = classifier;
    }

    @EventListener(ApplicationReadyEvent.class)
    void relabelOnStartup() {
        int relabelled = relabelOutdated();
        if (relabelled > 0) {
            log.info("Relabelled {} postings with classifier version {}", relabelled, TitleClassifier.CLASSIFIER_VERSION);
        }
    }

    int relabelOutdated() {
        int total = 0;
        int skipped = 0;
        long afterId = 0;
        while (true) {
            List<StoredTitle> batch = outdatedAfter(afterId);
            if (batch.isEmpty()) {
                break;
            }
            Integer updated = transactions.execute(status -> relabel(batch));
            int count = updated == null ? 0 : updated;
            total += count;
            skipped += batch.size() - count;
            afterId = batch.getLast().id();
        }
        if (skipped > 0) {
            log.debug("Skipped {} postings that changed during the label backfill", skipped);
            if (outdatedRowsRemain()) {
                log.warn("Some postings remain below classifier version {} after the label backfill",
                        TitleClassifier.CLASSIFIER_VERSION);
            }
        }
        return total;
    }

    boolean outdatedRowsRemain() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM job_postings WHERE classifier_version < ?)",
                Boolean.class, TitleClassifier.CLASSIFIER_VERSION));
    }

    List<StoredTitle> outdatedAfter(long afterId) {
        return jdbc.query("""
                        SELECT id, title FROM job_postings
                        WHERE classifier_version < ? AND id > ?
                        ORDER BY id
                        LIMIT ?""",
                (rs, rowNum) -> new StoredTitle(rs.getLong("id"), rs.getString("title")),
                TitleClassifier.CLASSIFIER_VERSION, afterId, BATCH_SIZE);
    }

    int relabel(List<StoredTitle> batch) {
        int[][] counts = jdbc.batchUpdate("""
                        UPDATE job_postings SET role_family = ?, seniority = ?, classifier_version = ?
                        WHERE id = ? AND title = ? AND classifier_version < ?""",
                batch, batch.size(), (statement, row) -> {
                    Labels labels = classifier.classify(row.title());
                    statement.setString(1, labels.roleFamily().name());
                    statement.setString(2, labels.seniority().name());
                    statement.setInt(3, TitleClassifier.CLASSIFIER_VERSION);
                    statement.setLong(4, row.id());
                    statement.setString(5, row.title());
                    statement.setInt(6, TitleClassifier.CLASSIFIER_VERSION);
                });
        return Arrays.stream(counts).flatMapToInt(Arrays::stream).sum();
    }

    record StoredTitle(long id, String title) {
    }
}
