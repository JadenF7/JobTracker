package com.jobtracker.locations;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class Places {

    record Region(String country, String code) {
    }

    record City(String name, String country, String region) {
    }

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

    private static final Map<String, String> STATE_DISPLAY = stateDisplayNames();

    private static final Set<String> ISO_CODES = Set.of(Locale.getISOCountries());

    private static final Map<String, String> COUNTRIES = countries();

    private static final Map<String, Region> FOREIGN_REGIONS = Map.ofEntries(
            Map.entry("ab", new Region("CA", "AB")), Map.entry("bc", new Region("CA", "BC")),
            Map.entry("mb", new Region("CA", "MB")), Map.entry("nb", new Region("CA", "NB")),
            Map.entry("nl", new Region("CA", "NL")), Map.entry("ns", new Region("CA", "NS")),
            Map.entry("on", new Region("CA", "ON")), Map.entry("pe", new Region("CA", "PE")),
            Map.entry("qc", new Region("CA", "QC")), Map.entry("sk", new Region("CA", "SK")),
            Map.entry("alberta", new Region("CA", "AB")), Map.entry("british columbia", new Region("CA", "BC")),
            Map.entry("manitoba", new Region("CA", "MB")), Map.entry("nova scotia", new Region("CA", "NS")),
            Map.entry("ontario", new Region("CA", "ON")), Map.entry("quebec", new Region("CA", "QC")),
            Map.entry("québec", new Region("CA", "QC")), Map.entry("saskatchewan", new Region("CA", "SK")),
            Map.entry("karnataka", new Region("IN", "KA")), Map.entry("maharashtra", new Region("IN", "MH")),
            Map.entry("telangana", new Region("IN", "TG")), Map.entry("tamil nadu", new Region("IN", "TN")),
            Map.entry("uttar pradesh", new Region("IN", "UP")), Map.entry("haryana", new Region("IN", "HR")),
            Map.entry("new south wales", new Region("AU", "NSW")), Map.entry("nsw", new Region("AU", "NSW")),
            Map.entry("western australia", new Region("AU", "WA")), Map.entry("queensland", new Region("AU", "QLD")),
            Map.entry("south australia", new Region("AU", "SA")), Map.entry("tasmania", new Region("AU", "TAS")));

    private static final Map<String, City> CITIES = cities();

    private static final Set<String> REGIONS = Set.of("emea", "apac", "apj", "apjc", "latam", "amer", "namer", "noram", "americas", "north america",
            "south america", "latin america", "europe", "european union", "asia", "asia pacific", "eu", "nordics",
            "dach", "benelux", "anz", "mena", "middle east", "africa");

    private static final Set<String> PLACEHOLDERS = Set.of("n/a", "na", "unknown", "tbd", "location", "locations",
            "not specified", "multiple locations", "all locations", "various", "none", "-", "blank", "(blank)");

    private Places() {
    }

    static String key(String token) {
        return token.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    static Optional<String> stateName(String token) {
        return Optional.ofNullable(STATE_NAMES.get(key(token)));
    }

    static Set<String> stateCodes() {
        return STATE_CODES;
    }

    static Optional<String> stateDisplayName(String code) {
        return Optional.ofNullable(STATE_DISPLAY.get(code));
    }

    private static Map<String, String> stateDisplayNames() {
        Map<String, String> names = new HashMap<>();
        STATE_NAMES.forEach((name, code) -> {
            if (!code.equals("DC")) {
                names.merge(code, name, (a, b) -> a.length() >= b.length() ? a : b);
            }
        });
        names.replaceAll((code, name) -> Arrays.stream(name.split(" "))
                .map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1))
                .collect(java.util.stream.Collectors.joining(" ")));
        names.put("DC", "Washington, D.C.");
        return Map.copyOf(names);
    }

    static Optional<String> stateCode(String token) {
        String code = key(token).replace(".", "").toUpperCase(Locale.ROOT);
        return code.length() == 2 && STATE_CODES.contains(code) ? Optional.of(code) : Optional.empty();
    }

    static Optional<String> state(String token) {
        return stateName(token).or(() -> stateCode(token));
    }

    static boolean isAmbiguousCode(String token) {
        String code = token.strip().toUpperCase(Locale.ROOT);
        return code.length() == 2 && STATE_CODES.contains(code) && ISO_CODES.contains(code);
    }

    static Optional<String> country(String token) {
        return Optional.ofNullable(COUNTRIES.get(key(token)));
    }

    static Optional<String> isoCode(String token) {
        String code = token.strip().toUpperCase(Locale.ROOT);
        if (code.equals("UK")) {
            return Optional.of("GB");
        }
        return code.length() == 2 && ISO_CODES.contains(code) ? Optional.of(code) : Optional.empty();
    }

    static Optional<String> countryOrCode(String token) {
        return token.strip().length() == 2 ? isoCode(token) : country(token);
    }

    static Optional<Region> foreignRegion(String token, boolean upperCode) {
        String key = key(token);
        if (key.length() == 2 && !upperCode) {
            return Optional.empty();
        }
        return Optional.ofNullable(FOREIGN_REGIONS.get(key));
    }

    static Optional<City> city(String token) {
        return Optional.ofNullable(CITIES.get(key(token)));
    }

    static boolean isRegion(String token) {
        return REGIONS.contains(key(token));
    }

    static boolean isPlaceholder(String token) {
        return PLACEHOLDERS.contains(key(token));
    }

    private static Map<String, String> countries() {
        Map<String, String> names = new HashMap<>();
        for (String code : ISO_CODES) {
            names.put(Locale.of("", code).getDisplayCountry(Locale.ENGLISH).toLowerCase(Locale.ROOT), code);
        }
        Map.ofEntries(
                Map.entry("us", "US"), Map.entry("u.s.", "US"), Map.entry("u.s", "US"), Map.entry("usa", "US"),
                Map.entry("u.s.a.", "US"), Map.entry("united states of america", "US"), Map.entry("uk", "GB"),
                Map.entry("u.k.", "GB"), Map.entry("england", "GB"), Map.entry("scotland", "GB"),
                Map.entry("wales", "GB"), Map.entry("northern ireland", "GB"), Map.entry("great britain", "GB"),
                Map.entry("gbr", "GB"), Map.entry("korea", "KR"), Map.entry("south korea", "KR"),
                Map.entry("republic of korea", "KR"), Map.entry("czech republic", "CZ"),
                Map.entry("the netherlands", "NL"), Map.entry("uae", "AE"), Map.entry("turkey", "TR"),
                Map.entry("türkiye", "TR"), Map.entry("hong kong", "HK"), Map.entry("macau", "MO"),
                Map.entry("vietnam", "VN"), Map.entry("russia", "RU"), Map.entry("deutschland", "DE"),
                Map.entry("singapore", "SG"), Map.entry("luxembourg", "LU"), Map.entry("ind", "IN"),
                Map.entry("aus", "AU"), Map.entry("brasil", "BR"))
                .forEach(names::put);
        names.remove("georgia");
        return Map.copyOf(names);
    }

    private static Map<String, City> cities() {
        Map<String, City> cities = new HashMap<>();
        city(cities, "San Francisco", "US", "CA", "sf", "sf bay", "bay area");
        city(cities, "New York", "US", "NY", "new york city", "nyc");
        city(cities, "Chicago", "US", "IL");
        city(cities, "Austin", "US", "TX");
        city(cities, "Seattle", "US", "WA");
        city(cities, "Boston", "US", "MA");
        city(cities, "Los Angeles", "US", "CA");
        city(cities, "Denver", "US", "CO");
        city(cities, "Atlanta", "US", "GA");
        city(cities, "Palo Alto", "US", "CA");
        city(cities, "Mountain View", "US", "CA");
        city(cities, "San Jose", "US", "CA");
        city(cities, "San Diego", "US", "CA");
        city(cities, "Sunnyvale", "US", "CA");
        city(cities, "Menlo Park", "US", "CA");
        city(cities, "Redwood City", "US", "CA");
        city(cities, "Santa Clara", "US", "CA");
        city(cities, "Irvine", "US", "CA");
        city(cities, "Phoenix", "US", "AZ");
        city(cities, "Dallas", "US", "TX");
        city(cities, "Houston", "US", "TX");
        city(cities, "Miami", "US", "FL");
        city(cities, "Philadelphia", "US", "PA");
        city(cities, "Pittsburgh", "US", "PA");
        city(cities, "Salt Lake City", "US", "UT");
        city(cities, "Minneapolis", "US", "MN");
        city(cities, "Detroit", "US", "MI");
        city(cities, "Nashville", "US", "TN");
        city(cities, "Raleigh", "US", "NC");
        city(cities, "Charlotte", "US", "NC");
        city(cities, "Boulder", "US", "CO");
        city(cities, "Bellevue", "US", "WA");
        city(cities, "Redmond", "US", "WA");
        city(cities, "Fremont", "US", "CA");
        city(cities, "Boca Raton", "US", "FL");
        city(cities, "Mississauga", "CA", "ON");
        city(cities, "Frankfurt", "DE", null);
        city(cities, "Belgrade", "RS", null);
        city(cities, "Dublin", "IE", null);
        city(cities, "London", "GB", null);
        city(cities, "Bristol", "GB", null);
        city(cities, "Paris", "FR", null);
        city(cities, "Berlin", "DE", null);
        city(cities, "Munich", "DE", null, "münchen");
        city(cities, "Amsterdam", "NL", null);
        city(cities, "Barcelona", "ES", null);
        city(cities, "Madrid", "ES", null);
        city(cities, "Lisbon", "PT", null);
        city(cities, "Milan", "IT", null);
        city(cities, "Stockholm", "SE", null);
        city(cities, "Zurich", "CH", null, "zürich");
        city(cities, "Brussels", "BE", null);
        city(cities, "Bucharest", "RO", null);
        city(cities, "Warsaw", "PL", null);
        city(cities, "Tel Aviv", "IL", null, "tel-aviv");
        city(cities, "Dubai", "AE", null);
        city(cities, "Bengaluru", "IN", "KA", "bangalore");
        city(cities, "Mumbai", "IN", "MH");
        city(cities, "Pune", "IN", "MH");
        city(cities, "Hyderabad", "IN", "TG");
        city(cities, "Chennai", "IN", "TN");
        city(cities, "Gurugram", "IN", "HR", "gurgaon");
        city(cities, "Noida", "IN", "UP");
        city(cities, "Tokyo", "JP", null);
        city(cities, "Sydney", "AU", "NSW");
        city(cities, "Melbourne", "AU", "VIC");
        city(cities, "Auckland", "NZ", null);
        city(cities, "Toronto", "CA", "ON");
        city(cities, "Vancouver", "CA", "BC");
        city(cities, "Montreal", "CA", "QC", "montréal");
        city(cities, "Mexico City", "MX", null, "cdmx", "ciudad de mexico", "ciudad de méxico");
        city(cities, "São Paulo", "BR", null, "sao paulo");
        city(cities, "Santiago", "CL", null);
        return Map.copyOf(cities);
    }

    private static void city(Map<String, City> cities, String name, String country, String region, String... aliases) {
        City city = new City(name, country, region);
        cities.put(key(name), city);
        for (String alias : aliases) {
            cities.put(alias, city);
        }
    }
}
