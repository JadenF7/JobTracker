package com.jobtracker.accounts;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Locale;

@ConfigurationProperties("jobtracker.access")
public record AccessProperties(boolean inviteOnly, List<String> allowedEmails) {

    public AccessProperties {
        allowedEmails = allowedEmails == null ? List.of() : allowedEmails.stream()
                .map(email -> email.strip().toLowerCase(Locale.ROOT))
                .filter(email -> !email.isEmpty())
                .toList();
    }

    boolean admits(String email, Boolean emailVerified) {
        if (!inviteOnly) {
            return true;
        }
        return Boolean.TRUE.equals(emailVerified)
                && email != null
                && allowedEmails.contains(email.strip().toLowerCase(Locale.ROOT));
    }
}
