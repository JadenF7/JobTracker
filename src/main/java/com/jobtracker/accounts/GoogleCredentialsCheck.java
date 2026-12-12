package com.jobtracker.accounts;

import java.util.List;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
class GoogleCredentialsCheck {

    static final List<String> REQUIRED = List.of("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET");

    GoogleCredentialsCheck(Environment environment) {
        List<String> missing = REQUIRED.stream()
                .filter(name -> !StringUtils.hasText(environment.getProperty(name)))
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Google sign-in is not configured. Set " + String.join(" and ", missing) + " before starting JobTracker.");
        }
    }
}
