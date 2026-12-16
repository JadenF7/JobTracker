package com.jobtracker.labels.report;

import com.jobtracker.labels.TitleClassifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HeldOutScoreTest {

    private final TitleClassifier classifier = new TitleClassifier();

    @TempDir
    Path directory;

    @Test
    void scoresLabeledRowsAndSkipsUnlabeledOnes() throws IOException {
        Path csv = write("""
                posting_id,company,title,role_family,seniority,notes
                1,Acme,"Senior Backend Engineer, Billing",SOFTWARE,SENIOR,
                2,Acme,"Recruiter, Engineering",OTHER,NOT_STATED,
                3,Acme,Software Engineer Intern,SOFTWARE,INTERN,
                4,Acme,Mechanical Engineer,SOFTWARE,ENTRY,deliberately wrong label
                5,Acme,Unlabeled Title,,,
                """);

        HeldOutScore score = HeldOutScore.score(csv, classifier::explain);

        assertThat(score.labeled()).isEqualTo(4);
        assertThat(score.unlabeled()).isEqualTo(1);
        assertThat(score.familyCorrect()).isEqualTo(3);
        assertThat(score.seniorityCorrect()).isEqualTo(3);
        assertThat(score.bothCorrect()).isEqualTo(3);
        assertThat(score.techHidden()).extracting(row -> row.row().id()).containsExactly(4L);
        assertThat(score.earlyCareerMissed()).extracting(row -> row.row().id()).containsExactly(4L);
        assertThat(score.nonTechShown()).isEmpty();
    }

    @Test
    void reportListsOnlyMissesAndMarksDiverseSamples() throws IOException {
        Path csv = write("""
                posting_id,company,title,role_family,seniority,notes
                1,Acme,"Senior Backend Engineer, Billing",SOFTWARE,SENIOR,
                2,"Acme, Inc",Mechanical Engineer,SOFTWARE,ENTRY,
                """);

        HeldOutScore score = HeldOutScore.score(csv, classifier::explain);

        assertThat(score.missesCsv().lines().toList()).hasSize(2)
                .last().asString().startsWith("2,\"Acme, Inc\",Mechanical Engineer,SOFTWARE,OTHER,ENTRY,NOT_STATED,");
        assertThat(score.markdown(List.of("mode: DIVERSE_TITLES"), 3))
                .contains("| Role family | 1 / 2 | 50.0% |")
                .contains("not accuracy across all postings")
                .contains("| Engineering posting hidden as Other | 1 |");
    }

    @Test
    void acceptsLabelsWrittenAsWordsInAnyCase() throws IOException {
        Path csv = write("""
                posting_id,company,title,role_family,seniority,notes
                1,Acme,Engineering Manager,engineering management,not stated,
                """);

        assertThat(HeldOutScore.score(csv, classifier::explain).familyCorrect()).isEqualTo(1);
    }

    @Test
    void rejectsHalfLabeledAndUnknownValues() throws IOException {
        Path half = write("""
                posting_id,company,title,role_family,seniority,notes
                1,Acme,"Senior Backend Engineer, Billing",SOFTWARE,,
                """);
        Path unknown = write("""
                posting_id,company,title,role_family,seniority,notes
                1,Acme,"Senior Backend Engineer, Billing",BACKEND,SENIOR,
                """);

        assertThatThrownBy(() -> HeldOutScore.score(half, classifier::explain)).hasMessageContaining("line 2");
        assertThatThrownBy(() -> HeldOutScore.score(unknown, classifier::explain))
                .hasMessageContaining("BACKEND is not a RoleFamily");
    }

    @Test
    void refusesAFileWithNothingLabeled() throws IOException {
        Path csv = write("""
                posting_id,company,title,role_family,seniority,notes
                1,Acme,"Senior Backend Engineer, Billing",,,
                """);

        assertThatThrownBy(() -> HeldOutScore.score(csv, classifier::explain)).hasMessageContaining("no labeled rows");
    }

    @Test
    void earlyCareerErrorsFollowWhatTheFeedShows() throws IOException {
        Path csv = write("""
                posting_id,company,title,role_family,seniority,notes
                1,Acme,Mechanical Engineer New Grad,SOFTWARE,ENTRY,hidden as Other but still Entry
                2,Acme,Mechanical Engineering Intern,SOFTWARE,INTERN,hidden as Other but still Intern
                3,Acme,Mechanical Engineer New Grad - Plant,SOFTWARE,SENIOR,hidden so not shown as early career
                4,Acme,"Senior Software Engineer, Billing",SOFTWARE,ENTRY,shown but at the wrong level
                5,Acme,Software Engineer New Grad,SOFTWARE,ENTRY,
                """);

        HeldOutScore score = HeldOutScore.score(csv, classifier::explain);

        assertThat(score.rows()).extracting(row -> row.predicted().roleFamily().name() + "/" + row.predicted().seniority())
                .containsExactly("OTHER/ENTRY", "OTHER/INTERN", "OTHER/ENTRY", "SOFTWARE/SENIOR", "SOFTWARE/ENTRY");
        assertThat(score.earlyCareerMissed()).extracting(row -> row.row().id()).containsExactly(1L, 2L, 4L);
        assertThat(score.experiencedShownAsEarlyCareer()).isEmpty();
        assertThat(score.techHidden()).extracting(row -> row.row().id()).containsExactly(1L, 2L, 3L);
    }

    @Test
    void rejectsRepeatedIdsLabelsWithoutTitlesShortRowsAndBadIds() throws IOException {
        String header = "posting_id,company,title,role_family,seniority,notes\n";
        Path repeated = write(header + "1,Acme,Product Manager,OTHER,NOT_STATED,\n1,Acme,Recruiter,OTHER,NOT_STATED,\n");
        Path untitled = write(header + "1,Acme,,OTHER,NOT_STATED,\n");
        Path shortRow = write(header + "1,Acme,Recruiter\n");
        Path badId = write(header + "abc,Acme,Recruiter,OTHER,NOT_STATED,\n");

        assertThatThrownBy(() -> HeldOutScore.score(repeated, classifier::explain))
                .hasMessageContaining("line 3 repeats posting_id 1");
        assertThatThrownBy(() -> HeldOutScore.score(untitled, classifier::explain))
                .hasMessageContaining("line 2 has labels but no title");
        assertThatThrownBy(() -> HeldOutScore.score(shortRow, classifier::explain))
                .hasMessageContaining("line 2 has 3 columns");
        assertThatThrownBy(() -> HeldOutScore.score(badId, classifier::explain))
                .hasMessageContaining("line 2 posting_id \"abc\" is not a number");
    }

    @Test
    void acceptsAByteOrderMarkBeforeTheHeader() throws IOException {
        Path csv = write("\uFEFFposting_id,company,title,role_family,seniority,notes\n1,Acme,Recruiter,OTHER,NOT_STATED,\n");

        assertThat(HeldOutScore.score(csv, classifier::explain).labeled()).isEqualTo(1);
    }

    @Test
    void confusionTotalsMatchAndAbsentClassesShowNoRate() throws IOException {
        Path csv = write("""
                posting_id,company,title,role_family,seniority,notes
                1,Acme,"Senior Backend Engineer, Billing",SOFTWARE,SENIOR,
                2,Acme,"Recruiter, Engineering",OTHER,NOT_STATED,
                3,Acme,Mechanical Engineer,SOFTWARE,NOT_STATED,
                """);

        HeldOutScore score = HeldOutScore.score(csv, classifier::explain);

        assertThat(score.familyConfusion().values().stream().flatMap(row -> row.values().stream()).mapToInt(Integer::intValue).sum())
                .isEqualTo(3);
        assertThat(score.seniorityConfusion().values().stream().flatMap(row -> row.values().stream()).mapToInt(Integer::intValue).sum())
                .isEqualTo(3);
        assertThat(score.markdown(List.of(), 3))
                .contains("| Security | 0 | 0 | – | – |")
                .contains("| Seniority, engineering postings only | 2 / 2 |")
                .contains("Reference labels: not recorded");
    }

    @Test
    void reportNamesTheLabelSource() throws IOException {
        Path csv = write("posting_id,company,title,role_family,seniority,notes\n1,Acme,Recruiter,OTHER,NOT_STATED,\n");

        assertThat(HeldOutScore.score(csv, classifier::explain).markdown(List.of("label_source: a person"), 3))
                .contains("Reference labels: a person")
                .contains("do not account for labeling errors");
    }

    @Test
    void wilsonIntervalHandlesNoneAndAllCorrect() {
        assertThat(HeldOutScore.wilson(0, 8)[0]).isZero();
        assertThat(HeldOutScore.wilson(0, 8)[1]).isBetween(0.32, 0.33);
        assertThat(HeldOutScore.wilson(8, 8)[0]).isBetween(0.67, 0.68);
        assertThat(HeldOutScore.wilson(8, 8)[1]).isEqualTo(1.0);
    }

    @Test
    void wilsonIntervalContainsTheObservedRate() {
        double[] interval = HeldOutScore.wilson(540, 600);

        assertThat(interval[0]).isBetween(0.87, 0.90);
        assertThat(interval[1]).isBetween(0.91, 0.93);
    }

    private Path write(String content) throws IOException {
        Path file = Files.createTempFile(directory, "heldout", ".csv");
        Files.writeString(file, content);
        return file;
    }
}
