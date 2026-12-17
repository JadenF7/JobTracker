package com.jobtracker.monitoring;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @param staleAfter   how long without a clean sync before the health check reports the job data as stale
 * @param heartbeatUrl an outside monitor pinged after each sync that synced any board, such as a Healthchecks.io
 *                     check; it emails you when the pings stop, which also covers the whole app being down
 */
@ConfigurationProperties("jobtracker.monitoring")
record MonitoringProperties(Duration staleAfter, String heartbeatUrl) {

    MonitoringProperties {
        staleAfter = staleAfter == null ? Duration.ofHours(1) : staleAfter;
        if (!staleAfter.isPositive()) {
            throw new IllegalArgumentException("jobtracker.monitoring.stale-after must be longer than zero");
        }
        heartbeatUrl = heartbeatUrl == null || heartbeatUrl.isBlank() ? null : heartbeatUrl.strip();
    }
}
