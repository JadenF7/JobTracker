package com.jobtracker.locations;

import java.util.List;

public record ProviderData(List<ProviderPlace> addresses, List<String> locationTexts, String countryCode,
                           List<String> officeNames, String workplaceType, boolean trusted,
                           boolean officesUnavailable) {

    private static final ProviderData NONE = new ProviderData(List.of(), List.of(), null, List.of(), null, false,
            false);

    public ProviderData {
        addresses = List.copyOf(addresses);
        locationTexts = List.copyOf(locationTexts);
        officeNames = List.copyOf(officeNames);
    }

    public static ProviderData none() {
        return NONE;
    }

    public static ProviderData ashby(List<ProviderPlace> addresses, String workplaceType) {
        return new ProviderData(addresses, List.of(), null, List.of(), workplaceType, true, false);
    }

    public static ProviderData lever(String countryCode, List<String> locationTexts, String workplaceType) {
        return new ProviderData(List.of(), locationTexts, countryCode, List.of(), workplaceType, true, false);
    }

    public static ProviderData greenhouse(List<String> officeNames) {
        return new ProviderData(List.of(), List.of(), null, officeNames, null, false, false);
    }

    public static ProviderData greenhouseWithoutOffices() {
        return new ProviderData(List.of(), List.of(), null, List.of(), null, false, true);
    }
}
