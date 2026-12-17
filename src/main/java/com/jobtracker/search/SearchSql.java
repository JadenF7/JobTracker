package com.jobtracker.search;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The database form of {@link SearchCriteria#matches}, as a condition on {@code job_postings p}. Change both together.
 */
public final class SearchSql {

    public record Condition(String sql, Map<String, Object> params) {
    }

    private SearchSql() {
    }

    public static Condition where(SearchCriteria criteria) {
        return where(criteria, "sc_");
    }

    public static Condition where(SearchCriteria criteria, String prefix) {
        List<String> clauses = new ArrayList<>();
        Map<String, Object> params = new LinkedHashMap<>();
        clauses.add("p.active");
        clauses.add("p.role_family IN (:" + prefix + "roles)");
        params.put(prefix + "roles", criteria.rolesToShow().stream().map(Enum::name).toList());
        clauses.add("p.seniority IN (:" + prefix + "levels)");
        params.put(prefix + "levels", criteria.levelsToShow().stream().map(Enum::name).toList());
        anyContains(clauses, params, "p.title", prefix + "kw", criteria.keywords());
        anyContains(clauses, params, "coalesce(p.location, '')", prefix + "loc", criteria.locationText());
        if (criteria.remoteOnly()) {
            clauses.add("p.remote");
        }
        if (!criteria.companies().isEmpty()) {
            clauses.add("p.company_id IN (:" + prefix + "companies)");
            params.put(prefix + "companies", List.copyOf(criteria.companies()));
        }
        if (!criteria.workplaces().isEmpty()) {
            clauses.add("p.workplace_type IN (:" + prefix + "workplaces)");
            params.put(prefix + "workplaces", criteria.workplaces().stream().map(Enum::name).toList());
        }
        if (criteria.filtersByPlace()) {
            clauses.add(place(criteria, params, prefix));
        }
        return new Condition(String.join("\n  AND ", clauses), params);
    }

    private static String place(SearchCriteria criteria, Map<String, Object> params, String prefix) {
        List<String> placeTests = new ArrayList<>();
        if (!criteria.wholeCountries().isEmpty()) {
            placeTests.add("l.country_code IN (:" + prefix + "countries)");
            params.put(prefix + "countries", List.copyOf(criteria.wholeCountries()));
        }
        if (!criteria.usStates().isEmpty()) {
            placeTests.add("(l.country_code = 'US' AND l.region_code IN (:" + prefix + "states))");
            params.put(prefix + "states", List.copyOf(criteria.usStates()));
        }
        String placed = "EXISTS (SELECT 1 FROM job_posting_locations l WHERE l.job_posting_id = p.id AND ("
                + String.join(" OR ", placeTests) + ")"
                + " AND (l.region_code IS NOT NULL OR l.city IS NOT NULL"
                + " OR coalesce(p.remote_scope, '') NOT IN ('NATIONWIDE', 'WORLDWIDE')))";
        if (!criteria.includeNationwideRemote()) {
            return placed;
        }
        params.put(prefix + "searched", List.copyOf(criteria.searchedCountries()));
        return "(" + placed + "\n       OR p.remote_scope = 'WORLDWIDE'"
                + "\n       OR (p.remote_scope = 'NATIONWIDE' AND p.remote_countries && ARRAY[:" + prefix
                + "searched]::text[]))";
    }

    private static void anyContains(List<String> clauses, Map<String, Object> params, String column, String prefix,
                                    List<String> terms) {
        if (terms.isEmpty()) {
            return;
        }
        List<String> tests = new ArrayList<>();
        for (int i = 0; i < terms.size(); i++) {
            tests.add("strpos(lower(" + column + "), lower(:" + prefix + i + ")) > 0");
            params.put(prefix + i, terms.get(i));
        }
        clauses.add("(" + String.join(" OR ", tests) + ")");
    }
}
