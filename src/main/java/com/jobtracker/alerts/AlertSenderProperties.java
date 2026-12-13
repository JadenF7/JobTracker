package com.jobtracker.alerts;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("jobtracker.alerts.sender")
public record AlertSenderProperties(@NotNull Duration retryAfter, @Min(1) int maxAttempts,
                                    @NotNull Duration pauseBetweenEmails) {
}
