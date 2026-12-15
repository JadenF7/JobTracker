package com.jobtracker.labels.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class DevelopmentTitles {

    static final Path LABELS = Path.of("evaluation", "labels");
    private static final Path FIXTURES = Path.of("src", "test", "resources", "labels");
    private static final List<Path> TITLE_FIXTURES = List.of(
            FIXTURES.resolve("titles.csv"), FIXTURES.resolve("seniority-cases.csv"),
            FIXTURES.resolve("family-cases.csv"));
    private static final Path DEVELOPMENT_TITLES = LABELS.resolve("development-titles.txt");

    private DevelopmentTitles() {
    }

    static List<String> all() throws IOException {
        List<String> titles = new ArrayList<>();
        for (Path fixture : TITLE_FIXTURES) {
            titles.addAll(titleColumn(fixture));
        }
        Files.readAllLines(DEVELOPMENT_TITLES).stream().filter(line -> !line.isBlank()).forEach(titles::add);
        return titles;
    }

    static Set<String> normalized() throws IOException {
        return all().stream().map(HeldOutSample::normalized).collect(Collectors.toSet());
    }

    static List<String> titleColumn(Path csv) throws IOException {
        List<List<String>> rows = CsvRows.read(csv);
        int column = rows.getFirst().indexOf("title");
        if (column < 0) {
            throw new IllegalStateException(csv + " has no title column");
        }
        return rows.subList(1, rows.size()).stream().map(row -> row.get(column)).toList();
    }
}
