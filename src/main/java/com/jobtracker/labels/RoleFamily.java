package com.jobtracker.labels;

public enum RoleFamily {
    SOFTWARE("Software"),
    AI_ML("AI / ML"),
    DATA("Data"),
    INFRASTRUCTURE("Infrastructure"),
    SECURITY("Security"),
    ENGINEERING_MANAGEMENT("Engineering management"),
    OTHER("Other");

    private final String label;

    RoleFamily(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
