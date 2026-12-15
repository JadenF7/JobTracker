package com.jobtracker.labels.report;

import com.jobtracker.labels.Labels;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

record LabelChange(PostingRow posting, Labels candidate, Set<Flag> flags, String reason) {

    LabelChange {
        flags = Collections.unmodifiableSet(flags.isEmpty() ? EnumSet.noneOf(Flag.class) : EnumSet.copyOf(flags));
    }

    boolean familyChanged() {
        return posting.stored().roleFamily() != candidate.roleFamily();
    }

    boolean seniorityChanged() {
        return posting.stored().seniority() != candidate.seniority();
    }
}
