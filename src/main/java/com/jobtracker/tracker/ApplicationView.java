package com.jobtracker.tracker;

import java.time.Instant;

public record ApplicationView(long id, Long jobPostingId, String url, String company, String title,
                              ApplicationStatus status, Instant appliedAt, String notes, Instant createdAt) {
}
