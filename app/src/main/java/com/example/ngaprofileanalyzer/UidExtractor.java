package com.example.ngaprofileanalyzer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class UidExtractor {
    private static final Pattern UID_LABEL = Pattern.compile(
            "(?i)(?<![A-Z0-9])UID\\s*[:：]\\s*([0-9]+)(?![0-9A-Za-z])");

    static final class Result {
        final List<String> candidates;

        Result(Set<String> candidates) {
            this.candidates = Collections.unmodifiableList(new ArrayList<>(candidates));
        }

        String uniqueUid() {
            return candidates.size() == 1 ? candidates.get(0) : null;
        }

        boolean isConflict() {
            return candidates.size() > 1;
        }
    }

    private UidExtractor() {
    }

    static Result fromTexts(Iterable<String> texts) {
        Set<String> candidates = new LinkedHashSet<>();
        for (String text : texts) {
            if (text == null) {
                continue;
            }
            Matcher matcher = UID_LABEL.matcher(text);
            while (matcher.find()) {
                String uid = matcher.group(1);
                if (uid.matches("[1-9][0-9]{0,18}")) {
                    candidates.add(uid);
                }
            }
        }
        return new Result(candidates);
    }
}
