package com.jobtracker.labels.report;

import com.jobtracker.labels.TitleClassifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

class LabelReport {

    private static final Path REPORT = Path.of("target", "label-report");
    private static final Path LABELS = DevelopmentTitles.LABELS;

    @Test
    @EnabledIfSystemProperty(named = "labelReport", matches = "compare")
    void compareStoredLabelsWithCurrentClassifier() throws Exception {
        TitleClassifier classifier = new TitleClassifier();
        List<PostingRow> postings;
        List<NamedSearch> searches = new ArrayList<>(NamedSearch.standard());
        try (Connection connection = connect()) {
            PostingSource.makeReadOnly(connection);
            postings = PostingSource.activePostings(connection);
            searches.addAll(PostingSource.savedSearches(connection));
            connection.rollback();
        }
        LabelComparison comparison = LabelComparison.runExplained(postings, classifier::explain);
        ReportWriter.write(REPORT, comparison, comparison.impact(searches), TitleClassifier.CLASSIFIER_VERSION,
                Instant.now());
        System.out.printf("Compared %d postings, %d changed. Report: %s%n",
                comparison.compared(), comparison.changes().size(), REPORT.toAbsolutePath());
    }

    @Test
    @EnabledIfSystemProperty(named = "labelReport", matches = "sample")
    void drawHeldOutSample() throws Exception {
        HeldOutSample.Mode mode = HeldOutSample.Mode.valueOf(
                System.getProperty("labelReport.mode", "DIVERSE_TITLES").toUpperCase(Locale.ROOT));
        int size = intProperty("labelReport.size", 600);
        int perCompany = intProperty("labelReport.perCompany", 5);
        long seed = Long.parseLong(System.getProperty("labelReport.seed", "20261214"));
        List<String> excluded = DevelopmentTitles.all();

        List<PostingRow> postings;
        try (Connection connection = connect()) {
            PostingSource.makeReadOnly(connection);
            postings = PostingSource.activePostings(connection);
            connection.rollback();
        }
        List<PostingRow> sample = HeldOutSample.draw(postings, mode, size, perCompany, seed, excluded);
        if (sample.size() < size) {
            throw new IllegalStateException("Requested %d postings but only %d qualified".formatted(size, sample.size()));
        }
        Path file = LABELS.resolve("heldout-" + mode.name().toLowerCase(Locale.ROOT).replace('_', '-')
                + "-to-label.csv");
        ReportWriter.writeSample(file, sample, List.of(
                "generated: " + Instant.now(),
                "mode: " + mode,
                "size: " + size,
                "per company: " + (mode == HeldOutSample.Mode.DIVERSE_TITLES ? perCompany : "no limit"),
                "seed: " + seed,
                "active postings: " + postings.size(),
                "excluded development titles: " + excluded.size()));
        System.out.printf("Wrote %d postings to label. File: %s%n", sample.size(), file.toAbsolutePath());
    }

    private static int intProperty(String name, int fallback) {
        String value = System.getProperty(name);
        return value == null ? fallback : Integer.parseInt(value.strip());
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(
                System.getProperty("labelReport.url", "jdbc:postgresql://localhost:5433/jobtracker"),
                System.getProperty("labelReport.user", "jobtracker"),
                System.getenv().getOrDefault("LABEL_REPORT_PASSWORD", "jobtracker"));
    }
}
