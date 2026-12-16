package com.jobtracker.locations.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

class LocationReport {

    private static final Path REPORT = Path.of("target", "location-report");

    @Test
    @EnabledIfSystemProperty(named = "locationReport", matches = "audit")
    void auditLocations() throws Exception {
        List<LocationAudit.Posting> postings = new ArrayList<>();
        List<ProviderLocations.Board> boards = new ArrayList<>();
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setReadOnly(true);
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET TRANSACTION READ ONLY");
            }
            read(connection, postings, boards);
            connection.rollback();
        }
        boolean fetch = !"false".equals(System.getProperty("locationReport.providers"));
        ProviderLocations.Fetched fetched = fetch ? ProviderLocations.fetchAll(boards)
                : new ProviderLocations.Fetched(Map.of(), List.of(), Set.of());
        LocationAudit audit = new LocationAudit(postings, fetched.jobs(), fetch, fetched.failedBoards());
        LocationAuditWriter.write(REPORT, audit, Instant.now(), boards.size(), fetched.failures());
        System.out.printf("Audited %d postings from %d boards. Report: %s%n",
                postings.size(), boards.size(), REPORT.toAbsolutePath());
    }

    @Test
    @EnabledIfSystemProperty(named = "locationReport", matches = "coverage")
    void measureStoredLocations() throws Exception {
        List<LocationCoverage.Stored> rows;
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setReadOnly(true);
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET TRANSACTION READ ONLY");
            }
            rows = stored(connection);
            connection.rollback();
        }
        LocationCoverage coverage = new LocationCoverage(rows);
        java.nio.file.Files.createDirectories(REPORT);
        java.nio.file.Files.writeString(REPORT.resolve("coverage.md"), coverage.summary());
        java.nio.file.Files.writeString(REPORT.resolve("partial-locations.csv"), coverage.partialCsv());
        java.nio.file.Files.writeString(REPORT.resolve("hand-check.csv"), coverage.handCheckCsv(200,
                Long.parseLong(System.getProperty("locationReport.seed", "20261216"))));
        coverage.gates().forEach(gate -> System.out.printf("%s: %.1f%% (%s)%n", gate.name(), gate.actual(),
                gate.passes() ? "pass" : "FAIL"));
        System.out.printf("Report: %s%n", REPORT.toAbsolutePath());
    }

    private static List<LocationCoverage.Stored> stored(Connection connection) throws SQLException {
        Map<Long, List<LocationCoverage.Place>> places = new java.util.HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT l.job_posting_id, l.country_code, l.region_code, l.city, l.source
                FROM job_posting_locations l JOIN job_postings p ON p.id = l.job_posting_id
                WHERE p.active ORDER BY l.job_posting_id, l.position""");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                places.computeIfAbsent(rs.getLong(1), id -> new ArrayList<>()).add(new LocationCoverage.Place(
                        rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
            }
        }
        List<LocationCoverage.Stored> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT p.id, c.name, c.source, p.location, p.workplace_type, p.remote_scope
                FROM job_postings p JOIN companies c ON c.id = p.company_id
                WHERE p.active ORDER BY p.id""");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                rows.add(new LocationCoverage.Stored(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6),
                        places.getOrDefault(rs.getLong(1), List.of())));
            }
        }
        return rows;
    }

    private static void read(Connection connection, List<LocationAudit.Posting> postings,
                             List<ProviderLocations.Board> boards) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT c.source, c.board_slug, p.external_id, p.location, p.remote
                FROM job_postings p JOIN companies c ON c.id = p.company_id
                WHERE p.active ORDER BY p.id""")) {
            statement.setFetchSize(2_000);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    postings.add(new LocationAudit.Posting(rs.getString(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getBoolean(5)));
                }
            }
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT source, board_slug FROM companies WHERE active ORDER BY id");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                boards.add(new ProviderLocations.Board(rs.getString(1), rs.getString(2)));
            }
        }
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(
                System.getProperty("locationReport.url", "jdbc:postgresql://localhost:5433/jobtracker"),
                System.getProperty("locationReport.user", "jobtracker"),
                System.getenv().getOrDefault("LOCATION_REPORT_PASSWORD", "jobtracker"));
    }
}
