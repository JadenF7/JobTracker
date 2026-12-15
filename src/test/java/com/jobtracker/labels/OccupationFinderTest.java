package com.jobtracker.labels;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class OccupationFinderTest {

    @ParameterizedTest(name = "{0} -> {1} {2}")
    @CsvSource(delimiter = '|', textBlock = """
            technical recruiter, software engineering    | NON_TECH        | recruiter
            software engineer, recruiting platform       | ENGINEER        | engineer
            executive assistant to head of engineering   | NON_TECH        | assistant
            head of engineering                          | MANAGEMENT      | head of
            senior software development engineer in test | ENGINEER        | engineer in test
            member of technical staff                    | STAFF_MEMBER    | member of technical staff
            principal member of data science staff       | STAFF_MEMBER    | member of data science staff
            sr mgr, software engineering                 | MANAGEMENT      | mgr
            quantitative developer intern                | TRAINEE         | intern
            """)
    void findsTheJobNotTheTeam(String title, OccupationKind kind, String head) {
        Occupation occupation = OccupationFinder.find(title).orElseThrow();

        assertThat(occupation.kind()).isEqualTo(kind);
        assertThat(occupation.head()).isEqualTo(head);
    }

    @Test
    void separatesModifiersComplementAndOtherSegments() {
        Occupation occupation = OccupationFinder.find("senior data engineer for payments - remote").orElseThrow();

        assertThat(occupation.modifiers()).isEqualTo("senior data");
        assertThat(occupation.complement()).isEqualTo("for payments");
        assertThat(occupation.otherSegments()).isEqualTo("remote");
    }

    @Test
    void titleWithoutHeadNounHasNoOccupation() {
        assertThat(OccupationFinder.find("staff software engineering, backend")).isEmpty();
    }
}
