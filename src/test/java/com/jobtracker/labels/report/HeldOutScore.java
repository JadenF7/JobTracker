package com.jobtracker.labels.report;

import com.jobtracker.labels.Explanation;
import com.jobtracker.labels.Labels;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

final class HeldOutScore {

    private static final Set<Seniority> EXPERIENCED = EnumSet.of(Seniority.MID, Seniority.SENIOR, Seniority.STAFF_PLUS);
    private static final double Z_95 = 1.96;

    private final List<Scored> rows;
    private final int unlabeled;

    private HeldOutScore(List<Scored> rows, int unlabeled) {
        this.rows = List.copyOf(rows);
        this.unlabeled = unlabeled;
    }

    static HeldOutScore score(Path csv, Function<String, Explanation> classifier) throws IOException {
        List<Scored> scored = new ArrayList<>();
        int unlabeled = 0;
        for (LabelCsv.Row row : LabelCsv.read(csv)) {
            if (row.unlabeled()) {
                unlabeled++;
                continue;
            }
            if (row.family().isEmpty() || row.seniority().isEmpty()) {
                throw new IllegalArgumentException("%s line %d has only one of role_family and seniority"
                        .formatted(csv, row.line()));
            }
            LabeledRow labeled = new LabeledRow(row.id(), row.company(), row.title(),
                    new Labels(row.family().get(), row.seniority().get()));
            scored.add(new Scored(labeled, classifier.apply(labeled.title())));
        }
        if (scored.isEmpty()) {
            throw new IllegalArgumentException(csv + " has no labeled rows yet");
        }
        return new HeldOutScore(scored, unlabeled);
    }

    List<Scored> rows() {
        return rows;
    }

    int labeled() {
        return rows.size();
    }

    int unlabeled() {
        return unlabeled;
    }

    int familyCorrect() {
        return (int) rows.stream().filter(Scored::familyCorrect).count();
    }

    int seniorityCorrect() {
        return (int) rows.stream().filter(Scored::seniorityCorrect).count();
    }

    int bothCorrect() {
        return (int) rows.stream().filter(row -> row.familyCorrect() && row.seniorityCorrect()).count();
    }

    List<Scored> techRows() {
        return rows.stream().filter(row -> row.expected().roleFamily() != RoleFamily.OTHER).toList();
    }

    List<Scored> nonTechShown() {
        return rows.stream().filter(row -> row.expected().roleFamily() == RoleFamily.OTHER
                && row.predicted().roleFamily() != RoleFamily.OTHER).toList();
    }

    List<Scored> techHidden() {
        return rows.stream().filter(row -> row.expected().roleFamily() != RoleFamily.OTHER
                && row.predicted().roleFamily() == RoleFamily.OTHER).toList();
    }

    List<Scored> experiencedShownAsEarlyCareer() {
        return techRows().stream().filter(row -> EXPERIENCED.contains(row.expected().seniority())
                && TitleSignals.earlyCareer(row.predicted())).toList();
    }

    List<Scored> earlyCareerMissed() {
        return rows.stream().filter(row -> TitleSignals.earlyCareer(row.expected())
                && !TitleSignals.earlyCareer(row.predicted())).toList();
    }

    Map<RoleFamily, Map<RoleFamily, Integer>> familyConfusion() {
        return confusion(RoleFamily.class, Labels::roleFamily);
    }

    Map<Seniority, Map<Seniority, Integer>> seniorityConfusion() {
        return confusion(Seniority.class, Labels::seniority);
    }

    private <E extends Enum<E>> Map<E, Map<E, Integer>> confusion(Class<E> type, Function<Labels, E> label) {
        Map<E, Map<E, Integer>> matrix = new EnumMap<>(type);
        for (E expected : type.getEnumConstants()) {
            Map<E, Integer> row = new EnumMap<>(type);
            for (E predicted : type.getEnumConstants()) {
                row.put(predicted, 0);
            }
            matrix.put(expected, row);
        }
        for (Scored row : rows) {
            matrix.get(label.apply(row.expected())).merge(label.apply(row.predicted()), 1, Integer::sum);
        }
        return matrix;
    }

    static double[] wilson(int correct, int total) {
        double p = (double) correct / total;
        double denominator = 1 + Z_95 * Z_95 / total;
        double centre = (p + Z_95 * Z_95 / (2.0 * total)) / denominator;
        double margin = Z_95 * Math.sqrt(p * (1 - p) / total + Z_95 * Z_95 / (4.0 * total * total)) / denominator;
        return new double[] {Math.max(0, centre - margin), Math.min(1, centre + margin)};
    }

