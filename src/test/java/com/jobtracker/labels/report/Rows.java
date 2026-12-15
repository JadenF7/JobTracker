package com.jobtracker.labels.report;

import com.jobtracker.labels.Labels;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.time.Instant;

final class Rows {

    static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    private Rows() {
    }

    static PostingRow row(long id, String title, RoleFamily family, Seniority seniority) {
        return row(id, "Acme", title, family, seniority);
    }

    static PostingRow row(long id, String company, String title, RoleFamily family, Seniority seniority) {
        return new PostingRow(id, company, title, "Remote, US", true, NOW, new Labels(family, seniority), 1);
    }
}
