package com.jobtracker.labels;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

final class TitleNormalizer {

    private static final Pattern DASHES = Pattern.compile("[\\u2010-\\u2015\\u2212]");
    private static final Pattern GLUED_JOB_NOUN = Pattern.compile("(?<=[a-z])(?=(Engineer|Developer)\\b)");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern SW_ENGINEER = Pattern.compile("\\bsw\\.?\\s+eng(ineer|\\.|\\b)");
    private static final Pattern SW = Pattern.compile("\\bsw\\b");
    private static final Pattern SWE = Pattern.compile("\\bswe\\b");
    private static final Pattern SOFTWARE_DEV_ENGINEER = Pattern.compile("\\bsoftware\\s+dev\\.?(?=\\s+engineer)");
    private static final Pattern SOFTWARE_DEV = Pattern.compile("\\bsoftware\\s+dev\\b\\.?");

    private TitleNormalizer() {
    }

    static String normalize(String title) {
        String text = Normalizer.normalize(title, Normalizer.Form.NFKC);
        text = DASHES.matcher(text).replaceAll("-");
        text = GLUED_JOB_NOUN.matcher(text).replaceAll(" ");
        text = WHITESPACE.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ").strip();
        text = SW_ENGINEER.matcher(text).replaceAll("software engineer");
        text = SW.matcher(text).replaceAll("software");
        text = SWE.matcher(text).replaceAll("software engineer");
        text = SOFTWARE_DEV_ENGINEER.matcher(text).replaceAll("software development");
        return SOFTWARE_DEV.matcher(text).replaceAll("software developer");
    }
}
