package com.jobtracker.tracker;

import java.time.Instant;

public record StatusChange(ApplicationStatus from, ApplicationStatus to, Instant occurredAt) {

    public String occurredOn() {
        return Dates.dayAndTime(occurredAt);
    }
}
