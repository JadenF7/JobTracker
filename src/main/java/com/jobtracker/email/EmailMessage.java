package com.jobtracker.email;

public record EmailMessage(String to, String subject, String html, String text, String idempotencyKey) {
}
