package com.jobtracker.tracker;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One user's applications narrowed by a search and a status, with counts taken before narrowing by status. */
record ApplicationList(List<ApplicationSummary> shown, int total, int matchingSearch,
                       Map<ApplicationStatus, Integer> counts) {

    static ApplicationList of(List<ApplicationSummary> all, String search, ApplicationStatus status) {
        String[] words = words(search);
        List<ApplicationSummary> searched = all.stream().filter(app -> matches(app, words)).toList();
        Map<ApplicationStatus, Integer> counts = new EnumMap<>(ApplicationStatus.class);
        for (ApplicationStatus each : ApplicationStatus.values()) {
            counts.put(each, 0);
        }
        searched.forEach(app -> counts.merge(app.status(), 1, Integer::sum));
        List<ApplicationSummary> shown = status == null
                ? searched
                : searched.stream().filter(app -> app.status() == status).toList();
        return new ApplicationList(shown, all.size(), searched.size(), counts);
    }

    private static String[] words(String search) {
        if (search == null || search.isBlank()) {
            return new String[0];
        }
        return search.strip().toLowerCase(Locale.ROOT).split("\\s+");
    }

    private static boolean matches(ApplicationSummary app, String[] words) {
        String text = (app.company() + " " + app.title()).toLowerCase(Locale.ROOT);
        return Arrays.stream(words).allMatch(text::contains);
    }
}
