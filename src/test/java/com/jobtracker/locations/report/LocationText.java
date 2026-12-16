package com.jobtracker.locations.report;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

final class LocationText {

    enum Tag { CITY, STATE, COUNTRY, FOREIGN_REGION, REGION, UNKNOWN, REMOTE, HYBRID, ON_SITE, WORLDWIDE }

    record Token(Tag tag, String text, String code) {
    }

    record Reading(int places, String shape, Set<String> countries, Set<String> usStates, Set<String> regions,
                   List<String> cities, boolean remote, boolean hybrid, boolean onSite, boolean worldwide,
                   boolean ambiguousCode, boolean placeholder) {

        boolean hasCountry() {
            return !countries.isEmpty();
        }

        boolean hasGeography() {
            return hasCountry() || !regions.isEmpty() || worldwide;
        }

        boolean cityOnly() {
            return !hasGeography() && !cities.isEmpty();
        }

        boolean empty() {
            return !hasGeography() && cities.isEmpty();
        }
    }

    private static final Pattern PLACE_SPLIT = Pattern.compile("\\s*(?:[|;\\n•]|(?<!\\b[Nn])/(?![Aa]\\b))\\s*|\\s+or\\s+");
    private static final Pattern DASH = Pattern.compile("\\s+[-–—]\\s+|[()\\[\\]]");
    private static final Pattern GLUED_MARKER = Pattern.compile("\\b(remote|hybrid)\\s*[-–:]\\s*|\\s*[-–:]\\s*(remote|hybrid)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOTE = Pattern.compile("remote|work from home|wfh|distributed|virtual");
    private static final Pattern HYBRID = Pattern.compile("hybrid");
    private static final Pattern ON_SITE = Pattern.compile("on-?site|in[- ]office|in[- ]person");
    private static final Pattern WORLDWIDE = Pattern.compile("worldwide|global|anywhere");
    private static final Pattern NOISE = Pattern.compile("^(?:based|first|friendly|only|office|offices|preferred|hq|"
            + "headquarters|flexible|full[- ]time|\\+\\s*\\d+ more)$");

    private LocationText() {
    }

    static Reading read(String location) {
        if (location == null || location.isBlank()) {
            return new Reading(0, "(blank)", Set.of(), Set.of(), Set.of(), List.of(), false, false, false, false,
                    false, false);
        }
        List<List<Token>> places = new ArrayList<>();
        for (String segment : PLACE_SPLIT.split(location.strip())) {
            List<Token> tokens = tokens(segment);
            if (!tokens.isEmpty()) {
                places.addAll(splitPairs(tokens));
            }
        }
        Set<String> countries = new LinkedHashSet<>();
        Set<String> states = new LinkedHashSet<>();
        Set<String> regions = new LinkedHashSet<>();
        List<String> cities = new ArrayList<>();
        boolean remote = false, hybrid = false, onSite = false, worldwide = false, ambiguous = false, unknown = false;
        int geographic = 0;
        for (List<Token> place : places) {
            boolean placeHasGeo = false;
            for (Token token : place) {
                switch (token.tag()) {
                    case COUNTRY -> { countries.add(token.code()); placeHasGeo = true; }
                    case STATE -> {
                        states.add(token.code());
                        countries.add("US");
                        placeHasGeo = true;
                        ambiguous |= token.text().length() == 2 && Places.isAmbiguousCode(token.text());
                    }
                    case REGION -> { regions.add(token.text()); placeHasGeo = true; }
                    case FOREIGN_REGION -> { countries.add(token.code()); placeHasGeo = true; }
                    case UNKNOWN -> unknown = true;
                    case CITY -> { cities.add(token.text()); placeHasGeo = true; }
                    case REMOTE -> remote = true;
                    case HYBRID -> hybrid = true;
                    case ON_SITE -> onSite = true;
                    case WORLDWIDE -> worldwide = true;
                }
            }
            if (placeHasGeo) {
                geographic++;
            }
        }
        String shape = places.isEmpty() ? "(blank)" : shape(places.getFirst());
        if (geographic > 1) {
            shape = "MULTIPLE: " + shape;
        }
        return new Reading(Math.max(geographic, places.isEmpty() ? 0 : 1), shape, countries, states, regions,
                cities, remote, hybrid, onSite, worldwide, ambiguous, unknown);
    }

    static List<Token> tokens(String segment) {
        String text = GLUED_MARKER.matcher(segment).replaceAll(match ->
                "," + (match.group(1) != null ? match.group(1) : match.group(2)) + ",");
        text = DASH.matcher(text).replaceAll(",");
        List<Token> tokens = new ArrayList<>();
        for (String raw : text.split(",")) {
            peel(raw.strip(), tokens);
        }
        demoteStateNamesBeforeStates(tokens);
        return tokens;
    }

    private static void peel(String raw, List<Token> out) {
        String text = raw.replaceAll("^[\\s.:*-]+|[\\s.:*-]+$", "");
        if (text.isEmpty()) {
            return;
        }
        String lower = Places.key(text);
        if (Places.isPlaceholder(lower)) {
            out.add(new Token(Tag.UNKNOWN, lower, null));
            return;
        }
        if (NOISE.matcher(lower).matches()) {
            return;
        }
        Optional<Token> whole = classify(text);
        if (whole.isPresent()) {
            out.add(whole.get());
            return;
        }
        String[] words = text.split("\\s+");
        if (words.length > 1) {
            for (int cut = 1; cut < words.length; cut++) {
                String head = String.join(" ", java.util.Arrays.copyOfRange(words, 0, cut));
                String tail = String.join(" ", java.util.Arrays.copyOfRange(words, cut, words.length));
                Optional<Token> marker = marker(head);
                if (marker.isPresent()) {
                    out.add(marker.get());
                    peel(tail, out);
                    return;
                }
                Optional<Token> end = classify(tail);
                if (end.isPresent() && end.get().tag() != Tag.CITY) {
                    peel(head, out);
                    out.add(end.get());
                    return;
                }
            }
        }
        out.add(new Token(Tag.CITY, lower, null));
    }

    private static Optional<Token> classify(String text) {
        Optional<Token> marker = marker(text);
        if (marker.isPresent()) {
            return marker;
        }
        String lower = Places.key(text);
        boolean upperCode = text.length() == 2 && text.equals(text.toUpperCase(Locale.ROOT));
        if (lower.equals("us") || lower.equals("uk")) {
            return Places.country(lower).map(code -> new Token(Tag.COUNTRY, lower, code));
        }
        if (Places.isStateName(lower) || upperCode || lower.matches("[a-z]\\.[a-z]\\.")) {
            Optional<String> state = Places.state(lower);
            if (state.isPresent()) {
                return Optional.of(new Token(Tag.STATE, lower, state.get()));
            }
        }
        Optional<String> country = Places.country(lower);
        if (country.isPresent()) {
            return Optional.of(new Token(Tag.COUNTRY, lower, country.get()));
        }
        Optional<String> foreign = Places.foreignRegion(lower, upperCode);
        if (foreign.isPresent()) {
            return Optional.of(new Token(Tag.FOREIGN_REGION, lower, foreign.get()));
        }
        if (Places.isRegion(lower)) {
            return Optional.of(new Token(Tag.REGION, lower, null));
        }
        return Optional.empty();
    }

    private static Optional<Token> marker(String text) {
        String lower = Places.key(text);
        if (WORLDWIDE.matcher(lower).matches()) {
            return Optional.of(new Token(Tag.WORLDWIDE, lower, null));
        }
        if (REMOTE.matcher(lower).matches()) {
            return Optional.of(new Token(Tag.REMOTE, lower, null));
        }
        if (HYBRID.matcher(lower).matches()) {
            return Optional.of(new Token(Tag.HYBRID, lower, null));
        }
        if (ON_SITE.matcher(lower).matches()) {
            return Optional.of(new Token(Tag.ON_SITE, lower, null));
        }
        return Optional.empty();
    }

    private static void demoteStateNamesBeforeStates(List<Token> tokens) {
        for (int i = 0; i + 1 < tokens.size(); i++) {
            Token token = tokens.get(i);
            if (token.tag() == Tag.STATE && Places.isStateName(token.text()) && tokens.get(i + 1).tag() == Tag.STATE) {
                tokens.set(i, new Token(Tag.CITY, token.text(), null));
            }
        }
    }

    private static List<List<Token>> splitPairs(List<Token> tokens) {
        List<List<Token>> places = new ArrayList<>();
        List<Token> current = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            boolean newCity = token.tag() == Tag.CITY && i > 0 && tokens.get(i - 1).tag() == Tag.STATE
                    && current.stream().anyMatch(t -> t.tag() == Tag.CITY);
            if (newCity) {
                places.add(current);
                current = new ArrayList<>();
            }
            current.add(token);
        }
        places.add(current);
        return places;
    }

    private static String shape(List<Token> place) {
        List<String> tags = new ArrayList<>();
        for (Token token : place) {
            String tag = token.tag().name();
            if (tags.isEmpty() || !tags.getLast().equals(tag)) {
                tags.add(tag);
            }
        }
        return String.join(", ", tags);
    }
}
