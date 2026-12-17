package com.jobtracker.jobs;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.search.InvalidSearchException;
import com.jobtracker.search.SearchCriteria;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

public record JobFilter(SearchCriteria criteria, Integer postedWithinDays, boolean hideTracked) {

    public static final int MAX_POSTED_WITHIN_DAYS = 365;
    public static final List<Integer> POSTED_WITHIN_PRESETS = List.of(1, 3, 7, 14, 30);

    public static final Set<RoleFamily> SHOWN_ROLES = SearchCriteria.SHOWN_ROLES;
    public static final Set<Seniority> STATED_LEVELS = SearchCriteria.STATED_LEVELS;

    public JobFilter {
        if (postedWithinDays != null && (postedWithinDays < 1 || postedWithinDays > MAX_POSTED_WITHIN_DAYS)) {
            throw new InvalidFilterException(
                    "postedWithin must be between 1 and " + MAX_POSTED_WITHIN_DAYS + " days");
        }
    }

    public JobFilter(SearchCriteria criteria, Integer postedWithinDays) {
        this(criteria, postedWithinDays, false);
    }

    public JobFilter(Set<RoleFamily> roles, Set<Seniority> levels, boolean remoteOnly, boolean includeUnstatedLevel,
                     Integer postedWithinDays) {
        this(criteria(roles, levels, remoteOnly, includeUnstatedLevel), postedWithinDays, false);
    }

    private static SearchCriteria criteria(Set<RoleFamily> roles, Set<Seniority> levels, boolean remoteOnly,
                                           boolean includeUnstatedLevel) {
        if (roles != null && roles.contains(RoleFamily.OTHER)) {
            throw new InvalidFilterException("Role OTHER is not shown");
        }
        try {
            return new SearchCriteria(roles, levels, includeUnstatedLevel, List.of(), List.of(), remoteOnly);
        } catch (InvalidSearchException e) {
            throw new InvalidFilterException(e.getMessage());
        }
    }

    public Set<RoleFamily> roles() {
        return criteria.roles();
    }

    public Set<Seniority> levels() {
        return criteria.levels();
    }

    public boolean remoteOnly() {
        return criteria.remoteOnly();
    }

    public boolean includeUnstatedLevel() {
        return criteria.includeUnstatedLevel();
    }

    public boolean isUnfiltered() {
        return criteria.isUnfiltered() && postedWithinDays == null && !hideTracked;
    }

    Instant postedSince(Instant now) {
        return postedWithinDays == null ? null : now.minus(Duration.ofDays(postedWithinDays));
    }
}
