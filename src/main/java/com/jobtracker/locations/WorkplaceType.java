package com.jobtracker.locations;

import java.util.Locale;

public enum WorkplaceType {
    REMOTE, HYBRID, ON_SITE, UNKNOWN;

    static WorkplaceType fromProvider(String value) {
        if (value == null) {
            return UNKNOWN;
        }
        return switch (value.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "")) {
            case "remote" -> REMOTE;
            case "hybrid" -> HYBRID;
            case "onsite", "inoffice", "inperson" -> ON_SITE;
            default -> UNKNOWN;
        };
    }
}
