package com.jobtracker.ingestion;

import com.jobtracker.common.ExclusiveJobs;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "jobtracker.ingestion.enabled", havingValue = "true", matchIfMissing = true)
class IngestionScheduler {

    private final IngestionService ingestionService;
    private final ExclusiveJobs exclusive;

    IngestionScheduler(IngestionService ingestionService, ExclusiveJobs exclusive) {
        this.ingestionService = ingestionService;
        this.exclusive = exclusive;
    }

    @Scheduled(initialDelayString = "${jobtracker.ingestion.initial-delay}",
            fixedDelayString = "${jobtracker.ingestion.interval}")
    void run() {
        exclusive.runAlone("ingestion", ingestionService::syncAll);
    }
}
