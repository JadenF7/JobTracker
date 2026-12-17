package com.jobtracker.monitoring;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MonitoringProperties.class)
class MonitoringConfig {

    @Bean
    MeterBinder freshnessMetrics(SyncStatus status) {
        return meters -> {
            Gauge.builder("jobs.active", status::activePostings)
                    .description("Active job postings").register(meters);
            Gauge.builder("sync.last.success.age", () -> status.sinceLastSuccess().map(Duration::toSeconds).orElse(-1L))
                    .description("Seconds since any board last synced cleanly, or -1 if none has")
                    .baseUnit("seconds").register(meters);
            Gauge.builder("sync.boards.stale", status::staleBoards)
                    .description("Active boards without a clean sync in 24 hours").register(meters);
            Gauge.builder("sync.last.run.failed", () -> status.lastRun().map(run -> run.companiesFailed()).orElse(0))
                    .description("Boards that failed in the last sync run").register(meters);
        };
    }

    /** Part of the full health report on the management port only; /readyz ignores it, so stale data never restarts the app. */
    @Bean
    HealthIndicator syncFreshness(SyncStatus status, MonitoringProperties properties) {
        return () -> status.sinceLastSuccess()
                .map(age -> (age.compareTo(properties.staleAfter()) <= 0 ? Health.up() : Health.down())
                        .withDetail("lastSuccessMinutesAgo", age.toMinutes())
                        .withDetail("staleAfterMinutes", properties.staleAfter().toMinutes())
                        .build())
                .orElseGet(() -> Health.unknown().withDetail("reason", "No board has synced yet").build());
    }
}
