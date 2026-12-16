package com.jobtracker.jobs;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class JobCursorTest {

    @Test
    void aTokenRoundTripsToTheMicrosecondPostgresStores() {
        JobCursor cursor = new JobCursor(Instant.parse("2026-12-01T12:00:00.123456Z"), 42);

        assertThat(cursor.token()).isEqualTo("1796126400123456_42");
        assertThat(JobCursor.parse(cursor.token())).isEqualTo(cursor);
    }

    @Test
    void noTokenMeansTheFirstPage() {
        assertThat(JobCursor.parse(null)).isNull();
        assertThat(JobCursor.parse("")).isNull();
    }
}
