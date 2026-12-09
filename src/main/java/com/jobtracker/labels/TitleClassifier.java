package com.jobtracker.labels;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class TitleClassifier {

    public static final int CLASSIFIER_VERSION = 1;

    private static final Pattern EXCLUDED = Pattern.compile(
            "\\b(sales|solutions?|customer|support|field|value|community|presales|pre-sales|legal|backline)"
                    + "\\s+engineer(ing)?\\b"
                    + "|\\barchitect\\b"
                    + "|\\b(product|program|project)\\s+manag(er|ement)\\b");

    private static final List<FamilyRule> FAMILY_RULES = List.of(
            new FamilyRule(RoleFamily.ENGINEERING_MANAGEMENT,
                    "\\bengineering\\s+manager\\b"
                            + "|\\bmanager,?\\s+(software\\s+)?engineering\\b"
                            + "|\\bdirector\\b.*\\bengineering\\b"
                            + "|\\bhead\\s+of\\s+engineering\\b"
                            + "|\\bvp\\b.*\\bengineering\\b"),
            new FamilyRule(RoleFamily.SECURITY,
                    "\\bsecurity\\s+(\\w+\\s+)?engineer"
                            + "|\\bsecops\\b|\\bappsec\\b|\\bapplication\\s+security\\b"
                            + "|\\bdetection\\s+(and|&)\\s+response\\b"),
            new FamilyRule(RoleFamily.AI_ML,
                    "\\bmachine\\s+learning\\b|\\bml\\b|\\bai\\s+engineer|\\bllm"
                            + "|\\bapplied\\s+scientist\\b|\\bresearch\\s+(engineer|scientist)\\b"
                            + "|\\bcomputer\\s+vision\\b|\\bdeep\\s+learning\\b|\\bnlp\\b"
                            + "|\\b(post|pre)-training\\b|\\brl\\b"),
            new FamilyRule(RoleFamily.DATA,
                    "\\bdata\\s+(\\w+\\s+)?(engineer|scientist|analyst)\\b|\\bdata\\s+science\\b"
                            + "|\\banalytics\\s+engineer\\b|\\bbusiness\\s+intelligence\\b"),
            new FamilyRule(RoleFamily.INFRASTRUCTURE,
                    "\\bdevops\\b|\\bsite\\s+reliability\\b|\\bsre\\b"
                            + "|\\b(platform|infrastructure|cloud|network)\\s+engineer"),
            new FamilyRule(RoleFamily.SOFTWARE,
                    "\\bsoftware\\s+(engineer|engineering|developer)\\b|\\bdeveloper\\b"
                            + "|\\b(back-?end|front-?end|full[\\s-]?stack|ios|android|mobile|embedded|firmware)"
                            + "\\s+(\\w+\\s+)?engineer"
                            + "|\\bsdet\\b|\\bforward\\s+deployed\\b|\\bmember\\s+of\\s+technical\\s+staff\\b"));

    private static final Pattern HEAD_SEPARATOR = Pattern.compile("[,(:]|\\s-|-\\s");
    private static final Pattern GENERIC_ENGINEER = Pattern.compile(
            "^((senior|sr\\.?|staff\\+?|principal|lead|junior|jr\\.?)\\s+)*engineer(\\s+(i{1,3}|[123]))?$");

    private static final String NUMBERED_ROLE = "\\b(engineer|scientist|developer|analyst|representative)\\s+";
    private static final Pattern INTERN = Pattern.compile("\\bintern(s|ship|ships)?\\b|\\bco-?op\\b|\\bstudent\\b");
    private static final Pattern ENTRY = Pattern.compile(
            "\\bnew\\s+grad|\\bgraduate\\b|\\bearly\\s+career\\b|\\bentry[\\s-]level\\b|\\bjunior\\b|\\bjr\\b"
                    + "|\\bassociate\\s+(\\w+\\s+)?engineer\\b|" + NUMBERED_ROLE + "1\\b");
    private static final Pattern MID = Pattern.compile(
            "\\bmid[\\s-]level\\b|\\bintermediate\\b|" + NUMBERED_ROLE + "2\\b");
    private static final Pattern SENIOR = Pattern.compile(
            "\\bsenior\\b|\\bsr\\b|\\blead\\b(?!\\s+generation)|" + NUMBERED_ROLE + "3\\b");
    private static final Pattern STAFF_PLUS = Pattern.compile("\\bstaff\\b|\\bprincipal\\b|\\bdistinguished\\b|\\bfellow\\b");
    private static final Pattern SENIOR_STAFF = Pattern.compile("\\b(senior|sr\\.?)\\s+(staff|principal)\\b");
    private static final Pattern MEMBER_OF_TECHNICAL_STAFF = Pattern.compile("(?i)member\\s+of\\s+technical\\s+staff");
    private static final Pattern ROMAN_I = Pattern.compile("\\bI\\b");
    private static final Pattern ROMAN_II = Pattern.compile("\\bII\\b");
    private static final Pattern ROMAN_III = Pattern.compile("\\bIII\\b");

    public Labels classify(String title) {
        if (title == null || title.isBlank()) {
            return new Labels(RoleFamily.OTHER, Seniority.NOT_STATED);
        }
        String normalized = title.replace('–', '-').replace('—', '-').strip().replaceAll("\\s+", " ");
        String lower = normalized.toLowerCase(Locale.ROOT);
        return new Labels(roleFamily(lower), seniority(normalized, lower));
    }

    private static RoleFamily roleFamily(String lower) {
        if (EXCLUDED.matcher(lower).find()) {
            return RoleFamily.OTHER;
        }
        for (FamilyRule rule : FAMILY_RULES) {
            if (rule.pattern().matcher(lower).find()) {
                return rule.family();
            }
        }
        String head = HEAD_SEPARATOR.split(lower, 2)[0].strip();
        return GENERIC_ENGINEER.matcher(head).matches() ? RoleFamily.SOFTWARE : RoleFamily.OTHER;
    }

    private static Seniority seniority(String normalized, String lower) {
        String cased = MEMBER_OF_TECHNICAL_STAFF.matcher(normalized).replaceAll("");
        String text = MEMBER_OF_TECHNICAL_STAFF.matcher(lower).replaceAll("");

        if (INTERN.matcher(text).find()) {
            return Seniority.INTERN;
        }
        if (ENTRY.matcher(text).find() || ROMAN_I.matcher(cased).find()) {
            return Seniority.ENTRY;
        }
        text = SENIOR_STAFF.matcher(text).replaceAll("$2");
        if (MID.matcher(text).find() || ROMAN_II.matcher(cased).find()) {
            return Seniority.MID;
        }
        if (SENIOR.matcher(text).find() || ROMAN_III.matcher(cased).find()) {
            return Seniority.SENIOR;
        }
        if (STAFF_PLUS.matcher(text).find()) {
            return Seniority.STAFF_PLUS;
        }
        return Seniority.NOT_STATED;
    }

    private record FamilyRule(RoleFamily family, Pattern pattern) {
        FamilyRule(RoleFamily family, String regex) {
            this(family, Pattern.compile(regex));
        }
    }
}
