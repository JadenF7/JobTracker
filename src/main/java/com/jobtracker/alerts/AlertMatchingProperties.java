package com.jobtracker.alerts;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;

@Validated
@ConfigurationProperties("jobtracker.alerts.matching")
public record AlertMatchingProperties(@Min(0) int instantEmailsPerDay, @NotNull LocalTime digestTimeUtc) {

    Instant startOfDay(Instant now) {
        return LocalDate.ofInstant(now, ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    Instant nextDigest(Instant now) {
        Instant today = LocalDate.ofInstant(now, ZoneOffset.UTC).atTime(digestTimeUtc).toInstant(ZoneOffset.UTC);
        return now.isBefore(today) ? today : today.plusSeconds(86_400);
    }
}
