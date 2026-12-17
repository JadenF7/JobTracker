package com.jobtracker.monitoring;

import com.jobtracker.ingestion.SyncFinished;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Pings an outside monitor after each useful sync. When the pings stop, the monitor emails you. */
@Component
class SyncHeartbeat {

    private static final Logger log = LoggerFactory.getLogger(SyncHeartbeat.class);
    static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final URI url;
    private final HttpClient http;

    SyncHeartbeat(MonitoringProperties properties) {
        this.url = properties.heartbeatUrl() == null ? null : URI.create(properties.heartbeatUrl());
        this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
        if (url == null) {
            log.info("No JOBTRACKER_HEARTBEAT_URL set, so nothing outside the app will notice if syncs stop");
        }
    }

    @EventListener
    void onSyncFinished(SyncFinished finished) {
        if (url == null || finished.companiesSynced() == 0) {
            return;
        }
        try {
            HttpResponse<Void> response = http.send(HttpRequest.newBuilder(url).timeout(TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() >= 300) {
                log.warn("Heartbeat ping returned HTTP {}", response.statusCode());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Heartbeat ping failed: {}", e.getClass().getSimpleName());
        }
    }
}
