package com.jobtracker.alerts;

public enum AlertFrequency {
    INSTANT("Instant"),
    DAILY("Daily digest");

    private final String label;

    AlertFrequency(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
