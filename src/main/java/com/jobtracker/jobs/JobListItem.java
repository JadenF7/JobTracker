package com.jobtracker.jobs;

import java.time.Duration;
import java.time.Instant;

public record JobListItem(String title, String companyName, String location, boolean remote,
                          String url, Instant firstSeenAt) {

    public String firstSeenAgo() {
        Duration age = Duration.between(firstSeenAt, Instant.now());
        if (age.toMinutes() < 1) {
            return "just now";
        }
        if (age.toHours() < 1) {
            return age.toMinutes() + " min ago";
        }
        if (age.toDays() < 1) {
            return age.toHours() + " h ago";
        }
        return age.toDays() + " d ago";
    }
}
