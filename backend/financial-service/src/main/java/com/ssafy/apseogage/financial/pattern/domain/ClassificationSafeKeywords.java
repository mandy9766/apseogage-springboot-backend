package com.ssafy.apseogage.financial.pattern.domain;

import java.util.List;
import java.util.regex.Pattern;

/** Emit vocabulary constants only; never copy a substring or merchant identity into AI input. */
public final class ClassificationSafeKeywords {
    private static final List<String> ALLOWED = List.of(
            "임대", "월세", "관리비", "급여", "임금", "월급", "인건비", "대출", "원리금", "상환",
            "리스", "렌탈", "전기요금", "수도", "가스", "통신", "인터넷", "구독", "정기결제",
            "멤버십", "월 이용료", "이용료", "식자재", "발주", "원재료", "도매");

    private ClassificationSafeKeywords() {}

    public static List<String> extract(List<String> descriptions) {
        return ALLOWED.stream().filter(keyword -> {
            Pattern token = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(keyword)
                    + "(?![\\p{L}\\p{N}])");
            return descriptions.stream().anyMatch(text -> text != null && token.matcher(text).find());
        }).limit(8).toList();
    }
}
