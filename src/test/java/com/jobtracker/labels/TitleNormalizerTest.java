package com.jobtracker.labels;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class TitleNormalizerTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', textBlock = """
            Software Engineer Ⅰ              | software engineer i
            Staff  SWE – Payments            | staff software engineer - payments
            Sr SW Eng                        | sr software engineer
            BackendEngineer                  | backend engineer
            Software Dev Engineer            | software development engineer
            Software Dev II                  | software developer ii
            Senior Software Dev              | senior software developer
            Software Dev Intern              | software developer intern
            """)
    void normalizesSpellingVariants(String title, String expected) {
        assertThat(TitleNormalizer.normalize(title)).isEqualTo(expected);
    }
}
