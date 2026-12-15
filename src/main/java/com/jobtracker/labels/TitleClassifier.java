package com.jobtracker.labels;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TitleClassifier {

    public static final int CLASSIFIER_VERSION = 2;

    private static final Pattern EXCLUDED = Pattern.compile(
            "\\b(sales|solutions?|customer|support|field|value|community|presales|pre-sales|legal|backline)"
                    + "\\s+engineer(ing)?\\b"
                    + "|\\barchitect\\b"
                    + "|\\b(product|program|project)\\s+manag(er|ement)\\b");

    private static final List<FamilyPattern> FAMILY_PATTERNS = List.of(
            new FamilyPattern(RoleFamily.ENGINEERING_MANAGEMENT,
                    "\\bengineering\\s+manager\\b"
                            + "|\\bmanager,?\\s+(software\\s+)?engineering\\b"
                            + "|\\bdirector\\b.*\\bengineering\\b"
                            + "|\\bhead\\s+of\\s+engineering\\b"
                            + "|\\bvp\\b.*\\bengineering\\b"),
            new FamilyPattern(RoleFamily.SECURITY,
                    "\\bsecurity\\s+(\\w+\\s+)?engineer"
                            + "|\\bsecops\\b|\\bappsec\\b|\\bapplication\\s+security\\b"
                            + "|\\bdetection\\s+(and|&)\\s+response\\b"),
            new FamilyPattern(RoleFamily.AI_ML,
                    "\\bmachine\\s+learning\\b|\\bml\\b|\\bai\\s+engineer|\\bllm"
                            + "|\\bapplied\\s+scientist\\b|\\bresearch\\s+(engineer|scientist)\\b"
                            + "|\\bcomputer\\s+vision\\b|\\bdeep\\s+learning\\b|\\bnlp\\b"
                            + "|\\b(post|pre)-training\\b|\\brl\\b"),
            new FamilyPattern(RoleFamily.DATA,
                    "\\bdata\\s+(\\w+\\s+)?(engineer|scientist|analyst)\\b|\\bdata\\s+science\\b"
                            + "|\\banalytics\\s+engineer\\b|\\bbusiness\\s+intelligence\\b"),
            new FamilyPattern(RoleFamily.INFRASTRUCTURE,
                    "\\bdevops\\b|\\bsite\\s+reliability\\b|\\bsre\\b"
                            + "|\\b(platform|infrastructure|cloud|network)\\s+engineer"),
            new FamilyPattern(RoleFamily.SOFTWARE,
                    "\\bsoftware\\s+(engineer|engineering|developer)\\b|\\bdeveloper\\b"
                            + "|\\b(back-?end|front-?end|full[\\s-]?stack|ios|android|mobile|embedded|firmware)"
                            + "\\s+(\\w+\\s+)?engineer"
                            + "|\\bsdet\\b|\\bforward\\s+deployed\\b|\\bmember\\s+of\\s+technical\\s+staff\\b"));

    private static final Pattern HEAD_SEPARATOR = Pattern.compile("[,(:]|\\s-|-\\s");
    private static final Pattern GENERIC_ENGINEER = Pattern.compile(
            "^((senior|sr\\.?|staff\\+?|principal|lead|junior|jr\\.?)\\s+)*engineer(\\s+(i{1,3}|[123]))?$");

    public Labels classify(String title) {
        return explain(title).labels();
    }

    public Explanation explain(String title) {
        if (title == null || title.isBlank()) {
            return new Explanation(new FamilyDecision(RoleFamily.OTHER, FamilyRule.NONE, ""),
                    new SeniorityDecision(Seniority.NOT_STATED, SeniorityRule.NONE, ""));
        }
        String lower = title.replace('–', '-').replace('—', '-').strip().replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
        return new Explanation(roleFamily(lower), SeniorityResolver.resolve(lower));
    }

    private static FamilyDecision roleFamily(String lower) {
        Matcher excluded = EXCLUDED.matcher(lower);
        if (excluded.find()) {
            return new FamilyDecision(RoleFamily.OTHER, FamilyRule.EXCLUDED, excluded.group());
        }
        for (FamilyPattern rule : FAMILY_PATTERNS) {
            Matcher matcher = rule.pattern().matcher(lower);
            if (matcher.find()) {
                return new FamilyDecision(rule.family(), FamilyRule.PATTERN, matcher.group());
            }
        }
        String head = HEAD_SEPARATOR.split(lower, 2)[0].strip();
        return GENERIC_ENGINEER.matcher(head).matches()
                ? new FamilyDecision(RoleFamily.SOFTWARE, FamilyRule.GENERIC_ENGINEER, head)
                : new FamilyDecision(RoleFamily.OTHER, FamilyRule.NONE, "");
    }

    private record FamilyPattern(RoleFamily family, Pattern pattern) {
        FamilyPattern(RoleFamily family, String regex) {
            this(family, Pattern.compile(regex));
        }
    }
}
