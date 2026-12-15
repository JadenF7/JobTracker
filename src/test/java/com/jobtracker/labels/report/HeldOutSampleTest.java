package com.jobtracker.labels.report;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.jobtracker.labels.RoleFamily.SOFTWARE;
import static com.jobtracker.labels.Seniority.NOT_STATED;
import static com.jobtracker.labels.report.HeldOutSample.Mode.DIVERSE_TITLES;
import static com.jobtracker.labels.report.HeldOutSample.Mode.RANDOM_POSTINGS;
import static com.jobtracker.labels.report.Rows.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HeldOutSampleTest {

    @Test
    void diverseTitlesCapsPostingsPerCompany() {
        List<PostingRow> postings = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            postings.add(row(i, "Big", "Engineer " + i, SOFTWARE, NOT_STATED));
            postings.add(row(100 + i, "Small" + i, "Developer " + i, SOFTWARE, NOT_STATED));
        }

        List<PostingRow> sample = HeldOutSample.draw(postings, DIVERSE_TITLES, 40, 3, 1L, List.of());

        Map<String, Long> perCompany = sample.stream()
                .collect(Collectors.groupingBy(PostingRow::company, Collectors.counting()));
        assertThat(sample).hasSize(40);
        assertThat(perCompany.get("Big")).isLessThanOrEqualTo(3);
    }

    @Test
    void diverseTitlesSkipsTitlesThatMatchAfterNormalizing() {
        List<PostingRow> postings = List.of(
                row(1, "A", "Software Engineer", SOFTWARE, NOT_STATED),
                row(2, "B", "Software Engineer!", SOFTWARE, NOT_STATED),
                row(3, "C", "software  engineer", SOFTWARE, NOT_STATED),
                row(4, "D", "Data Engineer", SOFTWARE, NOT_STATED));

        assertThat(HeldOutSample.draw(postings, DIVERSE_TITLES, 10, 5, 1L, List.of())).hasSize(2);
    }

    @Test
    void normalizingKeepsLanguageSymbolsAndNonLatinText() {
        List<PostingRow> postings = List.of(
                row(1, "A", "C Engineer", SOFTWARE, NOT_STATED),
                row(2, "B", "C++ Engineer", SOFTWARE, NOT_STATED),
                row(3, "C", "C# Engineer", SOFTWARE, NOT_STATED),
                row(4, "D", "软件工程师", SOFTWARE, NOT_STATED),
                row(5, "E", "数据科学家", SOFTWARE, NOT_STATED));

        assertThat(HeldOutSample.draw(postings, DIVERSE_TITLES, 10, 5, 1L, List.of())).hasSize(5);
    }

    @Test
    void randomPostingsKeepsRepeatedTitlesAndCompanies() {
        List<PostingRow> postings = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            postings.add(row(i, "Big", "Software Engineer", SOFTWARE, NOT_STATED));
        }

        assertThat(HeldOutSample.draw(postings, RANDOM_POSTINGS, 10, 1, 1L, List.of())).hasSize(10);
    }

    @Test
    void excludesDevelopmentTitlesInEveryMode() {
        List<PostingRow> postings = List.of(
                row(1, "A", "Senior Software Engineer I", SOFTWARE, NOT_STATED),
                row(2, "B", "Data Engineer", SOFTWARE, NOT_STATED));
        List<String> development = List.of("senior software engineer i");

        assertThat(HeldOutSample.draw(postings, RANDOM_POSTINGS, 10, 5, 1L, development))
                .extracting(PostingRow::id).containsExactly(2L);
        assertThat(HeldOutSample.draw(postings, DIVERSE_TITLES, 10, 5, 1L, development))
                .extracting(PostingRow::id).containsExactly(2L);
    }

    @Test
    void rejectsNonPositiveLimits() {
        List<PostingRow> postings = List.of(row(1, "A", "Engineer", SOFTWARE, NOT_STATED));

        assertThatThrownBy(() -> HeldOutSample.draw(postings, DIVERSE_TITLES, -1, 5, 1L, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HeldOutSample.draw(postings, DIVERSE_TITLES, 10, 0, 1L, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theSameSeedDrawsTheSameSample() {
        List<PostingRow> postings = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            postings.add(row(i, "Company" + (i % 40), "Title " + i, SOFTWARE, NOT_STATED));
        }

        assertThat(HeldOutSample.draw(postings, DIVERSE_TITLES, 30, 2, 7L, List.of()))
                .isEqualTo(HeldOutSample.draw(postings, DIVERSE_TITLES, 30, 2, 7L, List.of()))
                .isNotEqualTo(HeldOutSample.draw(postings, DIVERSE_TITLES, 30, 2, 8L, List.of()));
    }
}
