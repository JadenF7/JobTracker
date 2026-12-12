package com.jobtracker.jobs;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.time.Duration;
import java.time.Instant;

public record JobListItem(long id, String title, String companyName, String location, boolean remote,
                          String url, Instant postedAt, RoleFamily roleFamily, Seniority seniority) {

    public String postedAgo() {
        Duration age = Duration.between(postedAt, Instant.now());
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
