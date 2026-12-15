package com.jobtracker.labels;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class FamilyResolverTest {

    private final TitleClassifier classifier = new TitleClassifier();

    @ParameterizedTest(name = "{0} -> {1} by {2}")
    @CsvFileSource(resources = "/labels/family-cases.csv", numLinesToSkip = 1)
    void resolvesFamilyByPolicy(String title, RoleFamily family, FamilyRule rule) {
        Explanation explanation = classifier.explain(title);

        assertThat(explanation.family().roleFamily()).as(explanation.summary()).isEqualTo(family);
        assertThat(explanation.family().rule()).as(explanation.summary()).isEqualTo(rule);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            OTHER    | Mechanical Engineer ; Engineer, Mechanical ; Engineer - Mechanical ; Engineer for Mechanical Systems
            SOFTWARE | Backend Engineer ; Engineer, Backend ; Engineer - Backend ; Engineer for Backend Systems
            OTHER    | Technical Recruiter ; Recruiter, Technical ; Recruiter - Software Engineering
            AI_ML    | Machine Learning Engineer ; Engineer, Machine Learning ; Engineer - Machine Learning
            """)
    void equivalentTitlesShareAFamily(RoleFamily family, String titles) {
        Arrays.stream(titles.split(";")).map(String::strip).forEach(title ->
                assertThat(classifier.classify(title).roleFamily()).as(title).isEqualTo(family));
    }

    @ParameterizedTest(name = "{0} -> \"{1}\"")
    @CsvSource(delimiter = '|', textBlock = """
            Manager, Machine Learning Engineering, Checkout | machine learning engineering
            Backend Test Engineer                           | backend
            Electrical Test Engineer                        | electrical
            Staff Software Engineer, Security Engineering   | security engineer
            Machine Learning Recruiting Lead                | recruiting
            """)
    void explanationQuotesTheDecidingWords(String title, String evidence) {
        assertThat(classifier.explain(title).family().evidence()).isEqualTo(evidence);
    }

    @Test
    void programmeTitlesWithoutAnOccupationQuoteTheirSignal() {
        assertThat(classifier.explain("Staff Software Engineering, Backend").family().evidence())
                .isEqualTo("software engineering");
    }
}
