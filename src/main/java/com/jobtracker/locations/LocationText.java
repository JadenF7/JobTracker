package com.jobtracker.locations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

final class LocationText {

    enum Tag { CITY, STATE, COUNTRY, FOREIGN_REGION, REGION, UNKNOWN, REMOTE, HYBRID, ON_SITE, WORLDWIDE }

    record Token(Tag tag, String text, String country, String region) {
    }

    record Place(String country, String region, String city, String raw, LocationSource source) {
    }

    record Reading(List<Place> places, List<String> unplaced, boolean remote, boolean hybrid, boolean onSite,
                   boolean worldwide, boolean restricted, boolean namesRegion, boolean namesCountry,
                   Set<String> remoteCountries) {

        boolean remoteAcrossCountry() {
            return !remoteCountries.isEmpty();
        }
    }

    private static final Pattern PLACE_SPLIT = Pattern.compile(
            "\\s*(?:[|;\\n•]|(?<!\\b[Nn])/(?![Aa]\\b))\\s*|\\s+or\\s+");
    private static final Pattern DASH = Pattern.compile(
            "\\s+[-–—]\\s+|[()\\[\\]]|(?<=\\b[A-Z]{2})-(?=[A-Z])|:\\s+");
    private static final Pattern QUALIFIER = Pattern.compile(
            "^(?:select|selected|certain|specific|eligible|approved|limited)\\b.*|^(?:only|locations?)$");
    private static final Pattern GLUED_MARKER = Pattern.compile(
            "\\b(remote|hybrid)\\s*[-–:]\\s*|\\s*[-–:]\\s*(remote|hybrid)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOTE = Pattern.compile("remote|work from home|wfh|distributed|virtual");
    private static final Pattern HYBRID = Pattern.compile("hybrid");
    private static final Pattern ON_SITE = Pattern.compile("on-?site|in[- ]office|in[- ]person");
    private static final Pattern WORLDWIDE = Pattern.compile("worldwide|global|anywhere");
    private static final Pattern NOISE = Pattern.compile("^(?:based|first|friendly|only|office|offices|preferred|hq|"
            + "headquarters|flexible|full[- ]time|\\+\\s*\\d+ more)$");
    private static final Pattern RESTRICTED = Pattern.compile(
            "\\b(?:select|selected|only|eligible|certain|specific|limited|approved)\\b", Pattern.CASE_INSENSITIVE);

    private LocationText() {
    }

    static Reading read(String location, String countryHint) {
        if (location == null || location.isBlank()) {
            return new Reading(List.of(), List.of(), false, false, false, false, false, false, false, Set.of());
        }
        List<Place> places = new ArrayList<>();
        List<String> unplaced = new ArrayList<>();
        boolean remote = false, hybrid = false, onSite = false, worldwide = false, region = false, country = false;
        Set<String> remoteCountries = new TreeSet<>();
        for (String segment : PLACE_SPLIT.split(location.strip())) {
            List<Token> tokens = tokens(segment, countryHint);
            if (tokens.stream().anyMatch(t -> t.tag() == Tag.REMOTE)
                    && tokens.stream().anyMatch(t -> t.tag() == Tag.COUNTRY)
                    && tokens.stream().allMatch(t -> t.tag() == Tag.REMOTE || t.tag() == Tag.COUNTRY)) {
                tokens.stream().filter(t -> t.tag() == Tag.COUNTRY).map(Token::country).forEach(remoteCountries::add);
            }
            for (Token token : tokens) {
                switch (token.tag()) {
                    case REMOTE -> remote = true;
                    case HYBRID -> hybrid = true;
                    case ON_SITE -> onSite = true;
                    case WORLDWIDE -> worldwide = true;
                    case REGION -> region = true;
                    case COUNTRY, STATE, FOREIGN_REGION -> country = true;
                    default -> {
                    }
                }
            }
            for (List<Token> group : splitPairs(tokens)) {
                place(group, segment.strip()).ifPresentOrElse(places::add, () -> group.stream()
                        .filter(t -> t.tag() == Tag.CITY).map(Token::text).forEach(unplaced::add));
            }
        }
        return new Reading(places, unplaced, remote, hybrid, onSite, worldwide,
                RESTRICTED.matcher(location).find(), region, country, Set.copyOf(remoteCountries));
    }

    private static Optional<Place> place(List<Token> tokens, String raw) {
        String explicit = tokens.stream().filter(t -> t.tag() == Tag.COUNTRY).map(Token::country)
                .findFirst().orElse(null);
        Token sub = tokens.stream().filter(t -> t.tag() == Tag.STATE || t.tag() == Tag.FOREIGN_REGION)
                .findFirst().orElse(null);
        String city = tokens.stream().filter(t -> t.tag() == Tag.CITY).map(Token::text).findFirst().orElse(null);
        Optional<Places.City> known = city == null ? Optional.empty() : Places.city(city);

        String country = explicit != null ? explicit : sub == null ? null : sub.country();
        String region = sub != null && sub.country().equals(country) ? sub.region() : null;
        LocationSource source = LocationSource.TEXT;
        if (known.isPresent()) {
            Places.City match = known.get();
            boolean codeMisread = explicit == null && sub != null && Places.isAmbiguousCode(sub.text())
                    && !match.country().equals(sub.country());
            if (country == null || codeMisread) {
                country = match.country();
                region = match.region();
                source = LocationSource.CITY_TABLE;
            } else if (region == null && country.equals(match.country()) && match.region() != null) {
                region = match.region();
                source = LocationSource.CITY_TABLE;
            }
            if (country.equals(match.country())) {
                city = match.name();
            }
        }
        if (country == null) {
            return Optional.empty();
        }
        return Optional.of(new Place(country, region, city, raw, source));
    }

    static List<Token> tokens(String segment, String countryHint) {
        String text = GLUED_MARKER.matcher(segment).replaceAll(match ->
                "," + (match.group(1) != null ? match.group(1) : match.group(2)) + ",");
        text = DASH.matcher(text).replaceAll(",");
        List<Token> tokens = new ArrayList<>();
        for (String raw : text.split(",")) {
            peel(raw.strip(), countryHint, tokens);
        }
        demoteStateNamesBeforeStates(tokens);
        return tokens;
    }

    private static void peel(String raw, String hint, List<Token> out) {
        String text = raw.replaceAll("^[\\s.:*-]+|[\\s:*-]+$", "")
                .replaceAll("(?i)^(?:or|and)\\s+|\\s+(?:only|office|hq|headquarters|bay area)$", "").strip();
        if (text.isEmpty()) {
            return;
        }
        String lower = Places.key(text);
        if (Places.isPlaceholder(lower)) {
            out.add(new Token(Tag.UNKNOWN, lower, null, null));
            return;
        }
        if (NOISE.matcher(lower).matches() || QUALIFIER.matcher(lower).matches()) {
            return;
        }
        Optional<Token> whole = classify(text, hint);
        if (whole.isPresent()) {
            out.add(whole.get());
            return;
        }
        String[] words = text.split("\\s+");
        for (int cut = 1; cut < words.length; cut++) {
            String head = String.join(" ", Arrays.copyOfRange(words, 0, cut));
            String tail = String.join(" ", Arrays.copyOfRange(words, cut, words.length));
            Optional<Token> marker = marker(head);
            if (marker.isPresent()) {
                out.add(marker.get());
                peel(tail, hint, out);
                return;
            }
            Optional<Token> end = classify(tail, hint);
            if (end.isPresent() && end.get().tag() != Tag.CITY) {
                peel(head, hint, out);
                out.add(end.get());
                return;
            }
        }
        out.add(new Token(Tag.CITY, text.replaceAll("\\.$", ""), null, null));
    }

    private static Optional<Token> classify(String text, String hint) {
        Optional<Token> marker = marker(text);
        if (marker.isPresent()) {
            return marker;
        }
        String trimmed = text.replaceAll("\\.$", "").strip();
        String lower = Places.key(trimmed);
        boolean upperCode = trimmed.length() == 2 && trimmed.equals(trimmed.toUpperCase(Locale.ROOT));
        if (lower.equals("us") || lower.equals("uk")) {
            return Places.country(lower).map(code -> new Token(Tag.COUNTRY, trimmed, code, null));
        }
        if (upperCode && Places.isAmbiguousCode(trimmed) && hint != null && !hint.equals("US")) {
            return Optional.of(new Token(Tag.COUNTRY, trimmed, trimmed.toUpperCase(Locale.ROOT), null));
        }
        Optional<String> state = Places.stateName(lower);
        if (state.isEmpty() && (upperCode || lower.matches("[a-z]\\.[a-z]\\.?"))) {
            state = Places.stateCode(lower);
        }
        if (state.isPresent()) {
            return Optional.of(new Token(Tag.STATE, trimmed, "US", state.get()));
        }
        Optional<String> country = Places.country(lower);
        if (country.isPresent()) {
            return Optional.of(new Token(Tag.COUNTRY, trimmed, country.get(), null));
        }
        Optional<Places.Region> foreign = Places.foreignRegion(lower, upperCode);
        if (foreign.isPresent()) {
            return Optional.of(new Token(Tag.FOREIGN_REGION, trimmed, foreign.get().country(), foreign.get().code()));
        }
        if (upperCode && !lower.equals("by")) {
            Optional<String> iso = Places.isoCode(trimmed);
            if (iso.isPresent()) {
                return Optional.of(new Token(Tag.COUNTRY, trimmed, iso.get(), null));
            }
        }
        if (Places.isRegion(lower)) {
            return Optional.of(new Token(Tag.REGION, trimmed, null, null));
        }
        return Optional.empty();
    }

    private static Optional<Token> marker(String text) {
        String lower = Places.key(text);
        if (WORLDWIDE.matcher(lower).matches()) {
            return Optional.of(new Token(Tag.WORLDWIDE, lower, null, null));
        }
        if (REMOTE.matcher(lower).matches()) {
            return Optional.of(new Token(Tag.REMOTE, lower, null, null));
        }
        if (HYBRID.matcher(lower).matches()) {
            return Optional.of(new Token(Tag.HYBRID, lower, null, null));
        }
        if (ON_SITE.matcher(lower).matches()) {
            return Optional.of(new Token(Tag.ON_SITE, lower, null, null));
        }
        return Optional.empty();
    }

    private static void demoteStateNamesBeforeStates(List<Token> tokens) {
        for (int i = 0; i + 1 < tokens.size(); i++) {
            Token token = tokens.get(i);
            if (token.tag() == Tag.STATE && Places.stateName(token.text()).isPresent()
                    && tokens.get(i + 1).tag() == Tag.STATE) {
                tokens.set(i, new Token(Tag.CITY, token.text(), null, null));
            }
        }
    }

    private static List<List<Token>> splitPairs(List<Token> tokens) {
        List<List<Token>> places = new ArrayList<>();
        List<Token> current = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            boolean newCity = token.tag() == Tag.CITY && i > 0
                    && (tokens.get(i - 1).tag() == Tag.STATE || tokens.get(i - 1).tag() == Tag.FOREIGN_REGION)
                    && current.stream().anyMatch(t -> t.tag() == Tag.CITY);
            boolean anotherRegion = (token.tag() == Tag.STATE || token.tag() == Tag.FOREIGN_REGION)
                    && current.stream().anyMatch(t -> t.tag() == Tag.STATE || t.tag() == Tag.FOREIGN_REGION);
            if (newCity || anotherRegion) {
                places.add(current);
                current = new ArrayList<>();
            }
            current.add(token);
        }
        places.add(current);
        return places;
    }
}
