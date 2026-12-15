package com.jobtracker.labels;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class SeniorityResolver {

    private static final List<LevelExpression> VOCABULARY = List.of(
            new LevelExpression(Seniority.STAFF_PLUS, "(?:senior|sr)\\.?\\s+(?:staff|principal)"),
            new LevelExpression(Seniority.ENTRY,
                    "new\\s+grad\\w*|graduate|early[\\s-]career|entry[\\s-]level|junior|jr"),
            new LevelExpression(Seniority.ENTRY, "associate", "associate\\s+(?:\\w+\\s+)?engineer"),
            new LevelExpression(Seniority.MID, "mid[\\s-]level|intermediate|mid", "mid[\\s-]level|intermediate"),
            new LevelExpression(Seniority.SENIOR, "senior|sr|lead(?!\\s+generation)(?![\\s-]+to[\\s-]+cash)"),
            new LevelExpression(Seniority.STAFF_PLUS, "staff|principal|distinguished|technical\\s+fellow"));

    private static final String RANGE_WORD = VOCABULARY.stream()
            .map(expression -> "(?:" + expression.range().pattern() + ")")
            .collect(Collectors.joining("|"));
    private static final String JOB_NOUN = "(?:engineer|scientist|developer|analyst|representative|programmer"
            + "|sdet|sde|swe)(?:\\s+in\\s+test)?";
    private static final String STEP = "(iii|ii|i|[123])";

    private static final Pattern INTERNSHIP = Pattern.compile("\\bintern(s|ship|ships)?\\b|\\bco-?op\\b|\\bstudent\\b");
    private static final Pattern MEMBER_OF_STAFF = Pattern.compile("\\bmember\\s+of\\s+(the\\s+)?(\\w+\\s+)?staff\\b");
    private static final Pattern WORD_RANGE = Pattern.compile(
            "\\b(" + RANGE_WORD + ")\\.?\\s*(?:/|\\+|&|\\bto\\b|\\bor\\b|\\band\\b)\\s*(" + RANGE_WORD + ")\\b");
    private static final Pattern LADDER = Pattern.compile(
            "\\b" + JOB_NOUN + "[\\s(-]+" + STEP + "(?:\\s*(?:/|-|\\bto\\b)\\s*" + STEP + ")?\\b");
    private static final Pattern NOT_A_LADDER_STEP = Pattern.compile(
            "^(?:\\s*\\+?\\s*-?\\s*(?:years?|yrs?|months?|mos?)\\b"
                    + "|\\s*[-/]\\s*\\d+\\+?\\s*(?:years?|yrs?|months?|mos?)\\b"
                    + "|\\.\\d"
                    + "|\\s*/\\s*o\\b)");

    private SeniorityResolver() {
    }

    static SeniorityDecision resolve(String lower) {
        String text = MEMBER_OF_STAFF.matcher(lower).replaceAll(" ");

        Matcher internship = INTERNSHIP.matcher(text);
        if (internship.find()) {
            return new SeniorityDecision(Seniority.INTERN, SeniorityRule.INTERNSHIP, internship.group());
        }

        Matcher wordRange = WORD_RANGE.matcher(text);
        if (wordRange.find()) {
            Seniority first = rangeEndpoint(wordRange.group(1));
            Seniority second = rangeEndpoint(wordRange.group(2));
            if (isBroadRange(first, second)) {
                return new SeniorityDecision(Seniority.NOT_STATED, SeniorityRule.BROAD_RANGE, wordRange.group());
            }
            return new SeniorityDecision(lower(first, second), SeniorityRule.WORD_RANGE, wordRange.group());
        }

        Optional<SeniorityDecision> explicit = VOCABULARY.stream()
                .map(expression -> expression.findExplicit(text))
                .flatMap(Optional::stream)
                .max(Comparator.comparingInt(decision -> rank(decision.seniority())));
        if (explicit.isPresent()) {
            return explicit.get();
        }

        Matcher ladder = LADDER.matcher(text);
        while (ladder.find()) {
            if (NOT_A_LADDER_STEP.matcher(text.substring(ladder.end())).find()) {
                continue;
            }
            Seniority first = ladderStep(ladder.group(1));
            if (ladder.group(2) == null) {
                return new SeniorityDecision(first, SeniorityRule.LADDER_NUMBER, ladder.group());
            }
            return new SeniorityDecision(lower(first, ladderStep(ladder.group(2))), SeniorityRule.LADDER_RANGE,
                    ladder.group());
        }

        return new SeniorityDecision(Seniority.NOT_STATED, SeniorityRule.NONE, "");
    }

    private static Seniority rangeEndpoint(String word) {
        return VOCABULARY.stream()
                .filter(expression -> expression.range().matcher(word).matches())
                .map(LevelExpression::level)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Unrecognized range endpoint: " + word));
    }

    private static Seniority ladderStep(String step) {
        return switch (step) {
            case "i", "1" -> Seniority.ENTRY;
            case "ii", "2" -> Seniority.MID;
            case "iii", "3" -> Seniority.SENIOR;
            default -> throw new IllegalArgumentException("Unknown ladder step: " + step);
        };
    }

    private static boolean isBroadRange(Seniority first, Seniority second) {
        return lower(first, second) == Seniority.ENTRY
                && Math.max(rank(first), rank(second)) >= rank(Seniority.SENIOR);
    }

    private static Seniority lower(Seniority first, Seniority second) {
        return rank(first) <= rank(second) ? first : second;
    }

    private static int rank(Seniority level) {
        return switch (level) {
            case ENTRY -> 1;
            case MID -> 2;
            case SENIOR -> 3;
            case STAFF_PLUS -> 4;
            case INTERN, NOT_STATED -> throw new IllegalArgumentException("Not a comparable career level: " + level);
        };
    }

    private record LevelExpression(Seniority level, Pattern range, Pattern explicit) {

        LevelExpression(Seniority level, String regex) {
            this(level, regex, regex);
        }

        LevelExpression(Seniority level, String rangeRegex, String explicitRegex) {
            this(level, Pattern.compile(rangeRegex), Pattern.compile("\\b(?:" + explicitRegex + ")\\b"));
        }

        Optional<SeniorityDecision> findExplicit(String text) {
            Matcher matcher = explicit.matcher(text);
            return matcher.find()
                    ? Optional.of(new SeniorityDecision(level, SeniorityRule.EXPLICIT_WORD, matcher.group()))
                    : Optional.empty();
        }
    }
}
