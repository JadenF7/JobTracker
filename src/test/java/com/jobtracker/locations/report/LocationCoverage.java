package com.jobtracker.locations.report;

import com.jobtracker.locations.LocationResolver;
import com.jobtracker.locations.ProviderData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.jobtracker.locations.report.LocationAudit.percent;

final class LocationCoverage {

    record Place(String country, String region, String city, String source) {

        String label() {
            return country + (region == null ? "" : "-" + region) + (city == null ? "" : " " + city);
        }
    }

    record Stored(long id, String company, String source, String location, String workplace, String remoteScope,
                  List<Place> places, List<String> unresolved) {

        Stored(long id, String company, String source, String location, String workplace, String remoteScope,
               List<Place> places) {
            this(id, company, source, location, workplace, remoteScope, places,
                    LocationResolver.resolve(location, ProviderData.none()).unresolved());
        }

        boolean listsSeveral() {
            return places.size() + unresolved.size() > 1;
        }

        boolean hasCountry() {
            return !places.isEmpty();
        }

        boolean inUs() {
            return places.stream().anyMatch(p -> p.country().equals("US"));
        }

        boolean hasUsState() {
            return places.stream().anyMatch(p -> p.country().equals("US") && p.region() != null);
        }

        boolean nationwide() {
            return "NATIONWIDE".equals(remoteScope);
        }

        boolean remote() {
            return "REMOTE".equals(workplace);
        }
    }

    record Gate(String name, double actual, double threshold, boolean atLeast) {

        boolean passes() {
            return atLeast ? actual >= threshold : actual <= threshold;
        }
    }

    static final double COUNTRY = 97.0;
    static final double STATE_OR_NATIONWIDE = 95.0;
    static final double UNKNOWN_REMOTE = 1.0;

    private final List<Stored> rows;

    LocationCoverage(List<Stored> rows) {
        this.rows = List.copyOf(rows);
    }

    List<Gate> gates() {
        long us = count(Stored::inUs);
        long remote = count(Stored::remote);
        return List.of(
                new Gate("Postings with a country", share(count(Stored::hasCountry), rows.size()), COUNTRY, true),
                new Gate("US postings with a state or explicitly nationwide",
                        share(count(r -> r.inUs() && (r.hasUsState() || r.nationwide())), us), STATE_OR_NATIONWIDE,
                        true),
                new Gate("Remote postings with unknown scope",
                        share(count(r -> r.remote() && "UNKNOWN".equals(r.remoteScope())), remote), UNKNOWN_REMOTE,
                        false));
    }

    String summary() {
        StringBuilder out = new StringBuilder("# Location coverage\n\n");
        out.append("Stored resolutions for ").append(rows.size()).append(" active postings.\n\n");
        out.append("## Gate after Milestone B\n\n| Check | Now | Needs | Result |\n|---|---|---|---|\n");
        for (Gate gate : gates()) {
            out.append(String.format(java.util.Locale.ROOT, "| %s | %.1f%% | %s %.1f%% | %s |%n", gate.name(),
                    gate.actual(), gate.atLeast() ? "≥" : "≤", gate.threshold(), gate.passes() ? "pass" : "FAIL"));
        }
        List<Stored> several = rows.stream().filter(Stored::listsSeveral).toList();
        long partial = several.stream().filter(r -> !r.unresolved().isEmpty()).count();
        out.append(String.format(java.util.Locale.ROOT,
                "%nOf %d postings that list several places, %d (%s) have every place resolved; %d leave at least"
                        + " one out. `partial-locations.csv` counts the names left out.%n",
                several.size(), several.size() - partial, percent(several.size() - partial, several.size()),
                partial));
        out.append("\nCorrectness is checked by hand in `hand-check.csv`.\n");

        out.append("\n## By provider\n\n| Provider | Postings | With a country | US with a state or nationwide |")
                .append(" Several places |\n|---|---|---|---|---|\n");
        for (String source : LocationAudit.SOURCES) {
            List<Stored> subset = rows.stream().filter(r -> r.source().equals(source)).toList();
            long us = subset.stream().filter(Stored::inUs).count();
            out.append("| ").append(source).append(" | ").append(subset.size())
                    .append(" | ").append(percent(subset.stream().filter(Stored::hasCountry).count(), subset.size()))
                    .append(" | ").append(percent(subset.stream().filter(r -> r.inUs()
                            && (r.hasUsState() || r.nationwide())).count(), us))
                    .append(" | ").append(percent(subset.stream().filter(r -> r.places().size() > 1).count(),
                            subset.size()))
                    .append(" |\n");
        }
        table(out, "Workplace", "Postings", tally(rows, Stored::workplace));
        table(out, "Remote scope (remote postings)", "Postings", tally(rows.stream().filter(Stored::remote).toList(),
                Stored::remoteScope));
        table(out, "Where each stored place came from", "Places", tally(rows.stream()
                .flatMap(r -> r.places().stream()).toList(), Place::source));
        return out.toString();
    }

    String handCheckCsv(int size, long seed) {
        List<Stored> shuffled = new ArrayList<>(rows);
        shuffled.sort(Comparator.comparingLong(Stored::id));
        Collections.shuffle(shuffled, new Random(seed));
        StringBuilder csv = new StringBuilder(
                "posting_id,company,location,resolved,workplace,remote_scope,country_ok,state_ok,nationwide_ok,notes\n");
        for (Stored row : shuffled.subList(0, Math.min(size, shuffled.size()))) {
            csv.append(row.id()).append(',').append(LocationAuditWriter.csv(row.company())).append(',')
                    .append(LocationAuditWriter.csv(row.location())).append(',')
                    .append(LocationAuditWriter.csv(row.places().stream().map(Place::label)
                            .collect(Collectors.joining("; ")))).append(',')
                    .append(row.workplace()).append(',').append(row.remoteScope() == null ? "" : row.remoteScope())
                    .append(",,,,\n");
        }
        return csv.toString();
    }

    private long count(Predicate<Stored> test) {
        return rows.stream().filter(test).count();
    }

    private static double share(long part, long whole) {
        return whole == 0 ? 0 : 100.0 * part / whole;
    }

    private static <T> Map<String, Long> tally(List<T> items, java.util.function.Function<T, String> key) {
        return items.stream().collect(Collectors.groupingBy(i -> String.valueOf(key.apply(i)), TreeMap::new,
                Collectors.counting()));
    }

    String partialCsv() {
        Map<String, Long> names = rows.stream().filter(Stored::listsSeveral)
                .flatMap(r -> r.unresolved().stream()).collect(Collectors.groupingBy(n -> n, Collectors.counting()));
        StringBuilder csv = new StringBuilder("unresolved_place,postings\n");
        names.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> csv.append(LocationAuditWriter.csv(e.getKey())).append(',').append(e.getValue())
                        .append('\n'));
        return csv.toString();
    }

    private static void table(StringBuilder out, String title, String unit, Map<String, Long> counts) {
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        out.append("\n## ").append(title).append("\n\n| | ").append(unit).append(" | Share |\n|---|---|---|\n");
        counts.forEach((key, n) -> out.append("| ").append(key).append(" | ").append(n).append(" | ")
                .append(percent(n, total)).append(" |\n"));
    }
}
