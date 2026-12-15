package com.jobtracker.labels.report;

import com.jobtracker.labels.Labels;

import java.time.Instant;

record PostingRow(long id, String company, String title, String location, boolean remote, Instant firstSeenAt,
                  Labels stored, int classifierVersion) {
}
