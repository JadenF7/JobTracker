package com.jobtracker.alerts;

import com.jobtracker.email.EmailAlreadySentException;
import com.jobtracker.email.EmailMessage;
import com.jobtracker.email.EmailRateLimitedException;
import com.jobtracker.email.EmailSender;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

@Component
public class AlertSender {

    private static final Logger log = LoggerFactory.getLogger(AlertSender.class);

    private final AlertOutbox outbox;
    private final AlertEmail emails;
    private final EmailSender sender;
    private final AlertSenderProperties properties;
    private final Clock clock;
    private final MeterRegistry meters;
    private final Counter sent;
    private final Counter retrying;
    private final Counter gaveUp;
    private Instant pausedUntil = Instant.MIN;

    AlertSender(AlertOutbox outbox, AlertEmail emails, EmailSender sender, AlertSenderProperties properties, Clock clock,
                MeterRegistry meters) {
        this.outbox = outbox;
        this.emails = emails;
        this.sender = sender;
        this.properties = properties;
        this.clock = clock;
        this.meters = meters;
        this.sent = Counter.builder("alerts.sent").description("Alert emails sent").register(meters);
        this.retrying = failed(meters, "retrying");
        this.gaveUp = failed(meters, "gave_up");
    }

    private static Counter failed(MeterRegistry meters, String outcome) {
        return Counter.builder("alerts.failed").description("Alert emails that failed to send")
                .tag("outcome", outcome).register(meters);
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
        } catch (EmailAlreadySentException e) {
            outbox.markSent(userId, due.notificationIds(), Instant.now(clock));
            sent.increment();
            log.info("Resend had already sent this email to user {} ({}); marked {} alerts sent",
                    userId, e.getMessage(), due.alerts().size());
            return true;
        } catch (EmailRateLimitedException e) {
            pausedUntil = resumeAfter(e, Instant.now(clock));
            Counter.builder("alerts.paused").description("Times sending paused for an email provider limit")
                    .tag("limit", e.limit().name()).register(meters).increment();
            log.warn("Email provider limit reached ({}); alerts stay pending and sending resumes at {}",
                    e.getMessage(), pausedUntil);
            return false;
        } catch (RuntimeException e) {
            AlertOutbox.FailedAttempt attempt = outbox.markFailedAttempt(userId, due.notificationIds(),
                    now.plus(properties.retryAfter()), properties.maxAttempts());
            (attempt.gaveUp() > 0 ? gaveUp : retrying).increment();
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
        sent.increment();
        log.info("Emailed {} alerts to user {}", due.alerts().size(), userId);
        return true;
    }

    private static Instant resumeAfter(EmailRateLimitedException e, Instant now) {
        return switch (e.limit()) {
            case DAILY_QUOTA -> LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
            case MONTHLY_QUOTA -> now.plus(e.retryAfter().orElse(Duration.ofHours(1)));
            case REQUEST_RATE -> now.plus(e.retryAfter().orElse(Duration.ZERO));
        };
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
