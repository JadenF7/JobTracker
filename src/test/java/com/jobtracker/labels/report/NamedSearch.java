package com.jobtracker.labels.report;

import com.jobtracker.alerts.AlertFrequency;
import com.jobtracker.alerts.SavedSearch;
import com.jobtracker.labels.Labels;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

record NamedSearch(String name, SavedSearch search) {

    static List<NamedSearch> standard() {
        Set<RoleFamily> tech = EnumSet.complementOf(EnumSet.of(RoleFamily.OTHER));
        return List.of(
                of("Standard: early career, any tech role", tech, EnumSet.of(Seniority.INTERN, Seniority.ENTRY), false),
                of("Standard: internships, any tech role", tech, EnumSet.of(Seniority.INTERN), false),
                of("Standard: entry software", EnumSet.of(RoleFamily.SOFTWARE), EnumSet.of(Seniority.ENTRY), false),
                of("Standard: entry or unstated software", EnumSet.of(RoleFamily.SOFTWARE),
                        EnumSet.of(Seniority.ENTRY), true),
                of("Standard: entry or mid, any tech role", tech, EnumSet.of(Seniority.ENTRY, Seniority.MID), false),
                of("Standard: any stated level, any tech role", tech, EnumSet.noneOf(Seniority.class), false),
                of("Standard: AI / ML, any level", EnumSet.of(RoleFamily.AI_ML), EnumSet.noneOf(Seniority.class), true),
                of("Standard: security, any level", EnumSet.of(RoleFamily.SECURITY),
                        EnumSet.noneOf(Seniority.class), true));
    }

    private static NamedSearch of(String name, Set<RoleFamily> roles, Set<Seniority> levels, boolean unstated) {
        return new NamedSearch(name,
                new SavedSearch(roles, levels, unstated, List.of(), List.of(), false, AlertFrequency.INSTANT));
    }

    boolean matches(PostingRow posting, Labels labels) {
        if (labels.roleFamily() == RoleFamily.OTHER || !search.roles().contains(labels.roleFamily())) {
            return false;
        }
        Seniority level = labels.seniority();
        boolean levelMatches = search.levels().contains(level)
                || (search.levels().isEmpty() && level != Seniority.NOT_STATED)
                || (search.includeUnstatedLevel() && level == Seniority.NOT_STATED);
        return levelMatches
                && containsAny(posting.title(), search.keywords())
                && containsAny(posting.location(), search.locations())
                && (!search.remoteOnly() || posting.remote());
    }

    private static boolean containsAny(String text, List<String> terms) {
        if (terms.isEmpty()) {
            return true;
        }
        String haystack = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return terms.stream().anyMatch(term -> haystack.contains(term.toLowerCase(Locale.ROOT)));
    }
}
