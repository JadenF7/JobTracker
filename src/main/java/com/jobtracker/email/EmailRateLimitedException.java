package com.jobtracker.email;

import java.time.Duration;
import java.util.Optional;

public class EmailRateLimitedException extends RuntimeException {

    public enum Limit { REQUEST_RATE, DAILY_QUOTA, MONTHLY_QUOTA }

    private final Limit limit;
    private final Duration retryAfter;

    public EmailRateLimitedException(String message, Limit limit, Duration retryAfter, Throwable cause) {
        super(message, cause);
        this.limit = limit;
        this.retryAfter = retryAfter;
    }

    public Limit limit() {
        return limit;
    }

    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }
}
