package com.jobtracker.search;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.LocationCodes;
import com.jobtracker.locations.WorkplaceType;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * What a person is looking for, shared by browsing, saved searches and evaluation. {@link #matches} is the in-memory
 * form and {@link SearchSql} the database form; SearchMatchingParityTest keeps the two in step.
 */
public record SearchCriteria(Set<RoleFamily> roles, Set<Seniority> levels, boolean includeUnstatedLevel,
                             List<String> keywords, List<String> locationText, boolean remoteOnly,
                             SortedSet<String> countries, SortedSet<String> usStates,
                             boolean includeNationwideRemote, SortedSet<Long> companies,
                             Set<WorkplaceType> workplaces) {

    public static final int MAX_TERMS = 10;
    public static final int MAX_TERM_LENGTH = 60;
    public static final int MAX_PLACES = 60;
    public static final int MAX_COMPANIES = 60;
    public static final Set<WorkplaceType> WORKPLACE_CHOICES =
            Collections.unmodifiableSet(EnumSet.of(WorkplaceType.REMOTE, WorkplaceType.HYBRID, WorkplaceType.ON_SITE));
    public static final Set<RoleFamily> SHOWN_ROLES =
            Collections.unmodifiableSet(EnumSet.complementOf(EnumSet.of(RoleFamily.OTHER)));
    public static final Set<Seniority> STATED_LEVELS =
            Collections.unmodifiableSet(EnumSet.complementOf(EnumSet.of(Seniority.NOT_STATED)));

    public SearchCriteria {
        roles = Collections.unmodifiableSet(copy(roles, RoleFamily.class));
        levels = Collections.unmodifiableSet(copy(levels, Seniority.class));
        if (roles.contains(RoleFamily.OTHER)) {
            throw new InvalidSearchException("Other roles are never shown.");
        }
        keywords = terms(keywords, "keywords");
        locationText = terms(locationText, "locations");
        countries = codes(countries, LocationCodes::isCountry, "country", "countries");
        usStates = codes(usStates, LocationCodes::isUsState, "US state", "US states");
        companies = companyIds(companies);
        workplaces = Collections.unmodifiableSet(copy(workplaces, WorkplaceType.class));
        if (!WORKPLACE_CHOICES.containsAll(workplaces)) {
            throw new InvalidSearchException("Pick remote, hybrid or on-site.");
        }
    }

    public SearchCriteria(Set<RoleFamily> roles, Set<Seniority> levels, boolean includeUnstatedLevel,
                          List<String> keywords, List<String> locationText, boolean remoteOnly) {
        this(roles, levels, includeUnstatedLevel, keywords, locationText, remoteOnly, null, null, true, null, null);
    }

    public SearchCriteria withPlaces(Collection<String> countries, Collection<String> usStates,
                                     boolean includeNationwideRemote) {
        return new SearchCriteria(roles, levels, includeUnstatedLevel, keywords, locationText, remoteOnly,
                tidied(countries), tidied(usStates), includeNationwideRemote, this.companies, this.workplaces);
    }

    public SearchCriteria withCompaniesAndWorkplaces(Collection<Long> companies, Collection<WorkplaceType> workplaces) {
        return new SearchCriteria(roles, levels, includeUnstatedLevel, keywords, locationText, remoteOnly, countries,
                usStates, includeNationwideRemote, companies == null ? null : new TreeSet<>(companies.stream()
                .filter(java.util.Objects::nonNull).toList()),
                workplaces == null ? null : workplaces.stream().filter(java.util.Objects::nonNull)
                        .collect(Collectors.toCollection(() -> EnumSet.noneOf(WorkplaceType.class))));
    }

    public Set<RoleFamily> rolesToShow() {
        return roles.isEmpty() ? SHOWN_ROLES : roles;
    }

    public Set<Seniority> levelsToShow() {
        Set<Seniority> shown = EnumSet.copyOf(levels.isEmpty() ? STATED_LEVELS : levels);
        if (includeUnstatedLevel) {
            shown.add(Seniority.NOT_STATED);
        }
        return shown;
    }

    public boolean filtersByPlace() {
        return !countries.isEmpty() || !usStates.isEmpty();
    }

    /** Countries where any place counts: a US state choice narrows the US to those states. */
    Set<String> wholeCountries() {
        Set<String> whole = new TreeSet<>(countries);
        if (!usStates.isEmpty()) {
            whole.remove("US");
        }
        return whole;
    }

    /** Every country the search covers, for nationwide remote jobs. */
    Set<String> searchedCountries() {
        Set<String> searched = new TreeSet<>(countries);
        if (!usStates.isEmpty()) {
            searched.add("US");
        }
        return searched;
    }

    public boolean isUnfiltered() {
        return roles.isEmpty() && levels.isEmpty() && includeUnstatedLevel && keywords.isEmpty()
                && locationText.isEmpty() && !remoteOnly && !filtersByPlace() && companies.isEmpty()
                && workplaces.isEmpty();
    }

    public boolean matches(SearchCandidate posting) {
        return rolesToShow().contains(posting.roleFamily())
                && levelsToShow().contains(posting.seniority())
                && containsAny(posting.title(), keywords)
                && containsAny(posting.location(), locationText)
                && (!remoteOnly || posting.remote())
                && (companies.isEmpty() || companies.contains(posting.companyId()))
                && (workplaces.isEmpty() || workplaces.contains(posting.workplaceType()))
                && matchesPlace(posting);
    }

    private boolean matchesPlace(SearchCandidate posting) {
        if (!filtersByPlace()) {
            return true;
        }
        Set<String> whole = wholeCountries();
        boolean placed = posting.places().stream()
                .filter(place -> place.specific() || !posting.openAcrossCountry())
                .anyMatch(place -> whole.contains(place.countryCode())
                        || ("US".equals(place.countryCode()) && place.regionCode() != null
                        && usStates.contains(place.regionCode())));
        if (placed || !includeNationwideRemote) {
            return placed;
        }
        if ("WORLDWIDE".equals(posting.remoteScope())) {
            return true;
        }
        Set<String> searched = searchedCountries();
        return "NATIONWIDE".equals(posting.remoteScope())
                && posting.remoteCountries().stream().anyMatch(searched::contains);
    }

    private static boolean containsAny(String text, List<String> terms) {
        if (terms.isEmpty()) {
            return true;
        }
        String haystack = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return terms.stream().anyMatch(term -> haystack.contains(term.toLowerCase(Locale.ROOT)));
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
                throw new InvalidSearchException(
                        "Each of the " + what + " can be at most " + MAX_TERM_LENGTH + " characters.");
            }
            unique.putIfAbsent(cleaned.toLowerCase(Locale.ROOT), cleaned);
        }
        if (unique.size() > MAX_TERMS) {
            throw new InvalidSearchException("Use at most " + MAX_TERMS + " " + what + ".");
        }
        return List.copyOf(unique.values());
    }

    private static SortedSet<String> tidied(Collection<String> raw) {
        SortedSet<String> codes = new TreeSet<>();
        if (raw != null) {
            raw.stream().filter(code -> code != null && !code.isBlank())
                    .map(code -> code.strip().toUpperCase(Locale.ROOT)).forEach(codes::add);
        }
        return codes;
    }

    private static SortedSet<String> codes(Collection<String> raw, java.util.function.Predicate<String> valid,
                                           String what, String plural) {
        SortedSet<String> codes = new TreeSet<>();
        if (raw == null) {
            return Collections.unmodifiableSortedSet(codes);
        }
        for (String code : raw) {
            if (code == null || code.isBlank()) {
                continue;
            }
            String upper = code.strip().toUpperCase(Locale.ROOT);
            if (!valid.test(upper)) {
                throw new InvalidSearchException("Unknown " + what + " code.");
            }
            codes.add(upper);
        }
        if (codes.size() > MAX_PLACES) {
            throw new InvalidSearchException("Pick at most " + MAX_PLACES + " " + plural + ".");
        }
        return Collections.unmodifiableSortedSet(codes);
    }

    private static SortedSet<Long> companyIds(Collection<Long> raw) {
        SortedSet<Long> ids = new TreeSet<>();
        if (raw != null) {
            for (Long id : raw) {
                if (id == null) {
                    continue;
                }
                if (id <= 0) {
                    throw new InvalidSearchException("Unknown company.");
                }
                ids.add(id);
            }
        }
        if (ids.size() > MAX_COMPANIES) {
            throw new InvalidSearchException("Pick at most " + MAX_COMPANIES + " companies.");
        }
        return Collections.unmodifiableSortedSet(ids);
    }

    private static <E extends Enum<E>> Set<E> copy(Collection<E> values, Class<E> type) {
        return values == null || values.isEmpty()
                ? EnumSet.noneOf(type)
                : values.stream().collect(Collectors.toCollection(() -> EnumSet.noneOf(type)));
    }
}
