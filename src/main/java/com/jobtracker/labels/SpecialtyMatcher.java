package com.jobtracker.labels;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SpecialtyMatcher {

    static final Pattern SECURITY_NON_TECH = Pattern.compile(
            "\\b(?:grc|compliance|risks?|assurance|insider|industrial|supply\\s+chain|sourcing|governance|third[\\s-]party"
                    + "|audit\\w*|national\\s+security|corporate\\s+security|event\\s+security|investigat\\w+|escort"
                    + "|liaison|workplace|safety\\s+(?:and|&)\\s+security|sales|marketing|design|legal|trust)\\b");
    static final Pattern ENGINEER_SECURITY_NON_TECH = Pattern.compile(
            "\\b(?:insider|corporate\\s+security|national\\s+security|event\\s+security|sales|marketing|legal)\\b");

    private static final List<Signal> SPECIALTIES = List.of(
            new Signal(RoleFamily.SECURITY,
                    "\\b(?:security|cybersecurity|cyber|appsec|secops|red\\s+team|threat\\w*|vulnerabilit\\w+"
                            + "|offensive|penetration|pentest\\w*|detection\\s+(?:and|&)\\s+response"
                            + "|incident\\s+response)\\b"),
            new Signal(RoleFamily.AI_ML,
                    "\\bmachine\\s+learning\\b|\\bml\\b|\\bgenai\\b|\\bllms?\\b|\\bapplied\\s+scientist"
                            + "|\\bai\\s+(?:research\\w*|engineer\\w*|programmer|scientist|foundations?|core|infrastructure"
                            + "|performance|inference|systems?|agents?|safety)\\b|\\bapplied\\s+ai\\b"
                            + "|\\bresearch\\s+(?:engineer|scientist)|\\bcomputer\\s+vision\\b|\\bdeep\\s+learning\\b"
                            + "|\\bnlp\\b|\\b(?:post|pre)-training\\b|\\brl\\b|\\breinforcement\\s+learning\\b"
                            + "|\\bfoundation\\s+models?\\b"),
            new Signal(RoleFamily.DATA,
                    "\\bdata\\s+(?:\\w+\\s+)?(?:engineer\\w*|scientists?|science|analysts?|analytics)\\b"
                            + "|\\banalytics\\s+engineer|\\bbusiness\\s+intelligence\\b|\\bbi\\s+(?:engineer|analyst|developer)"),
            new Signal(RoleFamily.INFRASTRUCTURE,
                    "\\bdevops\\b|\\bsite\\s+reliability\\b|\\bsre\\b"
                            + "|\\b(?:platform|infrastructure|cloud|network|productivity)\\s+engineer"
                            + "|\\b(?:developer|engineering)\\s+(?:experience|productivity|tooling|tools)\\b|\\bdevex\\b"));

    private static final List<Signal> STRONG_TEAM_SIGNALS = List.of(
            new Signal(RoleFamily.SECURITY,
                    "\\bsecurity\\s+(\\w+\\s+)?engineer|\\bsecops\\b|\\bappsec\\b|\\bapplication\\s+security\\b"
                            + "|\\bdetection\\s+(and|&)\\s+response\\b"),
            new Signal(RoleFamily.AI_ML,
                    "\\bmachine\\s+learning\\b|\\bml\\b|\\bai\\s+engineer|\\bllm|\\bapplied\\s+scientist\\b"
                            + "|\\bresearch\\s+(engineer|scientist)\\b|\\bcomputer\\s+vision\\b|\\bdeep\\s+learning\\b"
                            + "|\\bnlp\\b|\\b(post|pre)-training\\b|\\brl\\b"),
            new Signal(RoleFamily.DATA,
                    "\\bdata\\s+(\\w+\\s+)?(engineer|scientist|analyst)\\b|\\bdata\\s+science\\b|\\banalytics\\s+engineer\\b"
                            + "|\\bbusiness\\s+intelligence\\b"),
            new Signal(RoleFamily.INFRASTRUCTURE,
                    "\\bdevops\\b|\\bsite\\s+reliability\\b|\\bsre\\b|\\b(platform|infrastructure|cloud|network)\\s+engineer"));

    private static final Pattern EXPLICIT_SOFTWARE = Pattern.compile("\\bsoftware\\b|\\bforward\\s+deployed\\b");
    private static final Pattern SOFTWARE_SPECIALTY = Pattern.compile(
            "\\b(?:back-?end|front-?end|full[\\s-]?stack|ios|android|mobile|embedded|firmware|web|api|compiler"
                    + "|kernel|graphics|gameplay|game|rendering|distributed\\s+systems|sdk|ui|test\\s+automation"
                    + "|java|python|golang|rust|ruby|scala|kotlin|swift|typescript|javascript|react|node(?:\\.js)?"
                    + "|php|\\.net|salesforce|unity|unreal|runtime|anti-cheat)\\b|\\bc\\+\\+|\\bc#");
    private static final Pattern STRONG_HARDWARE = Pattern.compile(
            "\\b(?:hardware|hw|mechanical|electrical|electronics?|manufacturing|industrial|civil|chemical|structural"
                    + "|structures|materials|propulsion|avionics|rf|antennas?|optical|optics|thermal|battery|batteries"
                    + "|facilit(?:y|ies)|construction|hvac|mechatronics|asic|fpga|silicon|analog|pcba?|aerospace|chip\\s+design|rtl"
                    + "|gnc|closures|interiors|seatbelts|chassis|metrology|dft|nuclear|hydraulics?|cnc|cmm|plc"
                    + "|foundry|machining|welding|nc|composites?|solar|wafers?|smt|turbomachinery|powertrain"
                    + "|drive\\s+unit|environmental|ehs|health\\s+(?:and|&)\\s+safety)\\b");
    private static final Pattern AMBIGUOUS_HARDWARE = Pattern.compile(
            "\\b(?:test|power|mission|plant|maintenance|packaging|supplier|assembly|gse|flight|satellites?|vehicles?"
                    + "|energy|charging|motors?|chips?|body)\\b");

    private SpecialtyMatcher() {
    }

    static Optional<Match> specialty(String text) {
        return specialty(text, SECURITY_NON_TECH);
    }

    static Optional<Match> specialty(String text, Pattern securityVeto) {
        for (Signal signal : SPECIALTIES) {
            Optional<String> evidence = find(signal.pattern(), text);
            if (evidence.isPresent()
                    && (signal.family() != RoleFamily.SECURITY || !securityVeto.matcher(text).find())) {
                return Optional.of(new Match(signal.family(), evidence.get()));
            }
        }
        return Optional.empty();
    }

    static Optional<Match> strongTeamSignal(String text) {
        for (Signal signal : STRONG_TEAM_SIGNALS) {
            Optional<String> evidence = find(signal.pattern(), text);
            if (evidence.isPresent()) {
                return Optional.of(new Match(signal.family(), evidence.get()));
            }
        }
        return Optional.empty();
    }

    static Optional<String> explicitSoftware(String text) {
        return find(EXPLICIT_SOFTWARE, text);
    }

    static Optional<String> softwareSpecialty(String text) {
        return find(SOFTWARE_SPECIALTY, text);
    }

    static Optional<String> software(String text) {
        return explicitSoftware(text).or(() -> softwareSpecialty(text));
    }

    static Optional<String> strongHardware(String text) {
        return find(STRONG_HARDWARE, text);
    }

    static Optional<String> hardware(String text) {
        return strongHardware(text).or(() -> find(AMBIGUOUS_HARDWARE, text));
    }

    static Optional<String> find(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? Optional.of(matcher.group()) : Optional.empty();
    }

    record Match(RoleFamily family, String evidence) {
    }

    private record Signal(RoleFamily family, Pattern pattern) {
        Signal(RoleFamily family, String regex) {
            this(family, Pattern.compile(regex));
        }
    }
}
