package com.jobtracker.labels.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LabelAgreementTest {

    private static final String HEADER = "posting_id,company,title,role_family,seniority,notes\n";

    @TempDir
    Path directory;

    @Test
    void comparesEachLabelOnlyWhereBothFilesHaveIt() throws IOException {
        Path reference = write(HEADER + """
                1,Acme,Senior Payroll Analyst,OTHER,SENIOR,
                2,Acme,Trading Engineer,SOFTWARE,NOT_STATED,
                3,Acme,Staff Software Engineer,SOFTWARE,STAFF_PLUS,
                4,Acme,Research Engineer,AI_ML,NOT_STATED,
                5,Acme,Product Manager,OTHER,NOT_STATED,
                """);
        Path check = write(HEADER + """
                1,Acme,Senior Payroll Analyst,DATA,SENIOR,
                2,Acme,Trading Engineer,DATA,,entry or mid
                3,Acme,Staff Software Engineer,SOFTWARE,STAFF_PLUS,
                4,Acme,Research Engineer,,,not sure
                5,Acme,Product Manager,OTHER,,
                """);

        LabelAgreement agreement = LabelAgreement.compare(check, reference);

        assertThat(agreement.family()).isEqualTo(new LabelAgreement.Count(2, 4));
        assertThat(agreement.engineeringOrOther()).isEqualTo(new LabelAgreement.Count(3, 4));
        assertThat(agreement.seniority()).isEqualTo(new LabelAgreement.Count(2, 2));
        assertThat(agreement.familyUndecided()).isEqualTo(1);
        assertThat(agreement.seniorityUndecided()).isEqualTo(3);
        assertThat(agreement.disagreements()).extracting(pair -> pair.check().id()).containsExactly(1L, 2L);
        assertThat(agreement.disagreementsCsv().lines()).last().asString()
                .isEqualTo("2,Acme,Trading Engineer,DATA,SOFTWARE,,NOT_STATED,entry or mid");
        assertThat(agreement.markdown(check, reference))
                .contains("| Exact role family | 2 / 4 | 50.0% |")
                .contains("not how accurate the classifier is");
    }

    @Test
    void rejectsRowsThatDoNotMatchTheReference() throws IOException {
        Path reference = write(HEADER + "1,Acme,Recruiter,OTHER,NOT_STATED,\n");
        Path missing = write(HEADER + "2,Acme,Recruiter,OTHER,,\n");
        Path renamed = write(HEADER + "1,Acme,Senior Recruiter,OTHER,,\n");

        assertThatThrownBy(() -> LabelAgreement.compare(missing, reference)).hasMessageContaining("posting_id 2 is not in");
        assertThatThrownBy(() -> LabelAgreement.compare(renamed, reference)).hasMessageContaining("different company or title");
    }

    private Path write(String content) throws IOException {
        Path file = Files.createTempFile(directory, "labels", ".csv");
        Files.writeString(file, content);
        return file;
    }
}
