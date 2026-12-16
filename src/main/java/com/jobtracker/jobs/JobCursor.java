package com.jobtracker.jobs;

import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record JobCursor(Instant sortedAt, long id) {

    private static final Pattern TOKEN = Pattern.compile("(\\d{1,19})_(\\d{1,19})");
    private static final long MICROS_PER_SECOND = 1_000_000;

    static JobCursor after(JobListItem item) {
        return new JobCursor(item.postedAt(), item.id());
    }

    static JobCursor parse(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        Matcher matcher = TOKEN.matcher(token);
        if (!matcher.matches()) {
            throw new InvalidFilterException("This page link is not valid");
        }
        try {
            long micros = Long.parseLong(matcher.group(1));
            long id = Long.parseLong(matcher.group(2));
            if (id <= 0) {
                throw new InvalidFilterException("This page link is not valid");
            }
            Instant sortedAt = Instant.ofEpochSecond(micros / MICROS_PER_SECOND, (micros % MICROS_PER_SECOND) * 1_000);
            return new JobCursor(sortedAt, id);
        } catch (NumberFormatException e) {
            throw new InvalidFilterException("This page link is not valid");
        }
    }

    public String token() {
        long micros = Math.addExact(Math.multiplyExact(sortedAt.getEpochSecond(), MICROS_PER_SECOND),
                sortedAt.getNano() / 1_000);
        return micros + "_" + id;
    }
}
