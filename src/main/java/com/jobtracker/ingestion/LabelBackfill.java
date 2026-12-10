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
        long afterId = 0;
        while (true) {
            long from = afterId;
            List<StoredTitle> batch = transactions.execute(status -> relabelBatch(from));
            if (batch == null || batch.isEmpty()) {
                return total;
            }
            total += batch.size();
            afterId = batch.getLast().id();
        }
    }

    private List<StoredTitle> relabelBatch(long afterId) {
        List<StoredTitle> batch = jdbc.query("""
                        SELECT id, title FROM job_postings
                        WHERE classifier_version < ? AND id > ?
                        ORDER BY id
                        LIMIT ?""",
                (rs, rowNum) -> new StoredTitle(rs.getLong("id"), rs.getString("title")),
                TitleClassifier.CLASSIFIER_VERSION, afterId, BATCH_SIZE);

        jdbc.batchUpdate("""
                        UPDATE job_postings SET role_family = ?, seniority = ?, classifier_version = ?
                        WHERE id = ?""",
                batch, batch.size(), (statement, row) -> {
                    Labels labels = classifier.classify(row.title());
                    statement.setString(1, labels.roleFamily().name());
                    statement.setString(2, labels.seniority().name());
                    statement.setInt(3, TitleClassifier.CLASSIFIER_VERSION);
                    statement.setLong(4, row.id());
                });
        return batch;
    }

    private record StoredTitle(long id, String title) {
    }
}
