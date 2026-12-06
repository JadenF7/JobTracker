package com.jobtracker.ingestion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "jobtracker.ingestion.enabled", havingValue = "true", matchIfMissing = true)
class IngestionScheduler {

    private final IngestionService ingestionService;

    IngestionScheduler(IngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @Scheduled(initialDelayString = "${jobtracker.ingestion.initial-delay}",
            fixedDelayString = "${jobtracker.ingestion.interval}")
    void run() {
        ingestionService.syncAll();
    }
}
