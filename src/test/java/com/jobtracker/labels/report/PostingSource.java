package com.jobtracker.labels.report;

import com.jobtracker.alerts.AlertFrequency;
import com.jobtracker.alerts.SavedSearch;
import com.jobtracker.labels.Labels;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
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
        List<PostingRow> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT p.id, c.name, p.title, p.location, p.remote, p.first_seen_at,
                       p.role_family, p.seniority, p.classifier_version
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
                            rs.getInt("classifier_version")));
                }
            }
        }
        return rows;
    }

    static List<NamedSearch> savedSearches(Connection connection) throws SQLException {
        List<NamedSearch> searches = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT id, role_families, seniorities, include_unstated_level, keywords, locations, remote_only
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
                        AlertFrequency.INSTANT);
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
