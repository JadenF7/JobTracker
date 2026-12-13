package com.jobtracker.alerts;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public record SavedSearch(Set<RoleFamily> roles, Set<Seniority> levels, boolean includeUnstatedLevel,
                          List<String> keywords, List<String> locations, boolean remoteOnly,
                          AlertFrequency frequency) {

    public static final int MAX_TERMS = 10;
    public static final int MAX_TERM_LENGTH = 60;

    public SavedSearch {
        roles = copy(roles, RoleFamily.class);
        levels = copy(levels, Seniority.class);
        if (roles.isEmpty()) {
            throw new InvalidSavedSearchException("Pick at least one role.");
        }
        if (roles.contains(RoleFamily.OTHER)) {
            throw new InvalidSavedSearchException("Other roles are never shown, so they can't be alerted on.");
        }
        if (levels.contains(Seniority.NOT_STATED)) {
            throw new InvalidSavedSearchException("Use \"Include jobs with no level stated\" instead of the Not stated level.");
        }
        keywords = terms(keywords, "keywords");
        locations = terms(locations, "locations");
        frequency = frequency == null ? AlertFrequency.INSTANT : frequency;
    }

    public static List<String> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return List.of(text.split(","));
    }

    public String summary() {
        List<String> parts = new ArrayList<>();
        parts.add(labels(roles.stream().map(RoleFamily::label).toList()));
        String levelText = levels.isEmpty() ? "Any level" : labels(levels.stream().map(Seniority::label).toList());
        if (!levels.isEmpty() && includeUnstatedLevel) {
            levelText += " or not stated";
        }
        if (levels.isEmpty() && !includeUnstatedLevel) {
            levelText += " stated";
        }
        parts.add(levelText);
        if (!keywords.isEmpty()) {
            parts.add("Title has " + String.join(" or ", keywords));
        }
        if (!locations.isEmpty()) {
            parts.add("In " + String.join(" or ", locations));
        }
        if (remoteOnly) {
            parts.add("Remote only");
        }
        return String.join(" · ", parts);
    }

    private static String labels(List<String> labels) {
        return String.join(", ", labels);
    }

    private static List<String> terms(Collection<String> raw, String what) {
        if (raw == null) {
            return List.of();
        }
        Map<String, String> unique = new LinkedHashMap<>();
        for (String term : raw) {
            if (term == null) {
                continue;
            }
            String cleaned = term.strip().replaceAll("\\s+", " ");
            if (cleaned.isEmpty()) {
                continue;
            }
            if (cleaned.length() > MAX_TERM_LENGTH) {
                throw new InvalidSavedSearchException(
                        "Each of the " + what + " can be at most " + MAX_TERM_LENGTH + " characters.");
            }
            unique.putIfAbsent(cleaned.toLowerCase(), cleaned);
        }
        if (unique.size() > MAX_TERMS) {
            throw new InvalidSavedSearchException("Use at most " + MAX_TERMS + " " + what + ".");
        }
        return List.copyOf(unique.values());
    }

    private static <E extends Enum<E>> Set<E> copy(Collection<E> values, Class<E> type) {
        return values == null || values.isEmpty()
                ? EnumSet.noneOf(type)
                : values.stream().collect(Collectors.toCollection(() -> EnumSet.noneOf(type)));
    }
}
