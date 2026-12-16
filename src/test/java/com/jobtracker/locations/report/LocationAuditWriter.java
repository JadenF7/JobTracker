package com.jobtracker.locations.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.jobtracker.locations.report.LocationAudit.count;
import static com.jobtracker.locations.report.LocationAudit.percent;

final class LocationAuditWriter {

    private static final int TOP_SHAPES = 20;
    private static final int TOP_LIST = 25;

    private LocationAuditWriter() {
    }

    static void write(Path dir, LocationAudit audit, Instant generated, int boards, List<String> failures)
            throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("summary.md"), summary(audit, generated, boards, failures));
        Files.writeString(dir.resolve("shapes.csv"), countsCsv("shape", audit.shapes()));
        Files.writeString(dir.resolve("no-country.csv"), countsCsv("location", audit.withoutCountry()));
        Files.writeString(dir.resolve("us-no-state.csv"), countsCsv("location", audit.usWithoutState()));
        Files.writeString(dir.resolve("city-candidates.csv"), "candidate,postings\n"
                + audit.cityCandidates().entrySet().stream().map(e -> csv(e.getKey()) + "," + e.getValue())
                .collect(Collectors.joining("\n", "", "\n")));
        Files.writeString(dir.resolve("disagreements.csv"),
                "source,board_slug,external_id,location,text_countries,provider_countries,ambiguous_code\n"
                + audit.disagreements().stream().map(r -> String.join(",", r.posting().source(),
                        csv(r.posting().boardSlug()), csv(r.posting().externalId()), csv(r.posting().location()),
                        String.join(" ", r.text().countries()), String.join(" ", r.provider().countries()),
                        String.valueOf(r.text().ambiguousCode())))
                .collect(Collectors.joining("\n", "", "\n")));
        Files.writeString(dir.resolve("unmatched.csv"), "source,board_slug,external_id,location,fetch_status\n"
                + audit.unmatched().stream().map(r -> String.join(",", r.posting().source(),
                        csv(r.posting().boardSlug()), csv(r.posting().externalId()), csv(r.posting().location()),
                        audit.fetchStatus(r)))
                .collect(Collectors.joining("\n", "", "\n")));
    }

    static String summary(LocationAudit audit, Instant generated, int boards, List<String> failures) {
        StringBuilder out = new StringBuilder();
        List<LocationAudit.Audited> all = audit.rows();
        out.append("# Location audit\n\n");
        out.append("Generated ").append(generated).append(". Read-only: active postings from the database");
        out.append(audit.providersFetched()
                ? ", plus what each job board's public API sends today for " + boards + " boards"
                + (failures.isEmpty() ? "." : " (" + failures.size() + " failed, listed at the end).")
                : ". Provider metadata was not fetched.");
        out.append("\n\nThe text columns come from a rough probe of the location string, not the resolver PR 29 will")
                .append(" build. \"Signal\" means some source names a country. \"Resolved\" applies the source")
                .append(" order planned for PR 29: Lever and Ashby fields first, Greenhouse text first, and a")
                .append(" provider country settles a two-letter code that is both a US state and a country.")
                .append(" Both size the patterns; neither is a coverage promise or a check of correctness.\n\n");

        out.append("## Coverage by provider\n\n");
        out.append("| | Postings | Distinct strings | Country in text | Country signal (text or provider) |")
                .append(" Country resolved | US postings (resolved) | State in text (US) | State resolved (US) |")
                .append(" Several places in text | Provider lists more places | Matched in live fetch |\n");
        out.append("|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (String source : LocationAudit.sourcesWithAll()) {
            List<LocationAudit.Audited> rows = audit.rows(source);
            long us = count(rows, LocationAudit.Audited::inUs);
            out.append("| ").append(source == null ? "**All**" : source).append(" | ").append(rows.size())
                    .append(" | ").append(rows.stream().map(r -> r.posting().location()).distinct().count())
                    .append(" | ").append(share(rows, LocationAudit.Audited::countryInText))
                    .append(" | ").append(share(rows, LocationAudit.Audited::countrySignal))
                    .append(" | ").append(share(rows, LocationAudit.Audited::resolvedCountry))
                    .append(" | ").append(us)
                    .append(" | ").append(percent(count(rows, r -> r.inUs() && !r.text().usStates().isEmpty()
                            && r.text().countries().contains("US")), us))
                    .append(" | ").append(percent(count(rows, LocationAudit.Audited::hasState), us))
                    .append(" | ").append(share(rows, r -> r.text().places() > 1))
                    .append(" | ").append(share(rows, LocationAudit.Audited::providerAddsPlaces))
                    .append(" | ").append(share(rows, r -> r.provider() != null))
                    .append(" |\n");
        }

        long us = count(all, LocationAudit.Audited::inUs);
        out.append("\n## US postings: state or nationwide\n\n| | Postings | Share of US |\n|---|---|---|\n");
        row(out, "Has a state", count(all, LocationAudit.Audited::hasState), us);
        row(out, "Remote, and the text names only the US (explicitly nationwide)",
                count(all, r -> !r.hasState() && r.nationwideInUs()), us);
        row(out, "**State or explicitly nationwide**",
                count(all, r -> r.hasState() || r.nationwideInUs()), us);
        row(out, "Remote, restricted (\"select locations\", \"only\"…)", count(all, r -> r.inUs() && !r.hasState()
                && r.remote() && r.remoteScope() == LocationAudit.RemoteScope.RESTRICTED), us);
        row(out, "Remote, US known only from provider data", count(all, r -> r.inUs() && !r.hasState()
                && r.remote() && r.remoteScope() == LocationAudit.RemoteScope.PROVIDER_COUNTRY_ONLY), us);
        row(out, "Not remote, country only (\"United States\")", count(all, r -> r.inUs() && !r.hasState()
                && !r.remote() && r.text().cities().isEmpty()), us);
        row(out, "City with no state (\"Chicago, United States\")", count(all, r -> r.inUs() && !r.hasState()
                && !r.text().cities().isEmpty()), us);

        out.append("\n## Why postings have no resolved country\n\n");
        long missing = count(all, r -> !r.resolvedCountry());
        out.append("| Reason | Postings | Share of all |\n|---|---|---|\n");
        row(out, "City candidate only (an unrecognized word, often a city)",
                count(all, r -> !r.resolvedCountry() && r.text().cityOnly()), all.size());
        row(out, "Region only (EMEA, APAC, Europe…)", count(all, r -> !r.resolvedCountry()
                && !r.text().regions().isEmpty() && r.text().cities().isEmpty()), all.size());
        row(out, "Worldwide", count(all, r -> !r.resolvedCountry() && r.text().worldwide()
                && r.text().cities().isEmpty() && r.text().regions().isEmpty()), all.size());
        row(out, "Placeholder (N/A, TBD, Location…)", count(all, r -> !r.resolvedCountry()
                && r.text().placeholder() && r.text().empty()), all.size());
        row(out, "Only a workplace word (Remote, Hybrid) or blank", count(all, r -> !r.resolvedCountry()
                && r.text().empty() && !r.text().placeholder()), all.size());
        row(out, "**Total without a resolved country**", missing, all.size());

        out.append("\nThe most common city candidates, if each were a real city, would cover: top 25 → ")
                .append(audit.postingsCoveredByTopCandidates(25)).append(" postings, top 50 → ")
                .append(audit.postingsCoveredByTopCandidates(50)).append(" (of ")
                .append(count(all, r -> !r.resolvedCountry() && r.text().cityOnly()))
                .append("). Not every candidate is a city: review `city-candidates.csv` before sizing a table.\n");

        out.append("\n## Remote\n\nEach remote posting (flag or text) is in exactly one row.\n\n")
                .append("| Scope | Postings | Share of remote |\n|---|---|---|\n");
        Map<LocationAudit.RemoteScope, Long> scopes = audit.remoteScopes();
        long remote = count(all, LocationAudit.Audited::remote);
        scopes.forEach((scope, n) -> row(out, scope.name(), n, remote));
        row(out, "**Total**", scopes.values().stream().mapToLong(Long::longValue).sum(), remote);
        out.append("\n\"Hybrid\" appears in the text of ").append(count(all, r -> r.text().hybrid()))
                .append(" postings, which the current remote flag cannot express.\n");

        if (audit.providersFetched()) {
            out.append("\n## Workplace type sent by providers\n\n| Provider | Workplace types |\n|---|---|\n");
            for (String source : LocationAudit.SOURCES) {
                Map<String, Long> workplaces = audit.workplaces(source);
                out.append("| ").append(source).append(" | ").append(workplaces.isEmpty() ? "not sent"
                        : workplaces.entrySet().stream().map(e -> e.getKey() + " " + e.getValue())
                        .collect(Collectors.joining(", "))).append(" |\n");
            }
            long ambiguous = audit.disagreements().stream().filter(r -> r.text().ambiguousCode()).count();
            out.append("\nText and provider name different countries for ").append(audit.disagreements().size())
                    .append(" postings. ").append(ambiguous).append(" of them use a two-letter code that is both a")
                    .append(" US state and a country (DE, IN, CA…), as in \"Munich (DE)\". See `disagreements.csv`.\n");
            List<LocationAudit.Audited> unmatched = audit.unmatched();
            out.append("\n").append(unmatched.size()).append(" stored postings were not in the live provider data (")
                    .append(count(unmatched, r -> audit.fetchStatus(r).equals("board failed")))
                    .append(" because their board failed). They may have closed, been unlisted, or have no")
                    .append(" provider metadata (a Greenhouse job with no office). See `unmatched.csv`.\n");
        }

        out.append("\n## Most common formats\n\n| Shape | Postings | Distinct strings | Most common example |\n")
                .append("|---|---|---|---|\n");
        audit.shapes().entrySet().stream().limit(TOP_SHAPES).forEach(e -> out.append("| ").append(e.getKey())
                .append(" | ").append(e.getValue().postings()).append(" | ").append(e.getValue().distinct())
                .append(" | ").append(md(e.getValue().example())).append(" |\n"));
        out.append("\nAll shapes are in `shapes.csv`.\n");

        list(out, "Most common US strings with no state", audit.usWithoutState(), "us-no-state.csv");
        list(out, "Most common strings with no resolved country", audit.withoutCountry(), "no-country.csv");

        if (!failures.isEmpty()) {
            out.append("\n## Boards that failed to fetch\n\n");
            failures.forEach(f -> out.append("- ").append(f).append('\n'));
        }
        return out.toString();
    }

    private static void list(StringBuilder out, String title, Map<String, LocationAudit.Count> counts, String file) {
        out.append("\n## ").append(title).append("\n\n| Location | Postings |\n|---|---|\n");
        counts.entrySet().stream().limit(TOP_LIST).forEach(e -> out.append("| ").append(md(e.getKey()))
                .append(" | ").append(e.getValue().postings()).append(" |\n"));
        out.append("\nAll of them are in `").append(file).append("`.\n");
    }

    private static String share(List<LocationAudit.Audited> rows, Predicate<LocationAudit.Audited> test) {
        return percent(count(rows, test), rows.size());
    }

    private static void row(StringBuilder out, String label, long count, long whole) {
        out.append("| ").append(label).append(" | ").append(count).append(" | ").append(percent(count, whole))
                .append(" |\n");
    }

    private static String countsCsv(String header, Map<String, LocationAudit.Count> counts) {
        return header + ",postings,distinct_strings,example\n" + counts.entrySet().stream()
                .map(e -> csv(e.getKey()) + "," + e.getValue().postings() + "," + e.getValue().distinct() + ","
                        + csv(e.getValue().example()))
                .collect(Collectors.joining("\n", "", "\n"));
    }

    static String csv(String value) {
        String text = value == null ? "" : value.replace("\r", " ").replace("\n", " ");
        return text.matches(".*[,\"].*") ? "\"" + text.replace("\"", "\"\"") + "\"" : text;
    }

    private static String md(String value) {
        return value.replace("|", "\\|").replace("\n", " ");
    }
}
