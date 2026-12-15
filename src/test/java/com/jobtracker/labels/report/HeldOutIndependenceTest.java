package com.jobtracker.labels.report;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class HeldOutIndependenceTest {

    @Test
    void heldOutTitlesDoNotOverlapDevelopmentTitles() throws IOException {
        Set<String> development = DevelopmentTitles.normalized();
        List<Path> heldOut;
        try (Stream<Path> files = Files.list(DevelopmentTitles.LABELS)) {
            heldOut = files.filter(file -> file.getFileName().toString().matches("heldout-.*\\.csv")).sorted().toList();
        }
        assertThat(heldOut).isNotEmpty();

        for (Path file : heldOut) {
            Set<String> overlap = new TreeSet<>();
            for (String title : DevelopmentTitles.titleColumn(file)) {
                if (development.contains(HeldOutSample.normalized(title))) {
                    overlap.add(title);
                }
            }
            assertThat(overlap).as("held-out titles in %s that are also development titles", file).isEmpty();
        }
    }

    @Test
    void developmentFixturesAreReadAsCsv() throws IOException {
        List<String> titles = DevelopmentTitles.all();

        assertThat(titles).contains("Executive Business Partner, Chief Creator Officer",
                "Software Engineer Intern, Senior Platform");
        assertThat(titles).doesNotContain("title");
    }

    @Test
    void csvRowsHandleQuotesCommasAndLineBreaks() {
        assertThat(CsvRows.parse("title,n\n\"A, \"\"B\"\"\nC\",1\r\nplain,2\n\n"))
                .containsExactly(List.of("title", "n"), List.of("A, \"B\"\nC", "1"), List.of("plain", "2"));
    }
}
