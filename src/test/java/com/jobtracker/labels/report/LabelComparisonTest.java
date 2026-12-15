package com.jobtracker.labels.report;

import com.jobtracker.labels.Labels;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.jobtracker.labels.RoleFamily.OTHER;
import static com.jobtracker.labels.RoleFamily.SOFTWARE;
import static com.jobtracker.labels.Seniority.ENTRY;
import static com.jobtracker.labels.Seniority.INTERN;
import static com.jobtracker.labels.Seniority.NOT_STATED;
import static com.jobtracker.labels.Seniority.SENIOR;
import static com.jobtracker.labels.report.Rows.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LabelComparisonTest {

    @Test
    void reportsOnlyPostingsWhoseLabelsChange() {
        List<PostingRow> postings = List.of(
                row(1, "Software Engineer", SOFTWARE, NOT_STATED),
                row(2, "Senior Software Engineer I", SOFTWARE, ENTRY));

        LabelComparison comparison = LabelComparison.run(postings, Map.of(
                "Software Engineer", new Labels(SOFTWARE, NOT_STATED),
                "Senior Software Engineer I", new Labels(SOFTWARE, SENIOR))::get);

        assertThat(comparison.compared()).isEqualTo(2);
        assertThat(comparison.changes()).extracting(change -> change.posting().id()).containsExactly(2L);
        assertThat(comparison.seniorityTransitions()).extracting(LabelComparison.Transition::name)
                .containsExactly("ENTRY → SENIOR");
        assertThat(comparison.familyTransitions()).isEmpty();
    }

    @Test
    void groupsTransitionsByCountWithTheLargestFirst() {
        List<PostingRow> postings = List.of(
                row(1, "Java Developer", SOFTWARE, NOT_STATED),
                row(2, "Quantitative Developer", SOFTWARE, NOT_STATED),
                row(3, "Cybersecurity Engineer", OTHER, NOT_STATED));

        LabelComparison comparison = LabelComparison.run(postings, title -> title.contains("Developer")
                ? new Labels(OTHER, NOT_STATED)
                : new Labels(RoleFamily.SECURITY, NOT_STATED));

        assertThat(comparison.familyTransitions())
                .extracting(LabelComparison.Transition::name, transition -> transition.changes().size())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("SOFTWARE → OTHER", 2),
                        org.assertj.core.groups.Tuple.tuple("OTHER → SECURITY", 1));
    }

    @Test
    void seniorityTransitionsIgnorePostingsHiddenBeforeAndAfter() {
        List<PostingRow> postings = List.of(row(1, "Senior Account Executive", OTHER, NOT_STATED));

        LabelComparison comparison = LabelComparison.run(postings, title -> new Labels(OTHER, SENIOR));

        assertThat(comparison.changes()).hasSize(1);
        assertThat(comparison.seniorityTransitions()).isEmpty();
    }

    @Test
    void flagsSeniorTitlesThatBecomeVisibleAsEarlyCareerEvenWhenOnlyTheFamilyChanges() {
        LabelComparison comparison = LabelComparison.run(
                List.of(row(1, "Senior Software Engineer I", OTHER, ENTRY)),
                title -> new Labels(SOFTWARE, ENTRY));

        assertThat(comparison.flagged().get(Flag.SENIOR_TITLE_LABELED_EARLY_CAREER)).hasSize(1);
    }

    @Test
    void flagsSeniorTitlesLabeledMidSeparately() {
        LabelComparison comparison = LabelComparison.run(
                List.of(row(1, "Senior Software Engineer II", SOFTWARE, SENIOR)),
                title -> new Labels(SOFTWARE, Seniority.MID));

        assertThat(comparison.flagged().get(Flag.SENIOR_TITLE_LABELED_MID)).hasSize(1);
        assertThat(comparison.flagged().get(Flag.SENIOR_TITLE_LABELED_EARLY_CAREER)).isEmpty();
    }

    @Test
    void doesNotFlagSeniorTitlesThatStayHidden() {
        LabelComparison comparison = LabelComparison.run(
                List.of(row(1, "Senior Recruiter", OTHER, SENIOR)),
                title -> new Labels(OTHER, ENTRY));

        assertThat(comparison.changes().getFirst().flags()).isEmpty();
    }

    @Test
    void flagsEveryPostingThatLeavesEarlyCareerSearches() {
        LabelComparison comparison = LabelComparison.run(List.of(
                        row(1, "Software Engineer I", SOFTWARE, ENTRY),
                        row(2, "New College Grad Engineer", SOFTWARE, ENTRY),
                        row(3, "Software Engineering Intern", SOFTWARE, INTERN)),
                title -> new Labels(OTHER, ENTRY));

        assertThat(comparison.flagged().get(Flag.EARLY_CAREER_VISIBILITY_LOST))
                .extracting(change -> change.posting().id()).containsExactly(1L, 2L, 3L);
        assertThat(comparison.flagged().get(Flag.EARLY_CAREER_TITLE_DROPPED))
                .extracting(change -> change.posting().id()).containsExactly(2L, 3L);
        assertThat(comparison.flagged().get(Flag.TECH_ROLE_DROPPED)).hasSize(3);
    }

    @Test
    void flagsNonEngineeringTitlesOnlyWhenTheyBecomeVisible() {
        LabelComparison comparison = LabelComparison.run(List.of(
                        row(1, "Technical Recruiter, Software Engineering", OTHER, NOT_STATED),
                        row(2, "Recruiter, ML", RoleFamily.DATA, NOT_STATED)),
                title -> new Labels(RoleFamily.AI_ML, NOT_STATED));

        assertThat(comparison.flagged().get(Flag.NON_TECH_TITLE_ADDED))
                .extracting(change -> change.posting().id()).containsExactly(1L);
    }

    @Test
    void auditCountsSuspiciousLabelsWhetherOrNotTheyChange() {
        List<PostingRow> postings = List.of(
                row(1, "Senior Software Engineer I", SOFTWARE, ENTRY),
                row(2, "Senior Data Engineer I", RoleFamily.DATA, ENTRY),
                row(3, "Staff Engineer I", OTHER, NOT_STATED));
        LabelComparison comparison = LabelComparison.run(postings, Map.of(
                "Senior Software Engineer I", new Labels(SOFTWARE, ENTRY),
                "Senior Data Engineer I", new Labels(RoleFamily.DATA, SENIOR),
                "Staff Engineer I", new Labels(SOFTWARE, ENTRY))::get);

        LabelComparison.Audit audit = comparison.audit().stream()
                .filter(a -> a.suspicion() == Suspicion.SENIOR_TITLE_IN_EARLY_CAREER).findFirst().orElseThrow();

        assertThat(audit.stored()).isEqualTo(2);
        assertThat(audit.candidate()).isEqualTo(2);
        assertThat(audit.resolved()).isEqualTo(1);
        assertThat(audit.introduced()).extracting(PostingRow::id).containsExactly(3L);
    }

    @Test
    void changeFlagsCannotBeModified() {
        LabelComparison comparison = LabelComparison.run(
                List.of(row(1, "Software Engineer I", SOFTWARE, ENTRY)), title -> new Labels(OTHER, ENTRY));

        assertThatThrownBy(() -> comparison.changes().getFirst().flags().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void searchImpactCountsPostingsEnteringAndLeavingEachSearch() {
        List<PostingRow> postings = List.of(
                row(1, "Senior Software Engineer I", SOFTWARE, ENTRY),
                row(2, "New Graduate Engineer, Software", OTHER, NOT_STATED),
                row(3, "Software Engineer I", SOFTWARE, ENTRY));
        LabelComparison comparison = LabelComparison.run(postings, Map.of(
                "Senior Software Engineer I", new Labels(SOFTWARE, SENIOR),
                "New Graduate Engineer, Software", new Labels(SOFTWARE, ENTRY),
                "Software Engineer I", new Labels(SOFTWARE, ENTRY))::get);

        SearchImpact impact = comparison.impact(List.of(NamedSearch.standard().getFirst())).getFirst();

        assertThat(impact).isEqualTo(
                new SearchImpact("Standard: early career, any tech role", 2, 2, 1, 1, 2, 2, 1, 1));
    }
}
