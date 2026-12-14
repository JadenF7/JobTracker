package com.jobtracker.alerts;

import com.jobtracker.labels.Seniority;

import java.time.Instant;

record DueAlert(long notificationId, long jobPostingId, String title, String company, Seniority level, String location,
                boolean remote, String url, Instant postedAt, boolean digest) {
}
