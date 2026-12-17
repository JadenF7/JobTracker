package com.jobtracker.search;

import com.jobtracker.locations.LocationCodes;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The choices the filter controls offer: countries and companies that have jobs today, and every US state. */
@Component
public class SearchOptions {

    public record Option(String value, String label) {
    }

    public record Choices(List<Option> countries, List<Option> usStates, List<Option> companies) {
    }

    static final Duration FRESH_FOR = Duration.ofMinutes(5);

    private record Cached(Instant at, List<Option> countries, List<Option> companies) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;
    private volatile Cached cached;

    SearchOptions(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    private Cached cached() {
        Instant now = clock.instant();
        Cached current = cached;
        if (current == null || current.at().plus(FRESH_FOR).isBefore(now)) {
            current = new Cached(now, loadCountries(), loadCompanies());
            cached = current;
        }
        return current;
    }

    /** Drops the cached lists, for tests that change the jobs and look again at once. */
    public void refresh() {
        cached = null;
    }

    /** The options, plus anything already chosen that has no jobs today, so submitting the form keeps it. */
    public Choices choicesFor(SearchFields fields) {
        List<Option> countries = new java.util.ArrayList<>(countries());
        fields.countries().stream()
                .filter(code -> countries.stream().noneMatch(o -> o.value().equals(code)))
                .forEach(code -> countries.add(new Option(code, LocationCodes.countryName(code))));
        List<Option> companies = new java.util.ArrayList<>(companies());
        Map<Long, String> names = fields.companies().isEmpty() ? Map.of() : companyNames();
        fields.companies().stream()
                .filter(id -> companies.stream().noneMatch(o -> o.value().equals(String.valueOf(id))))
                .forEach(id -> companies.add(new Option(String.valueOf(id), names.getOrDefault(id, "Company " + id))));
        return new Choices(countries, usStates(), companies);
    }

    public List<Option> countries() {
        return cached().countries();
    }

    private List<Option> loadCountries() {
        return jdbc.sql("""
                        SELECT l.country_code
                        FROM job_posting_locations l JOIN job_postings p ON p.id = l.job_posting_id
                        WHERE p.active
                        GROUP BY l.country_code
                        ORDER BY count(DISTINCT l.job_posting_id) DESC, l.country_code""")
                .query(String.class).list().stream()
                .map(code -> new Option(code, LocationCodes.countryName(code)))
                .toList();
    }

    public List<Option> usStates() {
        return LocationCodes.usStatesByName().stream()
                .map(code -> new Option(code, LocationCodes.usStateName(code)))
                .toList();
    }

    public List<Option> companies() {
        return cached().companies();
    }

    private List<Option> loadCompanies() {
        return jdbc.sql("""
                        SELECT c.id, c.name FROM companies c
                        WHERE EXISTS (SELECT 1 FROM job_postings p WHERE p.company_id = c.id AND p.active)
                        ORDER BY lower(c.name), c.id""")
                .query((rs, n) -> new Option(String.valueOf(rs.getLong("id")), rs.getString("name")))
                .list();
    }

    public Map<Long, String> companyNames() {
        Map<Long, String> names = new LinkedHashMap<>();
        jdbc.sql("SELECT id, name FROM companies ORDER BY id")
                .query(rs -> {
                    names.put(rs.getLong("id"), rs.getString("name"));
                });
        return names;
    }
}
