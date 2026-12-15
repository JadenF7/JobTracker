package com.jobtracker.labels.report;

import com.jobtracker.labels.Labels;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

import static com.jobtracker.labels.report.TitleSignals.EARLY_CAREER_WORDS;
import static com.jobtracker.labels.report.TitleSignals.NON_TECH_WORDS;
import static com.jobtracker.labels.report.TitleSignals.SENIOR_WORDS;
import static com.jobtracker.labels.report.TitleSignals.earlyCareer;
import static com.jobtracker.labels.report.TitleSignals.mid;
import static com.jobtracker.labels.report.TitleSignals.visible;

enum Flag {

    SENIOR_TITLE_LABELED_EARLY_CAREER("Senior, staff, principal or lead title that is now visible as Intern or Entry") {
        @Override
        boolean applies(String title, Labels stored, Labels candidate) {
            return earlyCareer(candidate) && SENIOR_WORDS.matcher(title).find();
        }
    },
    SENIOR_TITLE_LABELED_MID("Senior, staff, principal or lead title that is now visible as Mid") {
        @Override
        boolean applies(String title, Labels stored, Labels candidate) {
            return mid(candidate) && SENIOR_WORDS.matcher(title).find();
        }
    },
    EARLY_CAREER_VISIBILITY_LOST("Was visible as Intern or Entry and no longer is; often a correct fix, review the reason") {
        @Override
        boolean applies(String title, Labels stored, Labels candidate) {
            return earlyCareer(stored) && !earlyCareer(candidate);
        }
    },
    EARLY_CAREER_TITLE_DROPPED("Early-career wording in the title, and the posting left early-career searches") {
        @Override
        boolean applies(String title, Labels stored, Labels candidate) {
            return EARLY_CAREER_VISIBILITY_LOST.applies(title, stored, candidate)
                    && EARLY_CAREER_WORDS.matcher(title).find();
        }
    },
    NON_TECH_TITLE_ADDED("Was hidden as Other, now visible, and the title names a non-engineering job") {
        @Override
        boolean applies(String title, Labels stored, Labels candidate) {
            return !visible(stored) && visible(candidate) && NON_TECH_WORDS.matcher(title).find();
        }
    },
    TECH_ROLE_DROPPED("Was in a tech family and is now Other") {
        @Override
        boolean applies(String title, Labels stored, Labels candidate) {
            return visible(stored) && !visible(candidate);
        }
    };

    private final String description;

    Flag(String description) {
        this.description = description;
    }

    String description() {
        return description;
    }

    abstract boolean applies(String title, Labels stored, Labels candidate);

    static Set<Flag> of(String title, Labels stored, Labels candidate) {
        String lower = title.toLowerCase(Locale.ROOT);
        Set<Flag> flags = EnumSet.noneOf(Flag.class);
        for (Flag flag : values()) {
            if (flag.applies(lower, stored, candidate)) {
                flags.add(flag);
            }
        }
        return flags;
    }
}
