package com.jobtracker.labels.report;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

final class HeldOutSample {

    private static final Pattern NOISE = Pattern.compile("[^\\p{L}\\p{N}+#]+");

    enum Mode {
        RANDOM_POSTINGS,
        DIVERSE_TITLES
    }

    private HeldOutSample() {
    }

    static List<PostingRow> draw(List<PostingRow> postings, Mode mode, int size, int perCompany, long seed,
                                 Collection<String> excludedTitles) {
        if (size <= 0) {
            throw new IllegalArgumentException("Sample size must be positive, was " + size);
        }
        if (perCompany <= 0) {
            throw new IllegalArgumentException("Postings per company must be positive, was " + perCompany);
        }
        Set<String> excluded = new HashSet<>();
        excludedTitles.forEach(title -> excluded.add(normalized(title)));
        List<PostingRow> shuffled = new ArrayList<>(postings);
        Collections.shuffle(shuffled, new Random(seed));
        Map<String, Integer> taken = new HashMap<>();
        Set<String> titles = new HashSet<>();
        List<PostingRow> sample = new ArrayList<>();
        for (PostingRow posting : shuffled) {
            if (sample.size() == size) {
                break;
            }
            String title = normalized(posting.title());
            if (excluded.contains(title)) {
                continue;
            }
            if (mode == Mode.DIVERSE_TITLES
                    && (taken.getOrDefault(posting.company(), 0) >= perCompany || !titles.add(title))) {
                continue;
            }
            taken.merge(posting.company(), 1, Integer::sum);
            sample.add(posting);
        }
        return List.copyOf(sample);
    }

    static String normalized(String title) {
        String lower = Normalizer.normalize(title, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return NOISE.matcher(lower).replaceAll(" ").strip();
    }
}
