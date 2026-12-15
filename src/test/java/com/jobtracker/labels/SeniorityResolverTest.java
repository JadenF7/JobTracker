package com.jobtracker.labels;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;

import static org.assertj.core.api.Assertions.assertThat;

class SeniorityResolverTest {

    private final TitleClassifier classifier = new TitleClassifier();

    @ParameterizedTest(name = "{0} -> {1} by {2}")
    @CsvFileSource(resources = "/labels/seniority-cases.csv", numLinesToSkip = 1)
    void resolvesSeniorityByPolicy(String title, Seniority seniority, SeniorityRule rule) {
        Explanation explanation = classifier.explain(title);

        assertThat(explanation.seniority().seniority()).as(explanation.summary()).isEqualTo(seniority);
        assertThat(explanation.seniority().rule()).as(explanation.summary()).isEqualTo(rule);
    }

    @Test
    void explanationAgreesWithClassify() {
        String title = "Sr. Software Engineer I, Payments";

        Explanation explanation = classifier.explain(title);

        assertThat(explanation.labels()).isEqualTo(classifier.classify(title));
        assertThat(explanation.summary())
                .isEqualTo("family SOFTWARE by SOFTWARE_TITLE \"sr. software engineer\"; seniority SENIOR by EXPLICIT_WORD \"sr\"");
    }

    @Test
    void missingTitleIsExplainedAsNoMatch() {
        Explanation explanation = classifier.explain(null);

        assertThat(explanation.family().rule()).isEqualTo(FamilyRule.NONE);
        assertThat(explanation.seniority().rule()).isEqualTo(SeniorityRule.NONE);
    }
}
