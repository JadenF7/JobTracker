package com.jobtracker.alerts;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.LocationCodes;
import com.jobtracker.search.InvalidSearchException;
import com.jobtracker.search.SearchCriteria;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;

public record SavedSearch(SearchCriteria criteria, AlertFrequency frequency) {

    public static final int MAX_TERMS = SearchCriteria.MAX_TERMS;
    public static final int MAX_TERM_LENGTH = SearchCriteria.MAX_TERM_LENGTH;

    public SavedSearch {
        if (criteria.roles().isEmpty()) {
            throw new InvalidSavedSearchException("Pick at least one role.");
        }
        if (criteria.levels().contains(Seniority.NOT_STATED)) {
            throw new InvalidSavedSearchException("Use \"Include jobs with no level stated\" instead of the Not stated level.");
        }
        frequency = frequency == null ? AlertFrequency.INSTANT : frequency;
    }

    public SavedSearch(Set<RoleFamily> roles, Set<Seniority> levels, boolean includeUnstatedLevel,
                       List<String> keywords, List<String> locations, boolean remoteOnly, AlertFrequency frequency) {
        this(criteria(roles, levels, includeUnstatedLevel, keywords, locations, remoteOnly), frequency);
    }

    static SearchCriteria criteria(Set<RoleFamily> roles, Set<Seniority> levels, boolean includeUnstatedLevel,
                                   List<String> keywords, List<String> locations, boolean remoteOnly) {
        if (roles != null && roles.contains(RoleFamily.OTHER)) {
            throw new InvalidSavedSearchException("Other roles are never shown, so they can't be alerted on.");
        }
        try {
            return new SearchCriteria(roles, levels, includeUnstatedLevel, keywords, locations, remoteOnly);
        } catch (InvalidSearchException e) {
            throw new InvalidSavedSearchException(e.getMessage());
        }
    }

    public SavedSearch withPlaces(List<String> countries, List<String> usStates, boolean includeNationwideRemote) {
        try {
            return new SavedSearch(criteria.withPlaces(countries, usStates, includeNationwideRemote), frequency);
        } catch (InvalidSearchException e) {
            throw new InvalidSavedSearchException(e.getMessage());
        }
    }

    public Set<RoleFamily> roles() {
        return criteria.roles();
    }

    public Set<Seniority> levels() {
        return criteria.levels();
    }

    public boolean includeUnstatedLevel() {
        return criteria.includeUnstatedLevel();
    }

    public List<String> keywords() {
        return criteria.keywords();
    }

    public List<String> locations() {
        return criteria.locationText();
    }

    public boolean remoteOnly() {
        return criteria.remoteOnly();
    }

    public SortedSet<String> countries() {
        return criteria.countries();
    }

    public SortedSet<String> usStates() {
        return criteria.usStates();
    }

    public boolean includeNationwideRemote() {
        return criteria.includeNationwideRemote();
    }

    public static List<String> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return List.of(text.split(","));
    }

    public String summary() {
        List<String> parts = new ArrayList<>();
        parts.add(labels(roles().stream().map(RoleFamily::label).toList()));
        String levelText = levels().isEmpty() ? "Any level" : labels(levels().stream().map(Seniority::label).toList());
        if (!levels().isEmpty() && includeUnstatedLevel()) {
            levelText += " or not stated";
        }
        if (levels().isEmpty() && !includeUnstatedLevel()) {
            levelText += " stated";
        }
        parts.add(levelText);
        if (!keywords().isEmpty()) {
            parts.add("Title has " + String.join(" or ", keywords()));
        }
        if (!locations().isEmpty()) {
            parts.add("In " + String.join(" or ", locations()));
        }
        if (criteria.filtersByPlace()) {
            List<String> places = new ArrayList<>(countries().stream()
                    .filter(c -> !c.equals("US") || usStates().isEmpty()).map(LocationCodes::countryName).toList());
            if (!usStates().isEmpty()) {
                places.add("the US (" + String.join(", ", usStates().stream().map(LocationCodes::usStateName)
                        .toList()) + ")");
            }
            parts.add("In " + String.join(" or ", places)
                    + (includeNationwideRemote() ? ", including remote jobs open across the country" : ""));
        }
        if (remoteOnly()) {
            parts.add("Remote only");
        }
        return String.join(" · ", parts);
    }

    private static String labels(List<String> labels) {
        return String.join(", ", labels);
    }
}
