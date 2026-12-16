package com.jobtracker.locations;

public enum RemoteScope {
    WORLDWIDE, NATIONWIDE, STATE, CITY, RESTRICTED, PROVIDER_COUNTRY_ONLY, REGION, UNKNOWN;

    public boolean openAcrossCountry() {
        return this == WORLDWIDE || this == NATIONWIDE;
    }
}
