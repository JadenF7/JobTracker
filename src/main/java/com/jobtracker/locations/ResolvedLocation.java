package com.jobtracker.locations;

public record ResolvedLocation(String countryCode, String regionCode, String city, String rawLocation,
                               LocationSource source) {

    boolean covers(ResolvedLocation other) {
        return countryCode.equals(other.countryCode)
                && (other.regionCode == null || other.regionCode.equals(regionCode))
                && (other.city == null || other.city.equalsIgnoreCase(city == null ? "" : city));
    }

    String key() {
        return countryCode + "/" + (regionCode == null ? "" : regionCode) + "/" + (city == null ? "" : city) + "/"
                + source + "/" + (rawLocation == null ? "" : rawLocation);
    }
}
