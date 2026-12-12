package com.jobtracker.tracker;

import java.time.Instant;

public record ApplicationSummary(long id, String company, String title, ApplicationStatus status,
                                 Instant appliedAt, Instant createdAt) {

    public String appliedOn() {
        return Dates.day(appliedAt);
    }

    public String trackedOn() {
        return Dates.day(createdAt);
    }
}
