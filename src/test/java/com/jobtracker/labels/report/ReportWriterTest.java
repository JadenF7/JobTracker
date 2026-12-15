package com.jobtracker.labels.report;

import com.jobtracker.labels.Explanation;
import com.jobtracker.labels.FamilyDecision;
import com.jobtracker.labels.FamilyRule;
import com.jobtracker.labels.Labels;
import com.jobtracker.labels.SeniorityDecision;
import com.jobtracker.labels.SeniorityRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static com.jobtracker.labels.RoleFamily.OTHER;
import static com.jobtracker.labels.RoleFamily.SOFTWARE;
import static com.jobtracker.labels.Seniority.NOT_STATED;
import static com.jobtracker.labels.Seniority.SENIOR;
import static com.jobtracker.labels.report.Rows.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportWriterTest {

    @Test
    void quotesTitlesThatContainCommasAndQuotes() {
        LabelComparison comparison = LabelComparison.runExplained(
                List.of(row(7, "Acme, Inc.", "Engineer, \"Core\" Team", OTHER, NOT_STATED)),
                title -> new Explanation(new FamilyDecision(SOFTWARE, FamilyRule.SOFTWARE_TITLE, "engineer"),
                        new SeniorityDecision(SENIOR, SeniorityRule.EXPLICIT_WORD, "senior")));

        assertThat(ReportWriter.changesCsv(comparison, 2)).endsWith(
                "7,\"Acme, Inc.\",\"Engineer, \"\"Core\"\" Team\",1,2,OTHER,SOFTWARE,NOT_STATED,SENIOR,,"
                        + "\"family SOFTWARE by SOFTWARE_TITLE \"\"engineer\"\"; seniority SENIOR by EXPLICIT_WORD "
                        + "\"\"senior\"\"\"\n");
    }

    @Test
    void theSampleFileLeavesLabelsBlankAndRecordsHowItWasDrawn(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("labels").resolve("heldout-to-label.csv");

        ReportWriter.writeSample(file, List.of(row(3, "Acme", "Software Engineer", SOFTWARE, SENIOR)),
                List.of("seed: 1"));

        assertThat(Files.readString(file))
                .isEqualTo("posting_id,company,title,role_family,seniority,notes\n3,Acme,Software Engineer,,,\n");
        assertThat(Files.readString(directory.resolve("labels").resolve("heldout-to-label.info.txt")))
                .isEqualTo("seed: 1\n");
    }

    @Test
    void refusesToOverwriteAnExistingSample(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("heldout-to-label.csv");
        Files.writeString(file, "manually labeled data");

        assertThatThrownBy(() -> ReportWriter.writeSample(file, List.of(), List.of()))
                .isInstanceOf(FileAlreadyExistsException.class);

        assertThat(Files.readString(file)).isEqualTo("manually labeled data");
    }

    @Test
    void summaryListsAuditTransitionsAndSearchImpact() {
        LabelComparison comparison = LabelComparison.run(
                List.of(row(1, "Senior Software Engineer I", SOFTWARE, NOT_STATED)),
                title -> new Labels(SOFTWARE, SENIOR));

        String summary = ReportWriter.summary(comparison,
                List.of(new SearchImpact("Standard: x", 1, 2, 1, 0, 1, 1, 0, 0)), 2,
                Instant.parse("2026-12-15T00:00:00Z"));

        assertThat(summary)
                .contains("stored labels vs classifier v2")
                .contains("Generated: 2026-12-15T00:00:00Z")
                .contains("Stored classifier versions: v1 × 1")
                .contains("| SENIOR_TITLE_IN_EARLY_CAREER | 0 | 0 | 0 | 0 |")
                .contains("| NOT_STATED → SENIOR | 1 | Senior Software Engineer I |")
                .contains("from 2026-11-24T00:00:00Z to 2026-12-01T00:00:00Z")
                .contains("| Standard: x | 1 | 2 | 1 | 0 | 1 | 1 | 0 | 0 |")
                .doesNotContain("Warning");
    }

    @Test
    void summaryWarnsWhenStoredLabelsMixVersions() {
        PostingRow newer = new PostingRow(2, "Acme", "Engineer", null, false, Rows.NOW,
                new Labels(SOFTWARE, NOT_STATED), 2);
        LabelComparison comparison = LabelComparison.run(
                List.of(row(1, "Engineer", SOFTWARE, NOT_STATED), newer), title -> new Labels(SOFTWARE, NOT_STATED));

        assertThat(ReportWriter.summary(comparison, List.of(), 3, Instant.EPOCH)).contains("**Warning:**");
    }
}
