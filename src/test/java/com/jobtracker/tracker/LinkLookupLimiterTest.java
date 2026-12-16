package com.jobtracker.tracker;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class LinkLookupLimiterTest {

    private final MovableClock clock = new MovableClock(Instant.parse("2026-12-16T12:00:00Z"));
    private final LinkLookupLimiter limiter = new LinkLookupLimiter(clock);

    @Test
    void allowsTheLimitThenSaysHowLongToWait() {
        for (int i = 0; i < LinkLookupLimiter.LOOKUPS; i++) {
            assertThat(limiter.tryAcquire(1)).isEmpty();
            clock.advance(Duration.ofSeconds(10));
        }

        assertThat(limiter.tryAcquire(1)).contains(LinkLookupLimiter.WINDOW.minus(Duration.ofSeconds(200)));
    }

    @Test
    void lookupsLeaveTheWindowOverTime() {
        for (int i = 0; i < LinkLookupLimiter.LOOKUPS; i++) {
            limiter.tryAcquire(1);
        }
        clock.advance(LinkLookupLimiter.WINDOW);

        assertThat(limiter.tryAcquire(1)).isEmpty();
    }

    @Test
    void refusedLookupsDoNotCountAndUsersAreSeparate() {
        for (int i = 0; i < LinkLookupLimiter.LOOKUPS + 5; i++) {
            limiter.tryAcquire(1);
        }
        clock.advance(LinkLookupLimiter.WINDOW);

        assertThat(limiter.tryAcquire(1)).isEmpty();
        assertThat(limiter.tryAcquire(2)).isEmpty();
    }

    @Test
    void usersWhoStopLookingUpLinksAreForgotten() {
        limiter.tryAcquire(1);
        limiter.tryAcquire(2);
        assertThat(limiter.trackedUsers()).isEqualTo(2);

        clock.advance(LinkLookupLimiter.WINDOW);
        limiter.tryAcquire(3);

        assertThat(limiter.trackedUsers()).isEqualTo(1);
    }

    private static final class MovableClock extends Clock {

        private Instant now;

        private MovableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
