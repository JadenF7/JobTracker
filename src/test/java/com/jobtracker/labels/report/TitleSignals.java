package com.jobtracker.labels.report;

import com.jobtracker.labels.Labels;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.util.regex.Pattern;

final class TitleSignals {

    static final Pattern SENIOR_WORDS = Pattern.compile(
            "\\b(senior|sr|staff|principal|lead|distinguished)\\b");
    static final Pattern EARLY_CAREER_WORDS = Pattern.compile(
            "\\b(intern|internship|new (college )?grad\\w*|graduate|early career|entry|junior|apprentice\\w*|"
                    + "co-?op|campus|university|college)\\b");
    static final Pattern NON_TECH_WORDS = Pattern.compile(
            "\\b(recruit\\w*|sourcer|marketing|marketer|advocate|sales|account executive|assistant|strategist|"
                    + "writer|technician|designer|counsel|paralegal)\\b");
    static final Pattern TECH_JOB_NOUNS = Pattern.compile(
            "\\b(engineer\\w*|developer|programmer|scientist|swe|sde)\\b");

    private TitleSignals() {
    }

    static boolean visible(Labels labels) {
        return labels.roleFamily() != RoleFamily.OTHER;
    }

    static boolean earlyCareer(Labels labels) {
        return visible(labels)
                && (labels.seniority() == Seniority.INTERN || labels.seniority() == Seniority.ENTRY);
    }

    static boolean mid(Labels labels) {
        return visible(labels) && labels.seniority() == Seniority.MID;
    }
}