    String markdown(List<String> sampleInfo, int classifierVersion) {
        StringBuilder md = new StringBuilder("# Held-out score: classifier v" + classifierVersion + "\n\n");
        md.append("Labeled rows: ").append(labeled()).append("  \n");
        md.append("Unlabeled rows skipped: ").append(unlabeled).append("  \n");
        md.append("Reference labels: ").append(labelSource(sampleInfo)).append("\n\n");
        md.append("> These scores measure agreement with the reference labels, not ground truth. The intervals describe "
                + "sampling uncertainty under a binomial approximation. They do not account for labeling errors or for "
                + "how the sample was drawn, and they do not estimate accuracy across all postings.\n\n");
        if (!sampleInfo.isEmpty()) {
            md.append("Sample:\n\n```\n").append(String.join("\n", sampleInfo)).append("\n```\n\n");
        }
        if (sampleInfo.stream().anyMatch(line -> line.strip().equals("mode: DIVERSE_TITLES"))) {
            md.append("This sample favors variety: at most a few postings per company and one per normalized title. "
                    + "It measures how the classifier handles unfamiliar titles, not accuracy across all postings.\n\n");
        }

        md.append("## Accuracy\n\n| Measure | Correct | Accuracy | 95% interval |\n|---|---:|---:|---:|\n");
        accuracy(md, "Role family", familyCorrect(), labeled());
        accuracy(md, "Seniority", seniorityCorrect(), labeled());
        accuracy(md, "Both", bothCorrect(), labeled());
        List<Scored> tech = techRows();
        if (!tech.isEmpty()) {
            accuracy(md, "Seniority, engineering postings only", (int) tech.stream().filter(Scored::seniorityCorrect).count(),
                    tech.size());
        }

        List<Scored> earlyCareer = rows.stream().filter(row -> TitleSignals.earlyCareer(row.expected())).toList();
        if (!earlyCareer.isEmpty()) {
            accuracy(md, "Early-career engineering postings shown as early career",
                    (int) earlyCareer.stream().filter(row -> TitleSignals.earlyCareer(row.predicted())).count(),
                    earlyCareer.size());
        }
        if (earlyCareer.size() < 30) {
            md.append("\nOnly ").append(earlyCareer.size()).append(" labeled postings are early-career engineering jobs, "
                    + "so early-career accuracy is uncertain. A targeted early-career sample would measure it.\n");
        }

        md.append("\n## Errors users would notice\n\n| Error | Count |\n|---|---:|\n");
        md.append("| Non-engineering posting shown in an engineering family | ").append(nonTechShown().size()).append(" |\n");
        md.append("| Engineering posting hidden as Other | ").append(techHidden().size()).append(" |\n");
        md.append("| Experienced posting shown as Intern or Entry | ").append(experiencedShownAsEarlyCareer().size()).append(" |\n");
        md.append("| Intern or Entry posting not shown as early career | ").append(earlyCareerMissed().size()).append(" |\n");

        md.append("\n## Role family by class\n\n| Family | Labeled | Predicted | Precision | Recall |\n|---|---:|---:|---:|---:|\n");
        Map<RoleFamily, Map<RoleFamily, Integer>> families = familyConfusion();
        for (RoleFamily family : RoleFamily.values()) {
            int actual = families.get(family).values().stream().mapToInt(Integer::intValue).sum();
            int predicted = families.values().stream().mapToInt(row -> row.get(family)).sum();
            int hit = families.get(family).get(family);
            md.append("| ").append(family.label()).append(" | ").append(actual).append(" | ").append(predicted)
                    .append(" | ").append(ratio(hit, predicted)).append(" | ").append(ratio(hit, actual)).append(" |\n");
        }
        md.append("\n### Role family confusion (rows: labeled, columns: predicted)\n\n");
        matrix(md, families, RoleFamily.values());
        md.append("\n### Seniority confusion (rows: labeled, columns: predicted)\n\n");
        matrix(md, seniorityConfusion(), Seniority.values());

        md.append("\n## Misses\n\nEvery row where either label differs is in `score-misses.csv`, with the rule that decided.\n");
        return md.toString();
    }

    private static String labelSource(List<String> sampleInfo) {
        return sampleInfo.stream()
                .filter(line -> line.startsWith("label_source:"))
                .map(line -> line.substring("label_source:".length()).strip())
                .findFirst()
                .orElse("not recorded in the sample's .info.txt");
    }

    String missesCsv() {
        StringBuilder csv = new StringBuilder(
                "posting_id,company,title,labeled_family,predicted_family,labeled_seniority,predicted_seniority,reason\n");
        for (Scored row : rows) {
            if (row.familyCorrect() && row.seniorityCorrect()) {
                continue;
            }
            csv.append(row.row().id()).append(',')
                    .append(ReportWriter.csv(row.row().company())).append(',')
                    .append(ReportWriter.csv(row.row().title())).append(',')
                    .append(row.expected().roleFamily()).append(',').append(row.predicted().roleFamily()).append(',')
                    .append(row.expected().seniority()).append(',').append(row.predicted().seniority()).append(',')
                    .append(ReportWriter.csv(row.explanation().summary())).append('\n');
        }
        return csv.toString();
    }

    private static void accuracy(StringBuilder md, String name, int correct, int total) {
        double[] interval = wilson(correct, total);
        md.append("| ").append(name).append(" | ").append(correct).append(" / ").append(total).append(" | ")
                .append(percent((double) correct / total)).append(" | ")
                .append(percent(interval[0])).append(" to ").append(percent(interval[1])).append(" |\n");
    }

    private static <E extends Enum<E>> void matrix(StringBuilder md, Map<E, Map<E, Integer>> matrix, E[] values) {
        md.append("| |");
        for (E value : values) {
            md.append(' ').append(value.name()).append(" |");
        }
        md.append("\n|---|");
        md.append("---:|".repeat(values.length)).append('\n');
        for (E expected : values) {
            md.append("| ").append(expected.name()).append(" |");
            for (E predicted : values) {
                md.append(' ').append(matrix.get(expected).get(predicted)).append(" |");
            }
            md.append('\n');
        }
    }

    private static String ratio(int part, int whole) {
        return whole == 0 ? "–" : percent((double) part / whole);
    }

    private static String percent(double value) {
        return "%.1f%%".formatted(value * 100);
    }

    record LabeledRow(long id, String company, String title, Labels expected) {
    }

    record Scored(LabeledRow row, Explanation explanation) {

        Labels expected() {
            return row.expected();
        }

        Labels predicted() {
            return explanation.labels();
        }

        boolean familyCorrect() {
            return expected().roleFamily() == predicted().roleFamily();
        }

        boolean seniorityCorrect() {
            return expected().seniority() == predicted().seniority();
        }
    }
}
