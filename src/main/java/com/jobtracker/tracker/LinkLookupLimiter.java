package com.jobtracker.tracker;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

@Component
class LinkLookupLimiter {

    static final int LOOKUPS = 20;
    static final Duration WINDOW = Duration.ofMinutes(10);

    private final Clock clock;
    private final Map<Long, Deque<Instant>> recent = new ConcurrentHashMap<>();
    private volatile Instant lastSweep = Instant.MIN;

    LinkLookupLimiter(Clock clock) {
        this.clock = clock;
    }

    Optional<Duration> tryAcquire(long userId) {
        Instant now = clock.instant();
        sweepIfDue(now);
        Duration[] wait = new Duration[1];
        recent.compute(userId, (id, lookups) -> {
            Deque<Instant> kept = lookups == null ? new ArrayDeque<>() : lookups;
            dropExpired(kept, now);
            if (kept.size() >= LOOKUPS) {
                wait[0] = Duration.between(now, kept.peekFirst().plus(WINDOW));
            } else {
                kept.addLast(now);
            }
            return kept;
        });
        return Optional.ofNullable(wait[0]);
    }

    private void sweepIfDue(Instant now) {
        if (now.isBefore(lastSweep.plus(WINDOW))) {
            return;
        }
        lastSweep = now;
        for (Long userId : recent.keySet()) {
            recent.computeIfPresent(userId, (id, lookups) -> {
                dropExpired(lookups, now);
                return lookups.isEmpty() ? null : lookups;
            });
        }
    }

    private static void dropExpired(Deque<Instant> lookups, Instant now) {
        while (!lookups.isEmpty() && !lookups.peekFirst().isAfter(now.minus(WINDOW))) {
            lookups.pollFirst();
        }
    }

    int trackedUsers() {
        return recent.size();
    }

    void clear() {
        recent.clear();
    }
}
