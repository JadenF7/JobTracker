package com.jobtracker.locations.report;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class Places {

    private static final Map<String, String> STATE_NAMES = Map.ofEntries(
            Map.entry("alabama", "AL"), Map.entry("alaska", "AK"), Map.entry("arizona", "AZ"),
            Map.entry("arkansas", "AR"), Map.entry("california", "CA"), Map.entry("colorado", "CO"),
            Map.entry("connecticut", "CT"), Map.entry("delaware", "DE"), Map.entry("florida", "FL"),
            Map.entry("georgia", "GA"), Map.entry("hawaii", "HI"), Map.entry("idaho", "ID"),
            Map.entry("illinois", "IL"), Map.entry("indiana", "IN"), Map.entry("iowa", "IA"),
            Map.entry("kansas", "KS"), Map.entry("kentucky", "KY"), Map.entry("louisiana", "LA"),
            Map.entry("maine", "ME"), Map.entry("maryland", "MD"), Map.entry("massachusetts", "MA"),
            Map.entry("michigan", "MI"), Map.entry("minnesota", "MN"), Map.entry("mississippi", "MS"),
            Map.entry("missouri", "MO"), Map.entry("montana", "MT"), Map.entry("nebraska", "NE"),
            Map.entry("nevada", "NV"), Map.entry("new hampshire", "NH"), Map.entry("new jersey", "NJ"),
            Map.entry("new mexico", "NM"), Map.entry("new york", "NY"), Map.entry("north carolina", "NC"),
            Map.entry("north dakota", "ND"), Map.entry("ohio", "OH"), Map.entry("oklahoma", "OK"),
            Map.entry("oregon", "OR"), Map.entry("pennsylvania", "PA"), Map.entry("rhode island", "RI"),
            Map.entry("south carolina", "SC"), Map.entry("south dakota", "SD"), Map.entry("tennessee", "TN"),
            Map.entry("texas", "TX"), Map.entry("utah", "UT"), Map.entry("vermont", "VT"),
            Map.entry("virginia", "VA"), Map.entry("washington", "WA"), Map.entry("west virginia", "WV"),
            Map.entry("wisconsin", "WI"), Map.entry("wyoming", "WY"),
            Map.entry("district of columbia", "DC"), Map.entry("washington dc", "DC"),
            Map.entry("washington d.c.", "DC"), Map.entry("d.c.", "DC"));

    private static final Set<String> STATE_CODES = Set.copyOf(STATE_NAMES.values());

    private static final Map<String, String> COUNTRIES = countries();

    private static final Set<String> REGIONS = Set.of("emea", "apac", "latam", "amer", "americas", "north america",
            "south america", "latin america", "europe", "asia", "asia pacific", "eu", "nordics", "dach", "benelux",
            "anz", "mena", "middle east", "africa", "canada and us", "us and canada");

    private static final Map<String, String> FOREIGN_REGIONS = Map.ofEntries(
            Map.entry("ab", "CA"), Map.entry("bc", "CA"), Map.entry("mb", "CA"), Map.entry("nb", "CA"),
            Map.entry("nl", "CA"), Map.entry("ns", "CA"), Map.entry("on", "CA"), Map.entry("pe", "CA"),
            Map.entry("qc", "CA"), Map.entry("sk", "CA"), Map.entry("alberta", "CA"),
            Map.entry("british columbia", "CA"), Map.entry("ontario", "CA"), Map.entry("quebec", "CA"),
            Map.entry("québec", "CA"), Map.entry("nova scotia", "CA"), Map.entry("manitoba", "CA"),
            Map.entry("saskatchewan", "CA"), Map.entry("karnataka", "IN"), Map.entry("maharashtra", "IN"),
            Map.entry("telangana", "IN"), Map.entry("tamil nadu", "IN"), Map.entry("uttar pradesh", "IN"),
            Map.entry("haryana", "IN"), Map.entry("new south wales", "AU"), Map.entry("nsw", "AU"));

    private static final Set<String> PLACEHOLDERS = Set.of("n/a", "na", "unknown", "tbd", "location", "locations",
            "not specified", "multiple locations", "various", "none", "-", "(blank)");

    private Places() {
    }

    static Optional<String> state(String token) {
        String key = key(token);
        if (STATE_NAMES.containsKey(key)) {
            return Optional.of(STATE_NAMES.get(key));
        }
        String code = key.replace(".", "").toUpperCase(Locale.ROOT);
        return code.length() == 2 && STATE_CODES.contains(code) ? Optional.of(code) : Optional.empty();
    }

    static boolean isAmbiguousCode(String token) {
        String code = token.strip().toUpperCase(Locale.ROOT);
        return code.length() == 2 && STATE_CODES.contains(code) && Set.of(Locale.getISOCountries()).contains(code);
    }

    static boolean isStateName(String token) {
        return STATE_NAMES.containsKey(key(token));
    }

    static Optional<String> country(String token) {
        return Optional.ofNullable(COUNTRIES.get(key(token)));
    }

    static Optional<String> foreignRegion(String token, boolean upperCode) {
        String key = key(token);
        if (key.length() == 2 && !upperCode) {
            return Optional.empty();
        }
        return Optional.ofNullable(FOREIGN_REGIONS.get(key));
    }

    static boolean isPlaceholder(String token) {
        return PLACEHOLDERS.contains(key(token));
    }

    static boolean isRegion(String token) {
        return REGIONS.contains(key(token));
    }

    static String key(String token) {
        return token.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static Map<String, String> countries() {
        Map<String, String> names = new HashMap<>();
        for (String code : Locale.getISOCountries()) {
            names.put(Locale.of("", code).getDisplayCountry(Locale.ENGLISH).toLowerCase(Locale.ROOT), code);
        }
        Map.ofEntries(
                Map.entry("us", "US"), Map.entry("u.s.", "US"), Map.entry("usa", "US"), Map.entry("u.s.a.", "US"),
                Map.entry("united states of america", "US"), Map.entry("uk", "GB"), Map.entry("u.k.", "GB"),
                Map.entry("england", "GB"), Map.entry("scotland", "GB"), Map.entry("wales", "GB"),
                Map.entry("northern ireland", "GB"), Map.entry("great britain", "GB"), Map.entry("gbr", "GB"),
                Map.entry("korea", "KR"), Map.entry("south korea", "KR"), Map.entry("republic of korea", "KR"),
                Map.entry("czech republic", "CZ"), Map.entry("the netherlands", "NL"), Map.entry("uae", "AE"),
                Map.entry("turkey", "TR"), Map.entry("türkiye", "TR"), Map.entry("hong kong", "HK"),
                Map.entry("macau", "MO"), Map.entry("vietnam", "VN"), Map.entry("russia", "RU"),
                Map.entry("deutschland", "DE"),
                Map.entry("singapore", "SG"), Map.entry("luxembourg", "LU"))
                .forEach(names::put);
        names.remove("georgia");
        return Map.copyOf(names);
    }
}
