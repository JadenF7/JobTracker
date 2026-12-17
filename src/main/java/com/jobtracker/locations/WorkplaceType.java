package com.jobtracker.locations;

import java.util.Locale;

public enum WorkplaceType {
    REMOTE("Remote"), HYBRID("Hybrid"), ON_SITE("On-site"), UNKNOWN("Unknown");

    private final String label;

    WorkplaceType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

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
