package com.jobtracker.labels.report;

import com.jobtracker.labels.Explanation;
import com.jobtracker.labels.Labels;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

final class LabelComparison {

    static final Duration RECENT = Duration.ofDays(7);

    private final List<PostingRow> postings;
    private final Map<Long, Labels> candidates;
    private final List<LabelChange> changes;

    private LabelComparison(List<PostingRow> postings, Map<Long, Labels> candidates, List<LabelChange> changes) {
        this.postings = postings;
        this.candidates = candidates;
        this.changes = changes;
    }

    static LabelComparison run(List<PostingRow> postings, Function<String, Labels> classifier) {
        return compare(postings, title -> new Candidate(classifier.apply(title), ""));
    }

    static LabelComparison runExplained(List<PostingRow> postings, Function<String, Explanation> classifier) {
        return compare(postings, title -> {
            Explanation explanation = classifier.apply(title);
            return new Candidate(explanation.labels(), explanation.summary());
        });
    }

    private static LabelComparison compare(List<PostingRow> postings, Function<String, Candidate> classifier) {
        Map<Long, Labels> candidates = new LinkedHashMap<>();
        List<LabelChange> changes = new ArrayList<>();
        for (PostingRow posting : postings) {
            Candidate candidate = classifier.apply(posting.title());
            candidates.put(posting.id(), candidate.labels());
            if (!candidate.labels().equals(posting.stored())) {
                changes.add(new LabelChange(posting, candidate.labels(),
                        Flag.of(posting.title(), posting.stored(), candidate.labels()), candidate.reason()));
            }
        }
        return new LabelComparison(List.copyOf(postings), Map.copyOf(candidates), List.copyOf(changes));
    }

    private record Candidate(Labels labels, String reason) {
    }

    int compared() {
        return postings.size();
    }

    List<PostingRow> postings() {
        return postings;
    }

    List<LabelChange> changes() {
        return changes;
    }

    Set<Integer> storedVersions() {
        Set<Integer> versions = new TreeSet<>();
        postings.forEach(posting -> versions.add(posting.classifierVersion()));
        return versions;
    }

    List<Transition> familyTransitions() {
        return transitions(changes.stream().filter(LabelChange::familyChanged).toList(),
                change -> change.posting().stored().roleFamily().name() + " → " + change.candidate().roleFamily().name());
    }

    List<Transition> seniorityTransitions() {
        return transitions(changes.stream()
                        .filter(LabelChange::seniorityChanged)
                        .filter(change -> TitleSignals.visible(change.posting().stored())
                                || TitleSignals.visible(change.candidate()))
                        .toList(),
                change -> change.posting().stored().seniority().name() + " → " + change.candidate().seniority().name());
    }

    Map<Flag, List<LabelChange>> flagged() {
        Map<Flag, List<LabelChange>> flagged = new LinkedHashMap<>();
        for (Flag flag : Flag.values()) {
            flagged.put(flag, changes.stream().filter(change -> change.flags().contains(flag)).toList());
        }
        return flagged;
    }

    List<Audit> audit() {
        List<Audit> audits = new ArrayList<>();
        for (Suspicion suspicion : Suspicion.values()) {
            int stored = 0, candidate = 0, resolved = 0;
            List<PostingRow> introduced = new ArrayList<>();
            for (PostingRow posting : postings) {
                boolean was = suspicion.test(posting.title(), posting.stored());
                boolean is = suspicion.test(posting.title(), candidates.get(posting.id()));
                stored += was ? 1 : 0;
                candidate += is ? 1 : 0;
                resolved += was && !is ? 1 : 0;
                if (is && !was) {
                    introduced.add(posting);
                }
            }
            audits.add(new Audit(suspicion, stored, candidate, resolved, introduced));
        }
        return audits;
    }

    Labels candidateFor(PostingRow posting) {
        return candidates.get(posting.id());
    }

    Window recentWindow() {
        Instant latest = postings.stream().map(PostingRow::firstSeenAt).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(Instant.EPOCH);
        return new Window(latest.minus(RECENT), latest);
    }

    List<SearchImpact> impact(List<NamedSearch> searches) {
        Window window = recentWindow();
        List<SearchImpact> impacts = new ArrayList<>();
        for (NamedSearch search : searches) {
            int before = 0, after = 0, entered = 0, left = 0;
            int recentBefore = 0, recentAfter = 0, recentEntered = 0, recentLeft = 0;
            for (PostingRow posting : postings) {
                boolean was = search.matches(posting, posting.stored());
                boolean is = search.matches(posting, candidates.get(posting.id()));
                before += was ? 1 : 0;
                after += is ? 1 : 0;
                entered += is && !was ? 1 : 0;
                left += was && !is ? 1 : 0;
                if (window.contains(posting.firstSeenAt())) {
                    recentBefore += was ? 1 : 0;
                    recentAfter += is ? 1 : 0;
                    recentEntered += is && !was ? 1 : 0;
                    recentLeft += was && !is ? 1 : 0;
                }
            }
            impacts.add(new SearchImpact(search.name(), before, after, entered, left,
                    recentBefore, recentAfter, recentEntered, recentLeft));
        }
        return impacts;
    }

    private static List<Transition> transitions(List<LabelChange> changes, Function<LabelChange, String> key) {
        Map<String, List<LabelChange>> grouped = new LinkedHashMap<>();
        for (LabelChange change : changes) {
            grouped.computeIfAbsent(key.apply(change), k -> new ArrayList<>()).add(change);
        }
        return grouped.entrySet().stream()
                .map(entry -> new Transition(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparingInt((Transition t) -> t.changes().size()).reversed()
                        .thenComparing(Transition::name))
                .toList();
    }

    record Transition(String name, List<LabelChange> changes) {
        Transition {
            changes = List.copyOf(changes);
        }
    }

    record Audit(Suspicion suspicion, int stored, int candidate, int resolved, List<PostingRow> introduced) {
        Audit {
            introduced = List.copyOf(introduced);
        }
    }

    record Window(Instant from, Instant to) {
        boolean contains(Instant instant) {
            return instant != null && instant.isAfter(from) && !instant.isAfter(to);
        }
    }
}
