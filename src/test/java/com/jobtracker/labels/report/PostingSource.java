package com.jobtracker.labels.report;

import com.jobtracker.alerts.AlertFrequency;
import com.jobtracker.alerts.SavedSearch;
import com.jobtracker.labels.Labels;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.WorkplaceType;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import com.jobtracker.search.SearchCandidate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class PostingSource {

    private PostingSource() {
    }

    static void makeReadOnly(Connection connection) throws SQLException {
        connection.setAutoCommit(false);
        connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        connection.setReadOnly(true);
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET TRANSACTION READ ONLY");
        }
    }

    static List<PostingRow> activePostings(Connection connection) throws SQLException {
        Map<Long, List<SearchCandidate.Place>> places = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT l.job_posting_id, l.country_code, l.region_code, l.city
                FROM job_posting_locations l JOIN job_postings p ON p.id = l.job_posting_id
                WHERE p.active
                ORDER BY l.job_posting_id, l.position""")) {
            statement.setFetchSize(2_000);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    places.computeIfAbsent(rs.getLong(1), id -> new ArrayList<>())
                            .add(new SearchCandidate.Place(rs.getString(2), rs.getString(3), rs.getString(4)));
                }
            }
        }
        List<PostingRow> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT p.id, c.name, p.title, p.location, p.remote, p.first_seen_at,
                       p.role_family, p.seniority, p.classifier_version, p.remote_scope,
                       p.remote_countries, p.company_id, p.workplace_type
                FROM job_postings p
                JOIN companies c ON c.id = p.company_id
                WHERE p.active
                ORDER BY p.id""")) {
            statement.setFetchSize(2_000);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    Timestamp firstSeen = rs.getTimestamp("first_seen_at");
                    rows.add(new PostingRow(rs.getLong("id"), rs.getString("name"), rs.getString("title"),
                            rs.getString("location"), rs.getBoolean("remote"),
                            firstSeen == null ? null : firstSeen.toInstant(),
                            new Labels(RoleFamily.valueOf(rs.getString("role_family")),
                                    Seniority.valueOf(rs.getString("seniority"))),
                            rs.getInt("classifier_version"), places.getOrDefault(rs.getLong("id"), List.of()),
                            rs.getString("remote_scope"),
                            Set.copyOf(strings(rs.getArray("remote_countries"))), rs.getLong("company_id"),
                            rs.getString("workplace_type") == null ? null
                                    : WorkplaceType.valueOf(rs.getString("workplace_type"))));
                }
            }
        }
        return rows;
    }

    static List<NamedSearch> savedSearches(Connection connection) throws SQLException {
        List<NamedSearch> searches = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT id, role_families, seniorities, include_unstated_level, keywords, locations, remote_only,
                       countries, us_states, include_nationwide_remote, company_ids, workplace_types
                FROM alert_subscriptions
                ORDER BY id""");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                SavedSearch search = new SavedSearch(
                        enums(rs.getArray("role_families"), RoleFamily.class),
                        enums(rs.getArray("seniorities"), Seniority.class),
                        rs.getBoolean("include_unstated_level"),
                        strings(rs.getArray("keywords")),
                        strings(rs.getArray("locations")),
                        rs.getBoolean("remote_only"),
                        AlertFrequency.INSTANT).withPlaces(strings(rs.getArray("countries")),
                        strings(rs.getArray("us_states")), rs.getBoolean("include_nationwide_remote"))
                        .withCompaniesAndWorkplaces(Arrays.asList((Long[]) rs.getArray("company_ids").getArray()),
                                List.copyOf(enums(rs.getArray("workplace_types"), WorkplaceType.class)));
                searches.add(new NamedSearch("Saved search " + rs.getLong("id"), search));
            }
        }
        return searches;
    }

    private static List<String> strings(Array array) throws SQLException {
        return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
    }

    private static <E extends Enum<E>> Set<E> enums(Array array, Class<E> type) throws SQLException {
        return strings(array).stream().map(value -> Enum.valueOf(type, value)).collect(Collectors.toSet());
    }
}
