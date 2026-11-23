package com.ssafy.apseogage.financial.transaction.domain;
import java.util.List;
import java.util.Objects;
/** Bounded original evidence for classification; never replace merchant names with masks. */
public final class ClassificationText {
    private ClassificationText() {}
    public static List<String> retain(List<String> texts) {
        return texts.stream().filter(Objects::nonNull).map(String::strip).filter(s -> !s.isEmpty())
            .map(s -> s.substring(0, Math.min(500, s.length()))).distinct().limit(8).toList();
    }
}
