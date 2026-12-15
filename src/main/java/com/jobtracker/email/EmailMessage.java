package com.jobtracker.email;

import java.util.Map;

public record EmailMessage(String to, String subject, String html, String text, Map<String, String> headers,
                           String idempotencyKey) {

    public EmailMessage {
        headers = headers == null ? Map.of() : Map.copyOf(headers);
    }
}
