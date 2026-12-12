package com.jobtracker.tracker;

public enum ApplicationStatus {
    SAVED("Saved"),
    APPLIED("Applied"),
    ASSESSMENT("Assessment"),
    INTERVIEWING("Interviewing"),
    OFFER("Offer"),
    REJECTED("Rejected"),
    WITHDRAWN("Withdrawn");

    private final String label;

    ApplicationStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
