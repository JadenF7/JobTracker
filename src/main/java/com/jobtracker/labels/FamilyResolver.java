package com.jobtracker.labels;

import com.jobtracker.labels.SpecialtyMatcher.Match;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static com.jobtracker.labels.SpecialtyMatcher.ENGINEER_SECURITY_NON_TECH;
import static com.jobtracker.labels.SpecialtyMatcher.SECURITY_NON_TECH;
import static com.jobtracker.labels.SpecialtyMatcher.explicitSoftware;
import static com.jobtracker.labels.SpecialtyMatcher.find;
import static com.jobtracker.labels.SpecialtyMatcher.hardware;
import static com.jobtracker.labels.SpecialtyMatcher.software;
import static com.jobtracker.labels.SpecialtyMatcher.softwareSpecialty;
import static com.jobtracker.labels.SpecialtyMatcher.specialty;
import static com.jobtracker.labels.SpecialtyMatcher.strongHardware;
import static com.jobtracker.labels.SpecialtyMatcher.strongTeamSignal;

final class FamilyResolver {

    private static final Pattern EXCLUDED_PHRASE = Pattern.compile(
            "\\bdata\\s+cent(?:er|re)\\b|\\bdata\\s+entry\\b|\\bphysical\\s+security\\b|\\bsocial\\s+security\\b"
                    + "|\\bdeveloper\\s+(?:relations|advocacy)\\b|\\bdevrel\\b");
    private static final Pattern NON_TECH_SPECIALTY = Pattern.compile(
            "\\b(?:sales|solutions?|customer|support|field|value|community|presales|pre-sales|legal|backline"
                    + "|success|partner|implementation|escalation)\\s+(?:engineer|engineering|developer)\\b"
                    + "|\\b(?:product|program|project|marketing|account)\\s+manag(?:er|ement)\\b");
    private static final Pattern NON_SOFTWARE_DEVELOPER = Pattern.compile(
            "\\b(?:curriculum|content|course|courseware|instructional|exam|certification|business|real\\s+estate"
                    + "|property|talent|leadership)\\b");
    private static final Pattern NON_TECH_RESEARCH = Pattern.compile(
            "\\b(?:people|ux|user|design|social|behavioral|clinical|policy|economic|market)\\b");
    private static final Pattern NON_TECH_FUNCTION = Pattern.compile(
            "\\b(?:recruit\\w*|talent|marketing|sales|partnerships?|product|program|project|operations|strategy"
                    + "|design|people|finance|legal|compliance|community|content|events?|growth|enablement|customer"
                    + "|account|business|policy|communications|brand|social|support|success|education|training"
                    + "|deployment|production|engagement|outreach)\\b");
    private static final Pattern ALTERNATE_OCCUPATION = Pattern.compile(
            "\\b(?:architect|recruiter|sourcer|designer|writer|strategist|consultant|counsel|attorney|lawyer"
                    + "|paralegal|accountant|marketer|advocate|evangelist|coordinator|educator|instructor|trainer"
                    + "|editor|producer)s?\\b");
    private static final Pattern NOT_SOFTWARE_MANAGEMENT = Pattern.compile(
            "\\b(?:recruit\\w*|talent|account|marketing|customer|support|professional\\s+services|technical\\s+services"
                    + "|training|presales|quality|sourcing|systems\\s+engineering|system\\s+safety|controls|mep"
                    + "|material\\s+flow|component|asean|emea|apac)\\b");
    private static final Pattern MANAGEMENT_VETO = Pattern.compile(
            "\\b(?:recruit\\w*|talent|hr|human\\s+resources|people|business\\s+partner|product\\s+management"
                    + "|finance\\s+director|fp&a|sourcing|marketing\\s+operations)\\b");
    private static final Pattern NON_TECH_TRAINEE = Pattern.compile(
            "\\b(?:art|artist|design|designer|producer|product\\s+owner|mba|marketing|sales|finance|accounting|legal"
                    + "|people|recruiting|strategy|governance)\\b");
    private static final Pattern TECHNICAL_STAFF = Pattern.compile("^(?:technical|engineering|tech)?$");
    private static final Pattern STAFF_MEMBERSHIP_WORDS = Pattern.compile("^member\\s+of\\s+(?:the\\s+)?|\\s*staff$");
    private static final Pattern SOFTWARE_ENGINEER = Pattern.compile("\\bsoftware\\s+engineer(?:ing|s)?\\b");
    private static final Pattern SOFTWARE_ENGINEERING = Pattern.compile("\\bsoftware\\s+engineering\\b|\\bforward\\s+deployed\\b");
    private static final Pattern TECH_LEAD = Pattern.compile("\\btech(?:nical)?\\s+lead\\b");
    private static final Pattern TEAM_WORDS = Pattern.compile("\\b(?:team|engineering)\\b");
    private static final Pattern AI_WORD = Pattern.compile("\\bai\\b");
    private static final Pattern ENGINEERING_DOMAIN = Pattern.compile(
            "\\bengineering\\b|\\bengineers?\\b|\\bsoftware\\b|\\bsdet\\b|\\btech(?:nical)?\\s+lead\\b");
    private static final Pattern MANAGEMENT_WORDS = Pattern.compile(
            "\\b(?:manager|mgr|director|deputy|assistant|associate|regional|general|group|area|executive|vp)\\b");
    private static final Pattern TRAINEE_SOFTWARE = Pattern.compile("\\bdevelopers?\\b|\\bprogrammers?\\b|\\bsdet?\\b");
    private static final Pattern LEVEL_WORDS = Pattern.compile(
            "\\b(?:senior|sr|staff\\+?|principal|lead|junior|jr|associate|distinguished|new\\s+grad\\w*|graduate"
                    + "|early[\\s-]career|entry[\\s-]level|mid[\\s-]level|intermediate|summer|fall|spring|winter"
                    + "|i{1,3}|iv|[1-5]|\\d{4}|phd|ms|bs|ba|ma)\\b|[^\\p{L}\\p{N}\\s]");
    private static final Pattern EARLY_CAREER = Pattern.compile(
            "\\bnew\\s+grad\\w*|\\bgraduate\\b|\\bearly[\\s-]career\\b|\\bentry[\\s-]level\\b");

