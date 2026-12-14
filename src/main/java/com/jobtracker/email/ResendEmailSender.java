package com.jobtracker.email;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.List;
import java.util.Map;

class ResendEmailSender implements EmailSender {

    private final RestClient restClient;
    private final String from;

    ResendEmailSender(RestClient restClient, String from) {
        this.restClient = restClient;
        this.from = from;
    }

    @Override
    public void send(EmailMessage message) {
        try {
            restClient.post()
                    .uri("/emails")
                    .header("Idempotency-Key", message.idempotencyKey())
                    .body(new ResendRequest(from, List.of(message.to()), message.subject(), message.html(), message.text(),
                            message.headers().isEmpty() ? null : message.headers()))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw translate(e);
        } catch (RestClientException e) {
            throw new EmailSendException("Resend rejected the email: " + e.getMessage(), e);
        }
    }

    private static RuntimeException translate(RestClientResponseException e) {
        String error = errorName(e);
        String detail = "Resend answered " + e.getStatusCode().value() + " " + error;
        if (e.getStatusCode().isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS)) {
            EmailRateLimitedException.Limit limit = switch (error) {
                case "daily_quota_exceeded" -> EmailRateLimitedException.Limit.DAILY_QUOTA;
                case "monthly_quota_exceeded" -> EmailRateLimitedException.Limit.MONTHLY_QUOTA;
                default -> EmailRateLimitedException.Limit.REQUEST_RATE;
            };
            return new EmailRateLimitedException(detail, limit, retryAfter(e), e);
        }
        if (e.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT)) {
            if ("invalid_idempotent_request".equals(error)) {
                return new EmailAlreadySentException(detail, e);
            }
            if ("concurrent_idempotent_requests".equals(error)) {
                return new EmailRateLimitedException(detail, EmailRateLimitedException.Limit.REQUEST_RATE, null, e);
            }
        }
        return new EmailSendException("Resend rejected the email: " + detail, e);
    }

    private static String errorName(RestClientResponseException e) {
        try {
            ResendError body = e.getResponseBodyAs(ResendError.class);
            return body == null || body.name() == null ? "" : body.name();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private static Duration retryAfter(RestClientResponseException e) {
        String header = e.getResponseHeaders() == null ? null : e.getResponseHeaders().getFirst("retry-after");
        if (header == null) {
            return null;
        }
        try {
            return Duration.ofSeconds(Long.parseLong(header.trim()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    record ResendError(String name) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ResendRequest(String from, List<String> to, String subject, String html, String text,
                         Map<String, String> headers) {
    }
}
