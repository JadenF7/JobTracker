package com.jobtracker.alerts;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SavedSearchTest {

    @Test
    void needsAtLeastOneRole() {
        assertThatThrownBy(() -> search(Set.of(), List.of()))
                .isInstanceOf(InvalidSavedSearchException.class)
                .hasMessage("Pick at least one role.");
    }

    @Test
    void otherRolesAndTheNotStatedLevelAreRejected() {
        assertThatThrownBy(() -> search(Set.of(RoleFamily.OTHER), List.of()))
                .isInstanceOf(InvalidSavedSearchException.class);
        assertThatThrownBy(() -> new SavedSearch(Set.of(RoleFamily.SOFTWARE), Set.of(Seniority.NOT_STATED), true,
                List.of(), List.of(), false, AlertFrequency.INSTANT))
                .isInstanceOf(InvalidSavedSearchException.class);
    }

    @Test
    void keywordsAreTrimmedEmptiesDroppedAndDuplicatesMergedIgnoringCase() {
        SavedSearch search = search(Set.of(RoleFamily.SOFTWARE), SavedSearch.split(" Backend ,,  platform  team, backend, , PLATFORM TEAM"));

        assertThat(search.keywords()).containsExactly("Backend", "platform team");
    }

    @Test
    void atMostTenKeywordsAndLocations() {
        List<String> eleven = IntStream.rangeClosed(1, 11).mapToObj(i -> "term" + i).toList();

        assertThat(search(Set.of(RoleFamily.SOFTWARE), eleven.subList(0, 10)).keywords()).hasSize(10);
        assertThatThrownBy(() -> search(Set.of(RoleFamily.SOFTWARE), eleven))
                .isInstanceOf(InvalidSavedSearchException.class)
                .hasMessage("Use at most 10 keywords.");
        assertThatThrownBy(() -> new SavedSearch(Set.of(RoleFamily.DATA), Set.of(), true, List.of(), eleven, false, null))
                .hasMessage("Use at most 10 locations.");
    }

    @Test
    void duplicatesDoNotCountTowardTheLimit() {
        List<String> repeated = IntStream.range(0, 30).mapToObj(i -> i % 2 == 0 ? "Go" : "go ").toList();

        assertThat(search(Set.of(RoleFamily.SOFTWARE), repeated).keywords()).containsExactly("Go");
    }

    @Test
    void longTermsAreRejected() {
        String tooLong = "x".repeat(SavedSearch.MAX_TERM_LENGTH + 1);

        assertThatThrownBy(() -> search(Set.of(RoleFamily.SOFTWARE), List.of(tooLong)))
                .isInstanceOf(InvalidSavedSearchException.class);
    }

    @Test
    void instantIsTheDefaultFrequency() {
        assertThat(new SavedSearch(Set.of(RoleFamily.SOFTWARE), null, true, null, null, false, null).frequency())
                .isEqualTo(AlertFrequency.INSTANT);
    }

    @Test
    void summaryReadsLikeTheFilters() {
        SavedSearch search = new SavedSearch(Set.of(RoleFamily.SOFTWARE, RoleFamily.AI_ML),
                Set.of(Seniority.ENTRY, Seniority.INTERN), true, List.of("backend"), List.of("New York", "Remote"),
                true, AlertFrequency.DAILY);

        assertThat(search.summary()).isEqualTo(
                "Software, AI / ML · Intern, Entry or not stated · Title has backend · In New York or Remote · Remote only");
        assertThat(search(Set.of(RoleFamily.DATA), List.of()).summary()).isEqualTo("Data · Any level");
    }

    @Test
    void splitHandlesBlankInput() {
        assertThat(SavedSearch.split(null)).isEmpty();
        assertThat(SavedSearch.split("  ")).isEmpty();
        assertThat(SavedSearch.split("a,b")).isEqualTo(Arrays.asList("a", "b"));
    }

    private static SavedSearch search(Set<RoleFamily> roles, List<String> keywords) {
        return new SavedSearch(roles, Set.of(), true, keywords, List.of(), false, AlertFrequency.INSTANT);
    }
}
