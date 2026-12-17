package com.jobtracker.locations;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class LocationCodes {

    private LocationCodes() {
    }

    public static boolean isCountry(String code) {
        String upper = code == null ? "" : code.toUpperCase(Locale.ROOT);
        return upper.length() == 2 && Places.isoCode(upper).filter(upper::equals).isPresent();
    }

    public static String countryName(String code) {
        String name = Locale.of("", code).getDisplayCountry(Locale.ENGLISH);
        return name.isBlank() ? code : name;
    }

    public static String usStateName(String code) {
        return Places.stateDisplayName(code).orElse(code);
    }

    public static List<String> usStatesByName() {
        return Places.stateCodes().stream().sorted(Comparator.comparing(LocationCodes::usStateName)).toList();
    }

    public static boolean isUsState(String code) {
        return code != null && code.length() == 2 && Places.stateCode(code).isPresent();
    }
}
