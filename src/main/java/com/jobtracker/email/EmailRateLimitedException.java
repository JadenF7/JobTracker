package com.jobtracker.email;

import java.time.Duration;
import java.util.Optional;

public class EmailRateLimitedException extends RuntimeException {

    private final Duration retryAfter;

    public EmailRateLimitedException(String message, Duration retryAfter, Throwable cause) {
        super(message, cause);
        this.retryAfter = retryAfter;
    }

    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }
}
