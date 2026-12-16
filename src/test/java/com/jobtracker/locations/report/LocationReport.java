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
