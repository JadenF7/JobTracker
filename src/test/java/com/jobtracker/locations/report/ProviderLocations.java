package com.jobtracker.locations.report;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class ProviderLocations {

    record Found(Set<String> countries, Set<String> usStates, int places, String workplace) {

        boolean hasCountry() {
            return !countries.isEmpty();
        }
    }

    record Board(String source, String slug) {
    }

    record Fetched(Map<String, Found> jobs, List<String> failures, java.util.Set<Board> failedBoards) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration PAUSE = Duration.ofMillis(300);

    private ProviderLocations() {
    }

    static Fetched fetchAll(List<Board> boards) throws InterruptedException {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        Map<String, Found> jobs = new HashMap<>();
        List<String> failures = new ArrayList<>();
        java.util.Set<Board> failed = new java.util.HashSet<>();
        for (Board board : boards) {
            try {
                JsonNode body;
                try {
                    body = get(http, url(board));
                } catch (java.net.http.HttpTimeoutException e) {
                    body = get(http, url(board));
                }
                parse(board.source(), body).forEach((id, found) -> jobs.put(key(board, id), found));
            } catch (IOException | RuntimeException e) {
                failures.add(board.source() + " " + board.slug() + ": " + e.getClass().getSimpleName());
                failed.add(board);
            }
            Thread.sleep(PAUSE);
        }
        return new Fetched(jobs, failures, failed);
    }

    static String key(Board board, String externalId) {
        return board.source() + "|" + board.slug() + "|" + externalId;
    }

    static Map<String, Found> parse(String source, JsonNode body) {
        return switch (source) {
            case "ASHBY" -> ashby(body);
            case "LEVER" -> lever(body);
            case "GREENHOUSE" -> greenhouseOffices(body);
            default -> Map.of();
        };
    }

    static Map<String, Found> ashby(JsonNode body) {
        Map<String, Found> jobs = new LinkedHashMap<>();
        for (JsonNode job : body.path("jobs")) {
            if (job.path("isListed").isBoolean() && !job.path("isListed").asBoolean()) {
                continue;
            }
            Set<String> countries = new LinkedHashSet<>();
            Set<String> states = new LinkedHashSet<>();
            int places = 0;
            if (address(job.path("address"), countries, states)) {
                places++;
            }
            for (JsonNode secondary : job.path("secondaryLocations")) {
                if (!address(secondary.path("address"), countries, states)) {
                    LocationText.Reading reading = LocationText.read(secondary.path("location").asString(""));
                    countries.addAll(reading.countries());
                    states.addAll(reading.usStates());
                }
                places++;
            }
            jobs.put(job.path("id").asString(), new Found(countries, states, places,
                    workplace(job.path("workplaceType").asString(null))));
        }
        return jobs;
    }

    private static boolean address(JsonNode address, Set<String> countries, Set<String> states) {
        JsonNode postal = address.hasNonNull("postalAddress") ? address.path("postalAddress") : address;
        String countryText = postal.path("addressCountry").asString("");
        String regionText = postal.path("addressRegion").asString("");
        if (countryText.isBlank() && regionText.isBlank()) {
            return false;
        }
        Optional<String> country = countryText.isBlank() ? Optional.empty() : country(countryText);
        country.ifPresent(countries::add);
        if (!regionText.isBlank() && country.map("US"::equals).orElse(false)) {
            Places.state(regionText).ifPresent(states::add);
        }
        return country.isPresent();
    }

    static Map<String, Found> lever(JsonNode body) {
        Map<String, Found> jobs = new LinkedHashMap<>();
        for (JsonNode posting : body) {
            Set<String> countries = new LinkedHashSet<>();
            Set<String> states = new LinkedHashSet<>();
            Optional<String> primary = Optional.ofNullable(posting.path("country").asString(null))
                    .flatMap(ProviderLocations::country);
            primary.ifPresent(countries::add);
            int places = 0;
            for (JsonNode location : posting.path("categories").path("allLocations")) {
                places++;
                LocationText.Reading reading = LocationText.read(location.asString());
                if (reading.ambiguousCode() && primary.isPresent() && !primary.get().equals("US")) {
                    continue;
                }
                countries.addAll(reading.countries());
                states.addAll(reading.usStates());
            }
            jobs.put(posting.path("id").asString(), new Found(countries, states, places,
                    workplace(posting.path("workplaceType").asString(null))));
        }
        return jobs;
    }

    static Map<String, Found> greenhouseOffices(JsonNode body) {
        Map<Long, JsonNode> offices = new HashMap<>();
        for (JsonNode office : body.path("offices")) {
            offices.put(office.path("id").asLong(), office);
        }
        Map<String, Set<Long>> officesByJob = new LinkedHashMap<>();
        for (JsonNode office : body.path("offices")) {
            for (JsonNode department : office.path("departments")) {
                for (JsonNode job : department.path("jobs")) {
                    officesByJob.computeIfAbsent(job.path("id").asString(), id -> new LinkedHashSet<>())
                            .add(office.path("id").asLong());
                }
            }
        }
        Map<String, Found> jobs = new LinkedHashMap<>();
        officesByJob.forEach((jobId, ids) -> {
            Set<Long> leaves = new LinkedHashSet<>(ids);
            for (Long id : ids) {
                leaves.removeAll(ancestors(offices, id));
            }
            Set<String> countries = new LinkedHashSet<>();
            Set<String> states = new LinkedHashSet<>();
            for (Long id : leaves) {
                List<JsonNode> chain = new ArrayList<>();
                chain.add(offices.get(id));
                ancestors(offices, id).forEach(ancestor -> chain.add(offices.get(ancestor)));
                for (JsonNode office : chain) {
                    office(office, countries, states);
                }
            }
            jobs.put(jobId, new Found(countries, states, leaves.size(), null));
        });
        return jobs;
    }

    private static List<Long> ancestors(Map<Long, JsonNode> offices, Long id) {
        List<Long> chain = new ArrayList<>();
        JsonNode office = offices.get(id);
        while (office != null && office.path("parent_id").isNumber() && chain.size() < 10) {
            long parent = office.path("parent_id").asLong();
            chain.add(parent);
            office = offices.get(parent);
        }
        return chain;
    }

    private static void office(JsonNode office, Set<String> countries, Set<String> states) {
        if (office == null) {
            return;
        }
        String location = office.path("location").asString("").strip();
        if (location.length() == 2) {
            country(location).ifPresent(countries::add);
            location = "";
        }
        for (String text : List.of(office.path("name").asString(""), location)) {
            LocationText.Reading reading = LocationText.read(text);
            countries.addAll(reading.countries());
            states.addAll(reading.usStates());
        }
    }

    private static Optional<String> country(String value) {
        String trimmed = value.strip();
        if (trimmed.length() == 2) {
            String code = trimmed.toUpperCase(Locale.ROOT);
            return Set.of(Locale.getISOCountries()).contains(code) ? Optional.of(code)
                    : code.equals("UK") ? Optional.of("GB") : Optional.empty();
        }
        return Places.country(trimmed);
    }

    static String workplace(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String key = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        return switch (key) {
            case "remote" -> "REMOTE";
            case "hybrid" -> "HYBRID";
            case "onsite", "inoffice", "inperson" -> "ON_SITE";
            default -> null;
        };
    }

    private static URI url(Board board) {
        return URI.create(switch (board.source()) {
            case "GREENHOUSE" -> "https://boards-api.greenhouse.io/v1/boards/" + board.slug() + "/offices";
            case "LEVER" -> "https://api.lever.co/v0/postings/" + board.slug() + "?mode=json";
            case "ASHBY" -> "https://api.ashbyhq.com/posting-api/job-board/" + board.slug();
            default -> throw new IllegalArgumentException("Unknown source " + board.source());
        });
    }

    private static JsonNode get(HttpClient http, URI uri) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60))
                .header("User-Agent", "JobTracker location audit").GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        return JSON.readTree(response.body());
    }
}
