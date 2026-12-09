package com.jobtracker.labels;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TitleClassifierTest {

    private static final double MIN_ROLE_ACCURACY = 0.95;
    private static final double MIN_LEVEL_ACCURACY = 0.90;

    private final TitleClassifier classifier = new TitleClassifier();

    @ParameterizedTest(name = "{0} -> {1}, {2}")
    @CsvSource(delimiter = '|', textBlock = """
            Sales Engineer                                 | OTHER                  | NOT_STATED
            Enterprise Sales Engineer - Germany            | OTHER                  | NOT_STATED
            Solutions Engineer, Perth                      | OTHER                  | NOT_STATED
            Senior Solutions Architect                     | OTHER                  | SENIOR
            Technical Program Manager - Security           | OTHER                  | NOT_STATED
            Technical Program Manager, Developer Velocity  | OTHER                  | NOT_STATED
            Sales Engineer, Developer Platform             | OTHER                  | NOT_STATED
            Senior Specialist Solutions Architect (AI/ML)  | OTHER                  | SENIOR
            Community Engineer, AI & Developer Experience  | OTHER                  | NOT_STATED
            Engineering Manager, Enterprise Security       | ENGINEERING_MANAGEMENT | NOT_STATED
            Software Engineering Manager - Alarms          | ENGINEERING_MANAGEMENT | NOT_STATED
            Director, Solutions Engineering, EMEA          | OTHER                  | NOT_STATED
            Security Software Engineer                     | SECURITY               | NOT_STATED
            Senior Security Engineer, Detection and Response | SECURITY             | SENIOR
            Software Engineer II, Backend                  | SOFTWARE               | MID
            Software Engineer I, Commerce                  | SOFTWARE               | ENTRY
            Staff ML Engineer                              | AI_ML                  | STAFF_PLUS
            Principal Machine Learning Platform Engineer   | AI_ML                  | STAFF_PLUS
            Software Engineer Intern (2027)                | SOFTWARE               | INTERN
            Software Engineer, New Grad - Query Engines    | SOFTWARE               | ENTRY
            Data Scientist II, Marketing Analytics         | DATA                   | MID
            Senior Site Reliability Engineer (Auth0)       | INFRASTRUCTURE         | SENIOR
            Staff Engineer, Support Experiences            | SOFTWARE               | STAFF_PLUS
            Electrical Engineer, Robotics                  | OTHER                  | NOT_STATED
            Senior Staff Software Engineer, Native Mobile  | SOFTWARE               | STAFF_PLUS
            Senior/Staff Software Engineer, Search         | SOFTWARE               | SENIOR
            Member of Technical Staff, RL Team             | AI_ML                  | NOT_STATED
            (New Grad) Account Development Representative II | OTHER                | ENTRY
            Lead Generation Strategy and Operations        | OTHER                  | NOT_STATED
            Engineering Manager, Cooperative Systems       | ENGINEERING_MANAGEMENT | NOT_STATED
            """)
    void labelsTrickyTitles(String title, RoleFamily roleFamily, Seniority seniority) {
        assertThat(classifier.classify(title)).isEqualTo(new Labels(roleFamily, seniority));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void missingTitleIsOtherAndNotStated(String title) {
        assertThat(classifier.classify(title)).isEqualTo(new Labels(RoleFamily.OTHER, Seniority.NOT_STATED));
    }

    @Test
    void meetsAccuracyGoalsOnHandLabelledTitles() throws IOException {
        List<LabelledTitle> titles = readLabelledTitles();
        List<String> roleMisses = new ArrayList<>();
        List<String> levelMisses = new ArrayList<>();
        int stated = 0;
        int levelCorrectWhereStated = 0;

        for (LabelledTitle expected : titles) {
            Labels actual = classifier.classify(expected.title());
            if (actual.roleFamily() != expected.roleFamily()) {
                roleMisses.add(miss(expected.title(), expected.roleFamily(), actual.roleFamily()));
            }
            if (actual.seniority() != expected.seniority()) {
                levelMisses.add(miss(expected.title(), expected.seniority(), actual.seniority()));
            }
            if (expected.seniority() != Seniority.NOT_STATED) {
                stated++;
                if (actual.seniority() == expected.seniority()) {
                    levelCorrectWhereStated++;
                }
            }
        }

        double roleAccuracy = 1 - (double) roleMisses.size() / titles.size();
        double levelAccuracy = (double) levelCorrectWhereStated / stated;
        String report = """
                Role:  %.1f%% of %d titles (goal %.0f%%)
                Level: %.1f%% of %d titles that state one (goal %.0f%%)
                Role misses:
                %s
                Level misses (all titles):
                %s""".formatted(
                roleAccuracy * 100, titles.size(), MIN_ROLE_ACCURACY * 100,
                levelAccuracy * 100, stated, MIN_LEVEL_ACCURACY * 100,
                String.join("\n", roleMisses), String.join("\n", levelMisses));
        System.out.println(report);

        assertThat(roleAccuracy).as(report).isGreaterThanOrEqualTo(MIN_ROLE_ACCURACY);
        assertThat(levelAccuracy).as(report).isGreaterThanOrEqualTo(MIN_LEVEL_ACCURACY);
    }

    private static String miss(String title, Enum<?> expected, Enum<?> actual) {
        return "  %s: expected %s, got %s".formatted(title, expected, actual);
    }

    private static List<LabelledTitle> readLabelledTitles() throws IOException {
        try (InputStream in = TitleClassifierTest.class.getResourceAsStream("/labels/titles.csv");
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return reader.lines().skip(1).filter(line -> !line.isBlank()).map(LabelledTitle::parse).toList();
        }
    }

    private record LabelledTitle(String title, RoleFamily roleFamily, Seniority seniority) {

        static LabelledTitle parse(String line) {
            int split = line.lastIndexOf(',', line.lastIndexOf(',') - 1);
            String title = line.substring(0, split);
            if (title.startsWith("\"") && title.endsWith("\"")) {
                title = title.substring(1, title.length() - 1);
            }
            String[] labels = line.substring(split + 1).split(",");
            return new LabelledTitle(title, RoleFamily.valueOf(labels[0]), Seniority.valueOf(labels[1]));
        }
    }
}
