package com.jobtracker.labels.report;

import com.jobtracker.labels.RoleFamily;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

final class LabelAgreement {

    private final List<Pair> pairs;

    private LabelAgreement(List<Pair> pairs) {
        this.pairs = List.copyOf(pairs);
    }

    static LabelAgreement compare(Path check, Path reference) throws IOException {
        Map<Long, LabelCsv.Row> references = LabelCsv.read(reference).stream()
                .collect(Collectors.toMap(LabelCsv.Row::id, Function.identity()));
        List<Pair> pairs = new ArrayList<>();
        for (LabelCsv.Row row : LabelCsv.read(check)) {
            LabelCsv.Row match = references.get(row.id());
            if (match == null) {
                throw new IllegalArgumentException("%s line %d posting_id %d is not in %s"
                        .formatted(check, row.line(), row.id(), reference));
            }
            if (!match.title().equals(row.title()) || !match.company().equals(row.company())) {
                throw new IllegalArgumentException("%s line %d posting_id %d has a different company or title in %s"
                        .formatted(check, row.line(), row.id(), reference));
            }
            pairs.add(new Pair(row, match));
        }
        if (pairs.isEmpty()) {
            throw new IllegalArgumentException(check + " has no rows");
        }
        return new LabelAgreement(pairs);
    }

    List<Pair> pairs() {
        return pairs;
    }

    Count family() {
        return count(Pair::familyCompared, Pair::familyAgrees);
    }

    Count engineeringOrOther() {
        return count(Pair::familyCompared,
                pair -> (pair.check().family().get() == RoleFamily.OTHER) == (pair.reference().family().get() == RoleFamily.OTHER));
    }

    Count seniority() {
        return count(Pair::seniorityCompared, Pair::seniorityAgrees);
    }

    int familyUndecided() {
        return (int) pairs.stream().filter(pair -> pair.check().family().isEmpty()).count();
    }

    int seniorityUndecided() {
        return (int) pairs.stream().filter(pair -> pair.check().seniority().isEmpty()).count();
    }

    int referenceMissing() {
        return (int) pairs.stream().filter(pair -> pair.reference().unlabeled()).count();
    }

    List<Pair> disagreements() {
        return pairs.stream()
                .filter(pair -> pair.familyCompared() && !pair.familyAgrees()
                        || pair.seniorityCompared() && !pair.seniorityAgrees())
                .toList();
    }

    private Count count(Predicate<Pair> compared, Predicate<Pair> agrees) {
        List<Pair> both = pairs.stream().filter(compared).toList();
        return new Count((int) both.stream().filter(agrees).count(), both.size());
    }

    String markdown(Path check, Path reference) {
        StringBuilder md = new StringBuilder("# Label agreement\n\n");
        md.append("Checked labels: `").append(check.getFileName()).append("`  \n");
        md.append("Reference labels: `").append(reference.getFileName()).append("`  \n");
        md.append("Rows: ").append(pairs.size()).append("\n\n");
        md.append("> This compares two sets of labels with each other. It says how far the reference labels can be "
                + "trusted, not how accurate the classifier is. Each label is compared only where both files have it.\n\n");
        md.append("| Measure | Agree | Rate | 95% interval |\n|---|---:|---:|---:|\n");
        row(md, "Exact role family", family());
        row(md, "Engineering vs Other", engineeringOrOther());
        row(md, "Exact seniority", seniority());
        md.append("\n| Not compared | Rows |\n|---|---:|\n");
        md.append("| Role family left blank in the checked file | ").append(familyUndecided()).append(" |\n");
        md.append("| Seniority left blank in the checked file | ").append(seniorityUndecided()).append(" |\n");
        md.append("| Unlabeled in the reference file | ").append(referenceMissing()).append(" |\n");
        md.append("\nEvery disagreement is in `agreement-disagreements.csv`.\n");
        return md.toString();
    }

    String disagreementsCsv() {
        StringBuilder csv = new StringBuilder(
                "posting_id,company,title,checked_family,reference_family,checked_seniority,reference_seniority,notes\n");
        for (Pair pair : disagreements()) {
            LabelCsv.Row row = pair.check();
            csv.append(row.id()).append(',')
                    .append(ReportWriter.csv(row.company())).append(',')
                    .append(ReportWriter.csv(row.title())).append(',')
                    .append(text(row.family())).append(',').append(text(pair.reference().family())).append(',')
                    .append(text(row.seniority())).append(',').append(text(pair.reference().seniority())).append(',')
                    .append(ReportWriter.csv(row.notes())).append('\n');
        }
        return csv.toString();
    }

    private static void row(StringBuilder md, String name, Count count) {
        md.append("| ").append(name).append(" | ").append(count.agree()).append(" / ").append(count.total()).append(" | ");
        if (count.total() == 0) {
            md.append("– | – |\n");
            return;
        }
        double[] interval = HeldOutScore.wilson(count.agree(), count.total());
        md.append(percent((double) count.agree() / count.total())).append(" | ")
                .append(percent(interval[0])).append(" to ").append(percent(interval[1])).append(" |\n");
    }

    private static String percent(double value) {
        return "%.1f%%".formatted(value * 100);
    }

    private static String text(Optional<? extends Enum<?>> label) {
        return label.map(Enum::name).orElse("");
    }

    record Count(int agree, int total) {
    }

    record Pair(LabelCsv.Row check, LabelCsv.Row reference) {

        boolean familyCompared() {
            return check.family().isPresent() && reference.family().isPresent();
        }

        boolean seniorityCompared() {
            return check.seniority().isPresent() && reference.seniority().isPresent();
        }

        boolean familyAgrees() {
            return check.family().equals(reference.family());
        }

        boolean seniorityAgrees() {
            return check.seniority().equals(reference.seniority());
        }
    }
}
