package com.jobtracker.alerts;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({AlertSenderProperties.class, AlertMatchingProperties.class})
class AlertsConfig {

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    MeterBinder pendingAlerts(AlertOutbox outbox, Clock clock) {
        return meters -> Gauge.builder("alerts.pending", () -> outbox.countDue(clock.instant()))
                .description("Alert rows due now that have not been sent yet")
                .register(meters);
    }
}
