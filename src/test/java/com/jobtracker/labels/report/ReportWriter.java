package com.jobtracker.labels.report;

import com.jobtracker.labels.Labels;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

final class ReportWriter {

    private static final int EXAMPLES = 5;
    private static final int FLAG_EXAMPLES = 25;

    private ReportWriter() {
    }

    static void write(Path directory, LabelComparison comparison, List<SearchImpact> impacts, int candidateVersion,
                      Instant generatedAt) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("changes.csv"), changesCsv(comparison, candidateVersion));
        Files.writeString(directory.resolve("summary.md"),
                summary(comparison, impacts, candidateVersion, generatedAt));
    }

    static Path writeSample(Path file, List<PostingRow> sample, List<String> metadata) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        StringBuilder csv = new StringBuilder("posting_id,company,title,role_family,seniority,notes\n");
        for (PostingRow posting : sample) {
            csv.append(posting.id()).append(',').append(csv(posting.company())).append(',')
                    .append(csv(posting.title())).append(",,,\n");
        }
        Path info = file.resolveSibling(file.getFileName().toString().replaceFirst("\\.csv$", "") + ".info.txt");
        if (Files.exists(info)) {
            throw new FileAlreadyExistsException(info.toString());
        }
        Files.writeString(file, csv, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        Files.writeString(info, String.join("\n", metadata) + "\n", StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE);
        return file;
    }

    static String changesCsv(LabelComparison comparison, int candidateVersion) {
        StringBuilder csv = new StringBuilder("posting_id,company,title,stored_version,candidate_version,"
                + "stored_family,new_family,stored_seniority,new_seniority,flags,reason\n");
        for (LabelChange change : comparison.changes()) {
            PostingRow posting = change.posting();
            csv.append(posting.id()).append(',')
                    .append(csv(posting.company())).append(',')
                    .append(csv(posting.title())).append(',')
                    .append(posting.classifierVersion()).append(',')
                    .append(candidateVersion).append(',')
                    .append(posting.stored().roleFamily()).append(',')
                    .append(change.candidate().roleFamily()).append(',')
                    .append(posting.stored().seniority()).append(',')
                    .append(change.candidate().seniority()).append(',')
                    .append(change.flags().stream().map(Enum::name).collect(Collectors.joining(" "))).append(',')
                    .append(csv(change.reason()))
                    .append('\n');
        }
        return csv.toString();
    }

    static String summary(LabelComparison comparison, List<SearchImpact> impacts, int candidateVersion,
                          Instant generatedAt) {
        List<LabelChange> changes = comparison.changes();
        LabelComparison.Window window = comparison.recentWindow();
        StringBuilder md = new StringBuilder("# Label comparison: stored labels vs classifier v")
                .append(candidateVersion).append("\n\n");
        md.append("Generated: ").append(generatedAt).append("  \n");
        md.append("Active postings compared: ").append(comparison.compared()).append("  \n");
        md.append("Stored classifier versions: ").append(versions(comparison)).append("  \n");
        md.append("Postings with any change: ").append(changes.size()).append("  \n");
        md.append("Family changed: ").append(changes.stream().filter(LabelChange::familyChanged).count()).append("  \n");
        md.append("Seniority changed: ").append(changes.stream().filter(LabelChange::seniorityChanged).count())
                .append("\n\n");
        if (comparison.storedVersions().size() > 1) {
            md.append("> **Warning:** the stored labels come from more than one classifier version, so this "
                    + "compares against the current database state, not one consistent baseline.\n\n");
        }

        md.append("## Audit of suspicious labels\n\n")
                .append("Counts every active posting, changed or not. These are heuristics for review, "
                        + "not confirmed errors.\n\n")
                .append("| Check | Stored | Candidate | Resolved | Introduced |\n|---|---:|---:|---:|---:|\n");
        List<LabelComparison.Audit> audits = comparison.audit();
        for (LabelComparison.Audit audit : audits) {
            md.append("| ").append(audit.suspicion()).append(" | ").append(audit.stored()).append(" | ")
                    .append(audit.candidate()).append(" | ").append(audit.resolved()).append(" | ")
                    .append(audit.introduced().size()).append(" |\n");
        }
        md.append('\n');
        for (LabelComparison.Audit audit : audits) {
            if (!audit.introduced().isEmpty()) {
                md.append("### Introduced: ").append(audit.suspicion()).append("\n\n")
                        .append(audit.suspicion().description()).append(".\n\n");
                audit.introduced().stream().limit(FLAG_EXAMPLES)
                        .forEach(posting -> md.append(line(posting, comparison.candidateFor(posting))));
                md.append('\n');
            }
        }

        md.append("## Flagged changes\n\n")
                .append("Flags mark changes worth reviewing. A flag does not mean the new label is wrong.\n\n");
        for (Map.Entry<Flag, List<LabelChange>> entry : comparison.flagged().entrySet()) {
            md.append("### ").append(entry.getKey()).append(" (").append(entry.getValue().size()).append(")\n\n")
                    .append(entry.getKey().description()).append(".\n\n");
            entry.getValue().stream().limit(FLAG_EXAMPLES)
                    .forEach(change -> md.append(line(change.posting(), change.candidate())));
            md.append('\n');
        }

        md.append("## Family transitions\n\n");
        transitions(md, comparison.familyTransitions());
        md.append("## Seniority transitions (postings in a tech family before or after)\n\n");
        transitions(md, comparison.seniorityTransitions());

        md.append("## Search impact\n\n")
                .append("Matches among active postings now. The recent columns count active postings first seen from ")
                .append(window.from()).append(" to ").append(window.to())
                .append(" (the 7 days before the newest posting). This is not an alert simulation: it ignores "
                        + "watermarks, subscription and company start times, deduplication, digests, email caps "
                        + "and postings that have since closed.\n\n")
                .append("| Search | Before | After | Entered | Left | Recent before | Recent after "
                        + "| Recent entered | Recent left |\n")
                .append("|---|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        for (SearchImpact impact : impacts) {
            md.append("| ").append(impact.name()).append(" | ").append(impact.before()).append(" | ")
                    .append(impact.after()).append(" | ").append(impact.entered()).append(" | ")
                    .append(impact.left()).append(" | ").append(impact.recentBefore()).append(" | ")
                    .append(impact.recentAfter()).append(" | ").append(impact.recentEntered()).append(" | ")
                    .append(impact.recentLeft()).append(" |\n");
        }
        return md.toString();
    }

    private static void transitions(StringBuilder md, List<LabelComparison.Transition> transitions) {
        if (transitions.isEmpty()) {
            md.append("None.\n\n");
            return;
        }
        md.append("| Transition | Count | Examples |\n|---|---:|---|\n");
        for (LabelComparison.Transition transition : transitions) {
            List<String> examples = new ArrayList<>();
            transition.changes().stream().limit(EXAMPLES)
                    .forEach(change -> examples.add(cell(change.posting().title())));
            md.append("| ").append(transition.name()).append(" | ").append(transition.changes().size())
                    .append(" | ").append(String.join("; ", examples)).append(" |\n");
        }
        md.append('\n');
    }

    private static String versions(LabelComparison comparison) {
        Map<Integer, Long> counts = new TreeMap<>(comparison.postings().stream()
                .collect(Collectors.groupingBy(PostingRow::classifierVersion, Collectors.counting())));
        return counts.entrySet().stream().map(e -> "v" + e.getKey() + " × " + e.getValue())
                .collect(Collectors.joining(", "));
    }

    private static String line(PostingRow posting, Labels candidate) {
        return "- " + posting.id() + " · " + cell(posting.company()) + " · " + cell(posting.title()) + " · "
                + posting.stored().roleFamily() + "/" + posting.stored().seniority() + " → "
                + candidate.roleFamily() + "/" + candidate.seniority() + "\n";
    }

    private static String cell(String text) {
        return text.replace("|", "\\|").replace("\n", " ");
    }

    private static String csv(String text) {
        if (text == null) {
            return "";
        }
        return text.chars().anyMatch(c -> c == ',' || c == '"' || c == '\n' || c == '\r')
                ? "\"" + text.replace("\"", "\"\"") + "\""
                : text;
    }
}
