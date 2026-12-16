package com.jobtracker.locations;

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

    public static boolean isUsState(String code) {
        return code != null && code.length() == 2 && Places.stateCode(code).isPresent();
    }
}
