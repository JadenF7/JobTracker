package com.jobtracker.labels;

public class TitleClassifier {

    public static final int CLASSIFIER_VERSION = 3;

    public Labels classify(String title) {
        return explain(title).labels();
    }

    public Explanation explain(String title) {
        if (title == null || title.isBlank()) {
            return new Explanation(new FamilyDecision(RoleFamily.OTHER, FamilyRule.NONE, ""),
                    new SeniorityDecision(Seniority.NOT_STATED, SeniorityRule.NONE, ""));
        }
        String normalized = TitleNormalizer.normalize(title);
        return new Explanation(FamilyResolver.resolve(normalized), SeniorityResolver.resolve(normalized));
    }
}
