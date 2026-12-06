package com.jobtracker.ingestion;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("jobtracker.ingestion")
public record IngestionProperties(
        @NotNull Duration pauseBetweenCompanies,
        @NotNull Duration deactivateAfterNotFound) {
}
