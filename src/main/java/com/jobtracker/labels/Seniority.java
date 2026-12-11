package com.jobtracker.labels;

public enum Seniority {
    INTERN("Intern"),
    ENTRY("Entry"),
    MID("Mid"),
    SENIOR("Senior"),
    STAFF_PLUS("Staff+"),
    NOT_STATED("Not stated");

    private final String label;

    Seniority(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
