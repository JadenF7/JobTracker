package com.jobtracker.locations.report;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class LocationAudit {

    enum RemoteScope { WORLDWIDE, RESTRICTED, STATE, CITY, NATIONWIDE, PROVIDER_COUNTRY_ONLY, REGION, UNKNOWN }

    record Posting(String source, String boardSlug, String externalId, String location, boolean remote) {

        ProviderLocations.Board board() {
            return new ProviderLocations.Board(source, boardSlug);
        }
    }

    private static final Pattern RESTRICTED = Pattern.compile(
            "\\b(?:select|selected|only|eligible|certain|specific|limited|approved)\\b", Pattern.CASE_INSENSITIVE);

    record Audited(Posting posting, LocationText.Reading text, ProviderLocations.Found provider) {

        boolean providerHasCountry() {
            return provider != null && provider.hasCountry();
        }

        boolean countryInText() {
            return text.hasCountry();
        }

        boolean countrySignal() {
            return text.hasCountry() || providerHasCountry();
        }

        boolean providerFirst() {
            return !posting.source().equals("GREENHOUSE")
                    || (text.ambiguousCode() && providerHasCountry() && !provider.countries().contains("US"));
        }

        Set<String> countries() {
            if (providerFirst()) {
                return providerHasCountry() ? provider.countries() : text.countries();
            }
            return text.hasCountry() ? text.countries() : providerHasCountry() ? provider.countries() : Set.of();
        }

        Set<String> usStates() {
            if (!countries().contains("US")) {
                return Set.of();
            }
            Set<String> fromProvider = provider == null || !provider.countries().contains("US")
                    ? Set.of() : provider.usStates();
            Set<String> fromText = text.countries().contains("US") ? text.usStates() : Set.of();
            if (providerFirst()) {
                return fromProvider.isEmpty() ? fromText : fromProvider;
            }
            return fromText.isEmpty() ? fromProvider : fromText;
        }

        boolean resolvedCountry() {
            return !countries().isEmpty();
        }

        boolean inUs() {
            return countries().contains("US");
        }

        boolean hasState() {
            return !usStates().isEmpty();
        }

        boolean remote() {
            return posting.remote() || text.remote();
        }

        RemoteScope remoteScope() {
            String location = posting.location() == null ? "" : posting.location();
            if (text.worldwide()) {
                return RemoteScope.WORLDWIDE;
            }
            if (RESTRICTED.matcher(location).find()) {
                return RemoteScope.RESTRICTED;
            }
            if (hasState()) {
                return RemoteScope.STATE;
            }
            if (!text.cities().isEmpty()) {
                return RemoteScope.CITY;
            }
            if (text.hasCountry() && text.regions().isEmpty()) {
                return RemoteScope.NATIONWIDE;
            }
            if (!text.hasCountry() && providerHasCountry()) {
                return RemoteScope.PROVIDER_COUNTRY_ONLY;
            }
            if (!text.regions().isEmpty()) {
                return RemoteScope.REGION;
            }
            return RemoteScope.UNKNOWN;
        }

        boolean nationwideInUs() {
            return remote() && inUs() && text.countries().contains("US") && remoteScope() == RemoteScope.NATIONWIDE;
        }

        boolean providerAddsPlaces() {
            return provider != null && provider.places() > Math.max(1, text.places());
        }

        boolean disagrees() {
            return providerHasCountry() && text.hasCountry()
                    && text.countries().stream().noneMatch(provider.countries()::contains);
        }
    }

    record Count(long postings, long distinct, String example) {
    }

    static final List<String> SOURCES = List.of("GREENHOUSE", "LEVER", "ASHBY");

    private final List<Audited> rows;
    private final boolean providersFetched;
    private final Set<ProviderLocations.Board> failedBoards;

    LocationAudit(List<Posting> postings, Map<String, ProviderLocations.Found> provider, boolean providersFetched,
                  Set<ProviderLocations.Board> failedBoards) {
        this.providersFetched = providersFetched;
        this.failedBoards = failedBoards;
        this.rows = postings.stream()
                .map(p -> new Audited(p, LocationText.read(p.location()),
                        provider.get(ProviderLocations.key(p.board(), p.externalId()))))
                .toList();
    }

    List<Audited> rows() {
        return rows;
    }

    boolean providersFetched() {
        return providersFetched;
    }

    List<Audited> rows(String source) {
        return source == null ? rows : rows.stream().filter(r -> r.posting().source().equals(source)).toList();
    }

    static long count(List<Audited> rows, Predicate<Audited> test) {
        return rows.stream().filter(test).count();
    }

    Map<String, Count> shapes() {
        return grouped(rows, r -> r.text().shape());
    }

    Map<String, Count> withoutCountry() {
        return grouped(rows.stream().filter(r -> !r.resolvedCountry()).toList(), r -> label(r.posting().location()));
    }

    Map<String, Count> usWithoutState() {
        return grouped(rows.stream().filter(r -> r.inUs() && !r.hasState()).toList(),
                r -> label(r.posting().location()));
    }

    Map<RemoteScope, Long> remoteScopes() {
        Map<RemoteScope, Long> counts = new EnumMap<>(RemoteScope.class);
        for (RemoteScope scope : RemoteScope.values()) {
            counts.put(scope, 0L);
        }
        rows.stream().filter(Audited::remote).forEach(r -> counts.merge(r.remoteScope(), 1L, Long::sum));
        return counts;
    }

    Map<String, Long> cityCandidates() {
        Map<String, Long> cities = new HashMap<>();
        for (Audited row : rows) {
            if (!row.resolvedCountry() && row.text().cityOnly()) {
                row.text().cities().stream().distinct().forEach(city -> cities.merge(city, 1L, Long::sum));
            }
        }
        return sortedByCount(cities);
    }

    long postingsCoveredByTopCandidates(int top) {
        Set<String> chosen = cityCandidates().keySet().stream().limit(top).collect(Collectors.toSet());
        return count(rows, r -> !r.resolvedCountry() && r.text().cityOnly() && chosen.containsAll(r.text().cities()));
    }

    Map<String, Long> workplaces(String source) {
        Map<String, Long> counts = new java.util.TreeMap<>();
        for (Audited row : rows(source)) {
            if (row.provider() != null) {
                counts.merge(row.provider().workplace() == null ? "not given" : row.provider().workplace(), 1L,
                        Long::sum);
            }
        }
        return counts;
    }

    List<Audited> disagreements() {
        return rows.stream().filter(Audited::disagrees).toList();
    }

    List<Audited> unmatched() {
        return providersFetched ? rows.stream().filter(r -> r.provider() == null).toList() : List.of();
    }

    String fetchStatus(Audited row) {
        return failedBoards.contains(row.posting().board()) ? "board failed" : "not in provider response";
    }

    private static Map<String, Count> grouped(List<Audited> rows, Function<Audited, String> key) {
        Map<String, List<Audited>> groups = rows.stream().collect(Collectors.groupingBy(key));
        Map<String, Count> counts = new LinkedHashMap<>();
        groups.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<String, List<Audited>> e) -> -e.getValue().size())
                        .thenComparing(Map.Entry::getKey))
                .forEach(e -> {
                    Map<String, Long> strings = e.getValue().stream()
                            .collect(Collectors.groupingBy(r -> label(r.posting().location()), Collectors.counting()));
                    String example = sortedByCount(strings).keySet().iterator().next();
                    counts.put(e.getKey(), new Count(e.getValue().size(), strings.size(), example));
                });
        return counts;
    }

    private static Map<String, Long> sortedByCount(Map<String, Long> counts) {
        Map<String, Long> sorted = new LinkedHashMap<>();
        counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> sorted.put(e.getKey(), e.getValue()));
        return sorted;
    }

    static String label(String location) {
        return location == null || location.isBlank() ? "(blank)" : location.strip();
    }

    static String percent(long part, long whole) {
        return whole == 0 ? "–" : String.format(Locale.ROOT, "%.1f%%", 100.0 * part / whole);
    }

    static List<String> sourcesWithAll() {
        List<String> sources = new ArrayList<>();
        sources.add(null);
        sources.addAll(SOURCES);
        return sources;
    }
}
