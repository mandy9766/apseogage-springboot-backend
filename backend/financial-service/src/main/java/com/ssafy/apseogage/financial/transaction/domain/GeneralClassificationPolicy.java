package com.ssafy.apseogage.financial.transaction.domain;

import java.util.*;

/** 320/AI-007: Fixed vocabulary for deterministic rules. AI receives original evidence separately. */
public final class GeneralClassificationPolicy {
    private GeneralClassificationPolicy() {}
    private static final Map<String, String> EXPENSE = Map.ofEntries(
        Map.entry("임대", "FIXED_OPEX"), Map.entry("월세", "FIXED_OPEX"), Map.entry("관리비", "FIXED_OPEX"),
        Map.entry("급여", "PAYROLL"), Map.entry("임금", "PAYROLL"), Map.entry("월급", "PAYROLL"), Map.entry("인건비", "PAYROLL"),
        Map.entry("리스", "FIXED_OPEX"), Map.entry("렌탈", "FIXED_OPEX"), Map.entry("전기요금", "FIXED_OPEX"),
        Map.entry("수도", "FIXED_OPEX"), Map.entry("가스", "FIXED_OPEX"), Map.entry("통신", "FIXED_OPEX"),
        Map.entry("인터넷", "FIXED_OPEX"), Map.entry("구독", "FIXED_OPEX"), Map.entry("정기결제", "FIXED_OPEX"),
        Map.entry("멤버십", "FIXED_OPEX"), Map.entry("월 이용료", "FIXED_OPEX"),
        Map.entry("식자재", "MATERIAL_COST"), Map.entry("원재료", "MATERIAL_COST"),
        Map.entry("광고비", "VARIABLE_OPEX"), Map.entry("소모품", "VARIABLE_OPEX"), Map.entry("수수료", "VARIABLE_OPEX"), Map.entry("이자", "FINANCE_COST"),
        Map.entry("세금", "TAX_ETC"), Map.entry("부가세", "TAX_ETC"), Map.entry("장비", "FACILITY"), Map.entry("기계", "FACILITY"),
        // 2026-09-21: 운영 적요가 실제로 쓰는 말이다. 전기요금·수도·가스와 같은 계열이라 같은 분류다.
        Map.entry("공과금", "FIXED_OPEX"), Map.entry("고정비", "FIXED_OPEX"),
        Map.entry("설비", "FACILITY"), Map.entry("인테리어", "FACILITY"));
    private static final List<String> WORDS = java.util.stream.Stream.concat(EXPENSE.keySet().stream(),
        java.util.stream.Stream.of("대출", "원리금", "상환", "원금", "이용료", "발주", "도매", "매출", "카드매출",
            "정산", "카드정산", "배달정산", "내부이체", "사업주입금", "사업주출금"))
        .distinct().sorted().toList();
    /**
     * 적요·메모에서 허용 어휘를 뽑는다. <b>단어 경계를 보지 않는다.</b>
     *
     * <p>영어식 경계로 보면 한국어 적요를 거의 못 잡는다 — 조사·접미사가 붙어 나오기
     * 때문이다. 임대료의 임대, 현금매출의 매출, 예금이자의 이자가 전부 불일치였다
     * (2026-09-21 운영 실측 — 이 한 가지로 미분류 67건).
     *
     * <p>영어라면 rent 와 rental 을 구분해야 하지만, 한국어 적요에서 임대료 는
     * 임대 의 다른 말이 아니라 바로 그것이다.
     *
     * <p>오탐이 나도 확정되지 않는다 — 규칙은 후보를 좁힐 뿐이고 AI 도
     * user_confirmed=false 로 제안만 남긴다 (FR-NORM-008). 거꾸로 지금은 미탐이 67건이다.
     */
    public static List<String> keywords(String description, String memo) {
        return WORDS.stream()
            .filter(word -> description != null && description.contains(word)
                    || memo != null && memo.contains(word))
            .limit(8).toList();
    }
    public static String rule(String event, String source, String direction, List<String> words) {
        if ("POS_SALE".equals(event) && "POS".equals(source) && "IN".equals(direction)) return "SALES";
        if (!"BANK_TRANSACTION".equals(event) || !"BANK".equals(source)) return null;
        // Debt repayment may include principal and interest: one token must not decide the entire row.
        if (words.stream().anyMatch(Set.of("대출", "원리금", "상환", "원금")::contains)) return null;
        // 정산 계열은 규칙으로 SALES 로 굳히지 않는다. 카드정산 입금은 POS 매출의 현금 도착분이라
        // 매출로 확정하면 이중 계상 위험이 있다 (대사 단계가 그 짝을 맞춘다). AI 제안으로만 둔다.
        if (words.stream().anyMatch(Set.of("정산", "카드정산", "배달정산")::contains)) return null;
        Set<String> candidates = new HashSet<>();
        for (String word : words) {
            if ("OUT".equals(direction) && EXPENSE.containsKey(word)) candidates.add(EXPENSE.get(word));
            if ("IN".equals(direction) && Set.of("매출", "카드매출").contains(word)) candidates.add("SALES");
            if (word.equals("내부이체")) candidates.add("INTERNAL_TRANSFER");
            if ("IN".equals(direction) && word.equals("사업주입금")) candidates.add("OWNER_INJECTION");
            if ("OUT".equals(direction) && word.equals("사업주출금")) candidates.add("OWNER_WITHDRAWAL");
        }
        return candidates.size() == 1 ? candidates.iterator().next() : null;
    }
    public static boolean compatible(String category, String direction) {
        if ("UNKNOWN".equals(category) || "INTERNAL_TRANSFER".equals(category)) return true;
        // FINANCE_INCOME 은 이자 수익이라 입금 전용이다. DEBT_PRINCIPAL 은 원금 상환이라 출금 전용이며
        // 아래 IN 허용 집합에 없으므로 자동으로 걸러진다.
        Set<String> inbound = Set.of("SALES", "OWNER_INJECTION", "FINANCE_INCOME");
        return "IN".equals(direction) ? inbound.contains(category) : !inbound.contains(category);
    }
}
