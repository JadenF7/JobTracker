package com.jobtracker.labels;

import java.util.ArrayList;
import java.util.List;

public record Occupation(OccupationKind kind, String head, String modifiers, String complement, int segment,
                         List<String> segments) {

    public Occupation {
        segments = List.copyOf(segments);
    }

    public String phrase() {
        return (modifiers.isEmpty() ? head : modifiers + " " + head).strip();
    }

    public String context() {
        String others = otherSegments();
        return complement.isEmpty() ? others : others.isEmpty() ? complement : complement + " | " + others;
    }

    public String otherSegments() {
        List<String> others = new ArrayList<>();
        for (int i = 0; i < segments.size(); i++) {
            if (i != segment && !segments.get(i).isBlank()) {
                others.add(segments.get(i));
            }
        }
        return String.join(" | ", others);
    }
}
