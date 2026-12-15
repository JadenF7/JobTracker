package com.jobtracker.labels.report;

import com.jobtracker.labels.Labels;

import java.util.Locale;

import static com.jobtracker.labels.report.TitleSignals.EARLY_CAREER_WORDS;
import static com.jobtracker.labels.report.TitleSignals.NON_TECH_WORDS;
import static com.jobtracker.labels.report.TitleSignals.SENIOR_WORDS;
import static com.jobtracker.labels.report.TitleSignals.TECH_JOB_NOUNS;
import static com.jobtracker.labels.report.TitleSignals.earlyCareer;
import static com.jobtracker.labels.report.TitleSignals.mid;
import static com.jobtracker.labels.report.TitleSignals.visible;

enum Suspicion {

    SENIOR_TITLE_IN_EARLY_CAREER("Senior, staff, principal or lead title labeled Intern or Entry in a tech family") {
        @Override
        boolean applies(String title, Labels labels) {
            return earlyCareer(labels) && SENIOR_WORDS.matcher(title).find();
        }
    },
    SENIOR_TITLE_AT_MID("Senior, staff, principal or lead title labeled Mid in a tech family") {
        @Override
        boolean applies(String title, Labels labels) {
            return mid(labels) && SENIOR_WORDS.matcher(title).find();
        }
    },
    NON_TECH_TITLE_VISIBLE("Title names a non-engineering job but is in a tech family") {
        @Override
        boolean applies(String title, Labels labels) {
            return visible(labels) && NON_TECH_WORDS.matcher(title).find();
        }
    },
    EARLY_CAREER_TECH_TITLE_HIDDEN("Early-career title with an engineering job noun, labeled Other") {
        @Override
        boolean applies(String title, Labels labels) {
            return !visible(labels) && EARLY_CAREER_WORDS.matcher(title).find()
                    && TECH_JOB_NOUNS.matcher(title).find() && !NON_TECH_WORDS.matcher(title).find();
        }
    };

    private final String description;

    Suspicion(String description) {
        this.description = description;
    }

    String description() {
        return description;
    }

    abstract boolean applies(String title, Labels labels);

    boolean test(String title, Labels labels) {
        return applies(title.toLowerCase(Locale.ROOT), labels);
    }
}
