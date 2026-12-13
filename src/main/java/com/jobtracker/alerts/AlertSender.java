package com.jobtracker.alerts;

import com.jobtracker.email.EmailMessage;
import com.jobtracker.email.EmailRateLimitedException;
import com.jobtracker.email.EmailSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Component
public class AlertSender {

    private static final Logger log = LoggerFactory.getLogger(AlertSender.class);

    private final AlertOutbox outbox;
    private final AlertEmail emails;
    private final EmailSender sender;
    private final AlertSenderProperties properties;
    private final Clock clock;
    private Instant pausedUntil = Instant.MIN;

    AlertSender(AlertOutbox outbox, AlertEmail emails, EmailSender sender, AlertSenderProperties properties, Clock clock) {
        this.outbox = outbox;
        this.emails = emails;
        this.sender = sender;
        this.properties = properties;
        this.clock = clock;
    }

    public void sendDue() {
        Instant now = Instant.now(clock);
        if (now.isBefore(pausedUntil)) {
            return;
        }

        boolean first = true;
        for (long userId : outbox.usersWithDueAlerts(now)) {
            if (!first && !pause()) {
                return;
            }
            first = false;
            try {
                if (!sendTo(userId, now)) {
                    return;
                }
            } catch (RuntimeException e) {
                log.error("Sending alerts to user {} failed; their rows stay pending", userId, e);
            }
        }
    }

    private boolean sendTo(long userId, Instant now) {
        DueAlerts due = outbox.load(userId, now);
        if (due.alerts().isEmpty()) {
            return true;
        }

        EmailMessage message = emails.render(due);
        try {
            sender.send(message);
        } catch (EmailRateLimitedException e) {
            e.retryAfter().ifPresent(wait -> pausedUntil = Instant.now(clock).plus(wait));
            log.warn("Email provider is rate limiting; stopping this run with alerts still pending{}: {}",
                    e.retryAfter().map(wait -> " for " + wait).orElse(""), e.getMessage());
            return false;
        } catch (RuntimeException e) {
            AlertOutbox.FailedAttempt attempt = outbox.markFailedAttempt(userId, due.notificationIds(),
                    now.plus(properties.retryAfter()), properties.maxAttempts());
            if (attempt.gaveUp() > 0) {
                log.warn("Gave up emailing {} alerts to user {} after {} attempts: {}",
                        attempt.gaveUp(), userId, properties.maxAttempts(), e.getMessage());
            }
            if (attempt.willRetry() > 0) {
                log.warn("Emailing {} alerts to user {} failed; retrying in {}: {}",
                        attempt.willRetry(), userId, properties.retryAfter(), e.getMessage());
            }
            return true;
        }

        outbox.markSent(userId, due.notificationIds(), Instant.now(clock));
        log.info("Emailed {} alerts to user {}", due.alerts().size(), userId);
        return true;
    }

    private boolean pause() {
        Duration pause = properties.pauseBetweenEmails();
        if (pause.isZero()) {
            return true;
        }
        try {
            Thread.sleep(pause);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
