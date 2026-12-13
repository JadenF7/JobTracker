package com.jobtracker.alerts;

import com.jobtracker.ingestion.SyncFinished;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
class MatchAfterSync {

    private static final Logger log = LoggerFactory.getLogger(MatchAfterSync.class);

    private final AlertMatcher matcher;

    MatchAfterSync(AlertMatcher matcher) {
        this.matcher = matcher;
    }

    @EventListener
    void onSyncFinished(SyncFinished event) {
        try {
            matcher.match();
        } catch (RuntimeException e) {
            log.error("Alert matching failed; the same postings will be retried after the next sync", e);
        }
    }
}
