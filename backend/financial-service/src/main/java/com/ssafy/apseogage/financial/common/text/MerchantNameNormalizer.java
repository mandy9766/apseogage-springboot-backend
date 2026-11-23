package com.ssafy.apseogage.financial.common.text;

import java.text.Normalizer;
import java.util.regex.Pattern;

/** OI-053 v1: normalize width and whitespace only; never infer a missing merchant. */
public final class MerchantNameNormalizer {
    private static final Pattern WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
    private MerchantNameNormalizer() { }

    public static String normalize(String name) {
        if (name == null) return null;
        String normalized = WHITESPACE.matcher(Normalizer.normalize(name, Normalizer.Form.NFKC))
                .replaceAll(" ").strip();
        // Truncating a match key could merge unrelated merchants. Keep such rows ungrouped.
        return normalized.isEmpty() || normalized.length() > 255 ? null : normalized;
    }
}
