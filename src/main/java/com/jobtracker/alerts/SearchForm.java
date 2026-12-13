package com.jobtracker.alerts;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.util.EnumSet;
import java.util.Set;

record SearchForm(Set<RoleFamily> roles, Set<Seniority> levels, boolean excludeUnstated, String keywords,
                  String locations, boolean remote, AlertFrequency frequency) {

    SearchForm {
        roles = roles == null ? Set.of() : roles;
        levels = levels == null ? Set.of() : levels;
        keywords = keywords == null ? "" : keywords;
        locations = locations == null ? "" : locations;
        frequency = frequency == null ? AlertFrequency.INSTANT : frequency;
    }

    static SearchForm blank() {
        return new SearchForm(EnumSet.of(RoleFamily.SOFTWARE), Set.of(), false, "", "", false, AlertFrequency.INSTANT);
    }

    static SearchForm of(SavedSearch search) {
        return new SearchForm(search.roles(), search.levels(), !search.includeUnstatedLevel(),
                String.join(", ", search.keywords()), String.join(", ", search.locations()),
                search.remoteOnly(), search.frequency());
    }

    SavedSearch toSavedSearch() {
        return new SavedSearch(roles, levels, !excludeUnstated, SavedSearch.split(keywords),
                SavedSearch.split(locations), remote, frequency);
    }
}
