package com.jobtracker.jobs;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

public record JobFilter(Set<RoleFamily> roles, Set<Seniority> levels, boolean remoteOnly,
                        boolean includeUnstatedLevel, Integer postedWithinDays) {

    public static final int MAX_POSTED_WITHIN_DAYS = 365;

    public static final Set<RoleFamily> SHOWN_ROLES = EnumSet.complementOf(EnumSet.of(RoleFamily.OTHER));
    public static final Set<Seniority> STATED_LEVELS = EnumSet.complementOf(EnumSet.of(Seniority.NOT_STATED));

    public JobFilter {
        roles = copy(roles, RoleFamily.class);
        levels = copy(levels, Seniority.class);
        if (roles.contains(RoleFamily.OTHER)) {
            throw new InvalidFilterException("Role OTHER is not shown");
        }
        if (postedWithinDays != null && (postedWithinDays < 1 || postedWithinDays > MAX_POSTED_WITHIN_DAYS)) {
            throw new InvalidFilterException(
                    "postedWithin must be between 1 and " + MAX_POSTED_WITHIN_DAYS + " days");
        }
    }

    public boolean isUnfiltered() {
        return roles.isEmpty() && levels.isEmpty() && !remoteOnly && includeUnstatedLevel
                && postedWithinDays == null;
    }

    Instant postedSince(Instant now) {
        return postedWithinDays == null ? null : now.minus(Duration.ofDays(postedWithinDays));
    }

    Set<RoleFamily> rolesToShow() {
        return roles.isEmpty() ? SHOWN_ROLES : roles;
    }

    Set<Seniority> levelsToShow() {
        Set<Seniority> shown = EnumSet.copyOf(levels.isEmpty() ? STATED_LEVELS : levels);
        if (includeUnstatedLevel) {
            shown.add(Seniority.NOT_STATED);
        }
        return shown;
    }

    private static <E extends Enum<E>> Set<E> copy(Collection<E> values, Class<E> type) {
        return values == null || values.isEmpty() ? EnumSet.noneOf(type) : EnumSet.copyOf(values);
    }
}
