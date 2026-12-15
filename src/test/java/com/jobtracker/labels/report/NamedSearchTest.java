package com.jobtracker.labels.report;

import com.jobtracker.alerts.AlertFrequency;
import com.jobtracker.alerts.SavedSearch;
import com.jobtracker.labels.Labels;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;

import static com.jobtracker.labels.RoleFamily.DATA;
import static com.jobtracker.labels.RoleFamily.OTHER;
import static com.jobtracker.labels.RoleFamily.SOFTWARE;
import static com.jobtracker.labels.Seniority.ENTRY;
import static com.jobtracker.labels.Seniority.MID;
import static com.jobtracker.labels.Seniority.NOT_STATED;
import static com.jobtracker.labels.report.Rows.row;
import static org.assertj.core.api.Assertions.assertThat;

class NamedSearchTest {

    private final PostingRow posting = row(1, "Backend Engineer, Payments", SOFTWARE, ENTRY);

    @Test
    void matchesTheChosenLevels() {
        NamedSearch search = search(EnumSet.of(ENTRY), false, List.of(), List.of(), false);

        assertThat(search.matches(posting, new Labels(SOFTWARE, ENTRY))).isTrue();
        assertThat(search.matches(posting, new Labels(SOFTWARE, MID))).isFalse();
        assertThat(search.matches(posting, new Labels(DATA, ENTRY))).isFalse();
    }

    @Test
    void noLevelsMeansAnyStatedLevel() {
        NamedSearch search = search(EnumSet.noneOf(com.jobtracker.labels.Seniority.class), false,
                List.of(), List.of(), false);

        assertThat(search.matches(posting, new Labels(SOFTWARE, MID))).isTrue();
        assertThat(search.matches(posting, new Labels(SOFTWARE, NOT_STATED))).isFalse();
    }

    @Test
    void unstatedLevelsMatchOnlyWhenIncluded() {
        assertThat(search(EnumSet.of(ENTRY), true, List.of(), List.of(), false)
                .matches(posting, new Labels(SOFTWARE, NOT_STATED))).isTrue();
        assertThat(search(EnumSet.of(ENTRY), false, List.of(), List.of(), false)
                .matches(posting, new Labels(SOFTWARE, NOT_STATED))).isFalse();
    }

    @Test
    void otherNeverMatches() {
        NamedSearch search = new NamedSearch("any", new SavedSearch(EnumSet.of(SOFTWARE), EnumSet.of(ENTRY), true,
                List.of(), List.of(), false, AlertFrequency.INSTANT));

        assertThat(search.matches(posting, new Labels(OTHER, ENTRY))).isFalse();
    }

    @Test
    void keywordsLocationsAndRemoteFilterLikeAlertMatching() {
        Labels labels = new Labels(SOFTWARE, ENTRY);

        assertThat(search(EnumSet.of(ENTRY), false, List.of("payments"), List.of(), false).matches(posting, labels))
                .isTrue();
        assertThat(search(EnumSet.of(ENTRY), false, List.of("frontend"), List.of(), false).matches(posting, labels))
                .isFalse();
        assertThat(search(EnumSet.of(ENTRY), false, List.of(), List.of("us"), false).matches(posting, labels))
                .isTrue();
        assertThat(search(EnumSet.of(ENTRY), false, List.of(), List.of("London"), false).matches(posting, labels))
                .isFalse();
        PostingRow onSite = new PostingRow(2, "Acme", "Backend Engineer", "Austin", false, Rows.NOW, labels, 1);
        assertThat(search(EnumSet.of(ENTRY), false, List.of(), List.of(), true).matches(onSite, labels)).isFalse();
    }

    private static NamedSearch search(EnumSet<com.jobtracker.labels.Seniority> levels, boolean unstated,
                                      List<String> keywords, List<String> locations, boolean remoteOnly) {
        return new NamedSearch("test", new SavedSearch(EnumSet.of(SOFTWARE), levels, unstated, keywords, locations,
                remoteOnly, AlertFrequency.INSTANT));
    }
}
