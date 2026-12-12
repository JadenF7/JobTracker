package com.jobtracker.tracker;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

final class Dates {

    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DAY_AND_TIME =
            DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm a").withZone(ZoneId.systemDefault());

    private Dates() {
    }

    static String day(Instant instant) {
        return instant == null ? null : DAY.format(instant);
    }

    static String dayAndTime(Instant instant) {
        return instant == null ? null : DAY_AND_TIME.format(instant);
    }
}
