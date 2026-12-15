package com.jobtracker.labels;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class OccupationFinder {

    private static final Pattern SEGMENT_SEPARATOR = Pattern.compile("[,;:|()\\[\\]]|\\s-|-\\s");
    private static final Pattern INLINE_PARENTHESES = Pattern.compile("\\(([^()]{1,20})\\)(?=\\s*[\\p{L}])");
    private static final Pattern PHRASE_BOUNDARY = Pattern.compile(
            "\\b(?:to|for|of|at|with|in|on|within|supporting|reporting)\\b");

    static final String STAFF_MEMBERSHIP = "member\\s+of\\s+(?:the\\s+)?(?:[\\w&-]+\\s+){0,3}?staff";

    private static final List<HeadNoun> HEADS = List.of(
            new HeadNoun(OccupationKind.STAFF_MEMBER, STAFF_MEMBERSHIP),
            new HeadNoun(OccupationKind.SOFTWARE_TITLE, "mts|sdet|sde"),
            new HeadNoun(OccupationKind.MANAGEMENT,
                    "manager|mgr|director|head\\s+of|vp|vice\\s+president|chief\\s+\\w+\\s+officer|cto"),
            new HeadNoun(OccupationKind.ENGINEER, "engineers?(?:\\s+in\\s+test)?|technologist|sre|testers?"),
            new HeadNoun(OccupationKind.LEAD, "tech(?:nical)?\\s+lead|lead|leader|expert|modell?er"),
            new HeadNoun(OccupationKind.DEVELOPER, "developers?"),
            new HeadNoun(OccupationKind.PROGRAMMER, "programmers?"),
            new HeadNoun(OccupationKind.SCIENTIST, "scientists?"),
            new HeadNoun(OccupationKind.RESEARCHER, "researchers?"),
            new HeadNoun(OccupationKind.ANALYST, "analysts?"),
            new HeadNoun(OccupationKind.TRAINEE, "interns?|internships?|co-?op|apprentice"),
            new HeadNoun(OccupationKind.NON_TECH,
                    "recruiters?|sourcer|coordinator|designer|marketer|advocate|evangelist|strategist|specialist"
                            + "|consultant|assistant|partner|writer|technician|counsel|attorney|lawyer|paralegal"
                            + "|representative|executive|accountant|operator|inspector|administrator|generalist"
                            + "|planner|buyer|editor|producer|officer|trainer|instructor|ambassador|agent"
                            + "|associate|architect|educator|commander"));

    private static final Pattern HEAD = Pattern.compile("\\b(?:" + String.join("|",
            HEADS.stream().map(head -> "(" + head.regex() + ")").toList()) + ")\\b");

    private OccupationFinder() {
    }

    static List<String> segments(String normalized) {
        List<String> segments = new ArrayList<>();
        String text = INLINE_PARENTHESES.matcher(normalized).replaceAll(" $1 ");
        for (String segment : SEGMENT_SEPARATOR.split(text)) {
            if (!segment.isBlank()) {
                segments.add(segment.strip());
            }
        }
        return segments;
    }

    static Optional<Occupation> find(String normalized) {
        List<String> segments = segments(normalized);
        for (int index = 0; index < segments.size(); index++) {
            Optional<Occupation> occupation = inSegment(segments, index);
            if (occupation.isPresent()) {
                return occupation;
            }
        }
        return Optional.empty();
    }

    private static Optional<Occupation> inSegment(List<String> segments, int index) {
        String segment = segments.get(index);
        Matcher head = HEAD.matcher(segment);
        if (!head.find()) {
            return Optional.empty();
        }
        int phraseEnd = phraseEnd(segment, head.end());
        int start = head.start();
        int end = head.end();
        OccupationKind kind = kindOf(head);
        while (head.find() && head.start() < phraseEnd) {
            start = head.start();
            end = head.end();
            kind = kindOf(head);
        }
        return Optional.of(new Occupation(kind, segment.substring(start, end),
                segment.substring(0, start).strip(), segment.substring(end).strip(), index, segments));
    }

    private static int phraseEnd(String segment, int from) {
        Matcher boundary = PHRASE_BOUNDARY.matcher(segment);
        while (boundary.find(from)) {
            if (!isPartOfHead(segment, boundary.start())) {
                return boundary.start();
            }
            from = boundary.end();
        }
        return segment.length();
    }

    private static boolean isPartOfHead(String segment, int position) {
        Matcher head = HEAD.matcher(segment);
        while (head.find()) {
            if (head.start() < position && position < head.end()) {
                return true;
            }
        }
        return false;
    }

    private static OccupationKind kindOf(Matcher matcher) {
        for (int group = 1; group <= HEADS.size(); group++) {
            if (matcher.group(group) != null) {
                return HEADS.get(group - 1).kind();
            }
        }
        throw new IllegalStateException("Head noun matched no group: " + matcher.group());
    }

    private record HeadNoun(OccupationKind kind, String regex) {
    }
}