    private static final Set<OccupationKind> ENGINEERING_KINDS = EnumSet.of(OccupationKind.ENGINEER,
            OccupationKind.DEVELOPER, OccupationKind.PROGRAMMER, OccupationKind.SOFTWARE_TITLE,
            OccupationKind.RESEARCHER, OccupationKind.SCIENTIST);
    private static final Set<OccupationKind> RESEARCH_KINDS = EnumSet.of(
            OccupationKind.SCIENTIST, OccupationKind.RESEARCHER);
    private static final Set<OccupationKind> SPECIALIST_KINDS = EnumSet.of(
            OccupationKind.SCIENTIST, OccupationKind.RESEARCHER, OccupationKind.ANALYST, OccupationKind.PROGRAMMER);

    private FamilyResolver() {
    }

    static FamilyDecision resolve(String normalized) {
        Optional<Occupation> found = OccupationFinder.find(normalized);
        if (found.isEmpty()) {
            return withoutOccupation(normalized);
        }
        Occupation occupation = found.get();
        Optional<String> excluded = find(EXCLUDED_PHRASE, occupation.phrase());
        if (excluded.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.EXCLUDED_PHRASE, excluded.get());
        }
        FamilyDecision decision = byKind(occupation);
        if (occupation.kind() == OccupationKind.ANALYST && decision.roleFamily() == RoleFamily.SECURITY) {
            Optional<String> veto = find(SECURITY_NON_TECH, normalized);
            if (veto.isPresent()) {
                return decision(RoleFamily.OTHER, FamilyRule.NON_TECH_SPECIALTY, veto.get());
            }
        }
        return decision;
    }

    private static FamilyDecision byKind(Occupation occupation) {
        return switch (occupation.kind()) {
            case NON_TECH -> decision(RoleFamily.OTHER, FamilyRule.NON_TECH_OCCUPATION, occupation);
            case MANAGEMENT -> management(occupation);
            case TRAINEE -> trainee(occupation);
            case LEAD -> lead(occupation);
            case STAFF_MEMBER -> staffMember(occupation);
            case DEVELOPER -> find(NON_SOFTWARE_DEVELOPER, occupation.modifiers())
                    .map(word -> decision(RoleFamily.OTHER, FamilyRule.NON_TECH_SPECIALTY, word))
                    .orElseGet(() -> technical(occupation));
            default -> technical(occupation);
        };
    }

    private static FamilyDecision withoutOccupation(String normalized) {
        Optional<String> excluded = find(EXCLUDED_PHRASE, normalized);
        if (excluded.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.EXCLUDED_PHRASE, excluded.get());
        }
        Optional<Match> signal = strongTeamSignal(normalized);
        if (signal.isPresent()) {
            return decision(signal.get().family(), FamilyRule.TITLE_SIGNAL, signal.get().evidence());
        }
        return find(SOFTWARE_ENGINEERING, normalized)
                .map(words -> decision(RoleFamily.SOFTWARE, FamilyRule.TITLE_SIGNAL, words))
                .orElseGet(() -> new FamilyDecision(RoleFamily.OTHER, FamilyRule.NO_OCCUPATION, ""));
    }

    private static FamilyDecision technical(Occupation occupation) {
        String phrase = occupation.phrase();
        Optional<String> nonTech = find(NON_TECH_SPECIALTY, phrase);
        if (nonTech.isEmpty() && RESEARCH_KINDS.contains(occupation.kind())) {
            nonTech = find(NON_TECH_RESEARCH, occupation.modifiers());
        }
        if (nonTech.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.NON_TECH_SPECIALTY, nonTech.get());
        }
        boolean engineering = ENGINEERING_KINDS.contains(occupation.kind());
        Optional<Match> specialty = (engineering ? specialty(phrase, ENGINEER_SECURITY_NON_TECH) : specialty(phrase))
                .filter(match -> occupation.kind() != OccupationKind.ANALYST || match.family() == RoleFamily.SECURITY
                        || match.family() == RoleFamily.DATA);
        if (specialty.isPresent()) {
            return decision(specialty.get().family(), FamilyRule.SPECIALTY, specialty.get().evidence());
        }
        if (engineering && AI_WORD.matcher(phrase).find()) {
            return decision(RoleFamily.AI_ML, FamilyRule.SPECIALTY, phrase);
        }
        if (SPECIALIST_KINDS.contains(occupation.kind())) {
            if (occupation.kind() == OccupationKind.PROGRAMMER && hardware(phrase).isEmpty()) {
                return refined(occupation, FamilyRule.SOFTWARE_TITLE, phrase);
            }
            return occupation.kind() == OccupationKind.ANALYST
                    ? decision(RoleFamily.OTHER, FamilyRule.NO_TECH_SPECIALTY, occupation)
                    : team(occupation);
        }
        if (occupation.kind() == OccupationKind.SOFTWARE_TITLE || occupation.kind() == OccupationKind.DEVELOPER
                || explicitSoftware(phrase).isPresent()) {
            return softwareOccupation(occupation);
        }
        Optional<String> softwareSpecialty = softwareSpecialty(phrase);
        if (softwareSpecialty.isPresent() && strongHardware(phrase).isEmpty()) {
            return refined(occupation, FamilyRule.SOFTWARE_SPECIALTY, softwareSpecialty.get());
        }
        Optional<String> hardware = hardware(phrase);
        if (hardware.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.HARDWARE_SPECIALTY, hardware.get());
        }
        if (isGeneric(occupation.modifiers())) {
            return genericEngineer(occupation);
        }
        return team(occupation);
    }

    private static FamilyDecision softwareOccupation(Occupation occupation) {
        Optional<String> alternate = alternateOccupation(occupation.otherSegments());
        if (alternate.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.NON_TECH_OCCUPATION, alternate.get());
        }
        return refined(occupation, FamilyRule.SOFTWARE_TITLE, occupation.phrase());
    }

    private static Optional<String> alternateOccupation(String text) {
        return OccupationFinder.find(text)
                .filter(other -> (other.kind() == OccupationKind.NON_TECH && ALTERNATE_OCCUPATION.matcher(other.head()).find())
                        || NON_TECH_SPECIALTY.matcher(other.phrase()).find())
                .map(Occupation::phrase);
    }

    private static FamilyDecision staffMember(Occupation occupation) {
        String field = STAFF_MEMBERSHIP_WORDS.matcher(occupation.head()).replaceAll("").strip();
        if (TECHNICAL_STAFF.matcher(field).matches()) {
            return softwareOccupation(occupation);
        }
        Optional<Match> specialty = specialty(field);
        if (specialty.isPresent()) {
            return decision(specialty.get().family(), FamilyRule.SPECIALTY, specialty.get().evidence());
        }
        return OccupationFinder.find(occupation.context())
                .filter(role -> ENGINEERING_KINDS.contains(role.kind()))
                .map(role -> resolve(occupation.context()))
                .orElseGet(() -> decision(RoleFamily.OTHER, FamilyRule.NO_TECH_SPECIALTY, occupation));
    }

    private static FamilyDecision lead(Occupation occupation) {
        Optional<String> function = find(NON_TECH_FUNCTION, occupation.modifiers());
        if (function.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.NON_TECH_SPECIALTY, function.get());
        }
        boolean techLead = TECH_LEAD.matcher(occupation.head()).find();
        if (techLead) {
            Optional<Match> specialty = specialty(occupation.phrase());
            if (specialty.isPresent()) {
                return decision(specialty.get().family(), FamilyRule.SPECIALTY, specialty.get().evidence());
            }
        }
        String text = isGeneric(TEAM_WORDS.matcher(occupation.modifiers()).replaceAll(" "))
                ? occupation.context() : occupation.phrase();
        Optional<Match> signal = strongTeamSignal(text);
        if (signal.isPresent()) {
            return decision(signal.get().family(), FamilyRule.SPECIALTY, signal.get().evidence());
        }
        boolean engineeringLead = techLead || SOFTWARE_ENGINEER.matcher(occupation.phrase() + " " + text).find();
        Optional<String> software = software(text);
        if (engineeringLead && software.isPresent() && hardware(text).isEmpty()) {
            return decision(RoleFamily.SOFTWARE, FamilyRule.SOFTWARE_SPECIALTY, software.get());
        }
        return decision(RoleFamily.OTHER, FamilyRule.NO_TECH_SPECIALTY, occupation);
    }

    private static FamilyDecision team(Occupation occupation) {
        String context = occupation.context();
        Optional<String> veto = find(EXCLUDED_PHRASE, context)
                .or(() -> hardware(occupation.phrase()))
                .or(() -> hardware(context));
        if (veto.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.NO_TECH_SPECIALTY, veto.get());
        }
        Optional<Match> specialty = specialty(context);
        if (specialty.isPresent()) {
            return decision(specialty.get().family(), FamilyRule.TEAM, specialty.get().evidence());
        }
        Optional<String> software = find(SOFTWARE_ENGINEERING, context);
        return occupation.kind() == OccupationKind.ENGINEER && software.isPresent()
                ? decision(RoleFamily.SOFTWARE, FamilyRule.TEAM, software.get())
                : decision(RoleFamily.OTHER, FamilyRule.NO_TECH_SPECIALTY, occupation);
    }

    private static FamilyDecision genericEngineer(Occupation occupation) {
        String context = occupation.context();
        Optional<String> software = software(context);
        if (software.isPresent()) {
            return refined(occupation, FamilyRule.GENERIC_ENGINEER, software.get());
        }
        Optional<String> hardware = hardware(context);
        if (hardware.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.HARDWARE_SPECIALTY, hardware.get());
        }
        if (EARLY_CAREER.matcher(occupation.modifiers()).find()) {
            return decision(RoleFamily.OTHER, FamilyRule.NO_TECH_SPECIALTY, occupation);
        }
        return refined(occupation, FamilyRule.GENERIC_ENGINEER, occupation.phrase());
    }

    private static FamilyDecision management(Occupation occupation) {
        String whole = String.join(" | ", occupation.segments());
        Optional<String> veto = find(NON_TECH_SPECIALTY, occupation.phrase()).or(() -> find(MANAGEMENT_VETO, whole));
        if (veto.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.NON_TECH_SPECIALTY, veto.get());
        }
        String domain = (occupation.modifiers() + " " + occupation.complement()).strip();
        if (isGeneric(MANAGEMENT_WORDS.matcher(domain).replaceAll(" "))) {
            domain = teamDomain(occupation);
        }
        Optional<String> nonTech = find(NON_TECH_SPECIALTY, domain);
        if (nonTech.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.NON_TECH_SPECIALTY, nonTech.get());
        }
        if (ENGINEERING_DOMAIN.matcher(domain).find()) {
            if (explicitSoftware(domain).isEmpty()) {
                String managed = domain;
                Optional<String> notSoftware = hardware(whole).or(() -> find(NOT_SOFTWARE_MANAGEMENT, managed));
                if (notSoftware.isPresent()) {
                    return decision(RoleFamily.OTHER, FamilyRule.HARDWARE_SPECIALTY, notSoftware.get());
                }
            }
            return decision(RoleFamily.ENGINEERING_MANAGEMENT, FamilyRule.MANAGEMENT, domain);
        }
        return strongTeamSignal(domain)
                .map(match -> decision(match.family(), FamilyRule.SPECIALTY, match.evidence()))
                .orElseGet(() -> decision(RoleFamily.OTHER, FamilyRule.NO_TECH_SPECIALTY, occupation));
    }

    private static String teamDomain(Occupation occupation) {
        List<String> following = occupation.segments().subList(occupation.segment() + 1, occupation.segments().size());
        return following.stream()
                .filter(segment -> ENGINEERING_DOMAIN.matcher(segment).find())
                .findFirst()
                .orElse(following.isEmpty() ? "" : following.getFirst());
    }

    private static FamilyDecision trainee(Occupation occupation) {
        String phrase = occupation.phrase();
        String domain = phrase + " | " + occupation.context();
        Optional<String> veto = find(NON_TECH_SPECIALTY, phrase);
        if (veto.isEmpty() && !SOFTWARE_ENGINEER.matcher(domain).find()) {
            veto = find(NON_TECH_TRAINEE, domain);
        }
        if (veto.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.NON_TECH_SPECIALTY, veto.get());
        }
        Optional<String> excluded = find(EXCLUDED_PHRASE, domain);
        if (excluded.isPresent()) {
            return decision(RoleFamily.OTHER, FamilyRule.EXCLUDED_PHRASE, excluded.get());
        }
        Optional<Match> specialty = specialty(domain);
        if (specialty.isPresent()) {
            return decision(specialty.get().family(), FamilyRule.SPECIALTY, specialty.get().evidence());
        }
        Optional<String> software = explicitSoftware(domain)
                .or(() -> find(TRAINEE_SOFTWARE, phrase))
                .or(() -> softwareSpecialty(domain).filter(word -> strongHardware(domain).isEmpty()));
        return software
                .map(word -> decision(RoleFamily.SOFTWARE, FamilyRule.SOFTWARE_SPECIALTY, word))
                .orElseGet(() -> decision(RoleFamily.OTHER, FamilyRule.NO_TECH_SPECIALTY, occupation));
    }

    private static FamilyDecision refined(Occupation occupation, FamilyRule rule, String evidence) {
        return strongTeamSignal(occupation.context())
                .map(match -> decision(match.family(), FamilyRule.TEAM, match.evidence()))
                .orElseGet(() -> decision(RoleFamily.SOFTWARE, rule, evidence));
    }

    private static boolean isGeneric(String modifiers) {
        return LEVEL_WORDS.matcher(modifiers).replaceAll(" ").isBlank();
    }

    private static FamilyDecision decision(RoleFamily family, FamilyRule rule, Occupation occupation) {
        return decision(family, rule, occupation.phrase());
    }

    private static FamilyDecision decision(RoleFamily family, FamilyRule rule, String evidence) {
        return new FamilyDecision(family, rule, evidence.strip());
    }
}
