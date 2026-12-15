package com.jobtracker.labels;

public record Explanation(FamilyDecision family, SeniorityDecision seniority) {

    public Labels labels() {
        return new Labels(family.roleFamily(), seniority.seniority());
    }

    public String summary() {
        return "family %s by %s%s; seniority %s by %s%s".formatted(
                family.roleFamily(), family.rule(), quoted(family.evidence()),
                seniority.seniority(), seniority.rule(), quoted(seniority.evidence()));
    }

    private static String quoted(String evidence) {
        return evidence.isEmpty() ? "" : " \"" + evidence + "\"";
    }
}
