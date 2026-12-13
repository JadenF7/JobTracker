package com.jobtracker.email;

import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.List;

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
                    .body(new ResendRequest(from, List.of(message.to()), message.subject(), message.html(), message.text()))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS)) {
                throw new EmailRateLimitedException("Resend rate limit or quota reached: " + e.getResponseBodyAsString(),
                        retryAfter(e), e);
            }
            throw new EmailSendException("Resend rejected the email: " + e.getMessage(), e);
        } catch (RestClientException e) {
            throw new EmailSendException("Resend rejected the email: " + e.getMessage(), e);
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

    record ResendRequest(String from, List<String> to, String subject, String html, String text) {
    }
}
