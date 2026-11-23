package com.ssafy.apseogage.financial.twin.application;

import com.ssafy.apseogage.financial.twin.domain.ApprovedBaselineProjection.FutureCash;
import java.time.LocalDate;
import java.util.*;

/* 동결된 기본 예상 futureCash 중 "주요 예정" 만 30일 목록으로 고른다 (FR-TWIN-020 · S15P21A308-493).
   표시 전용이다 — 계산 입력·대체 선택 대상이 아니며 금액은 엔진 값 그대로다.
   합산은 같은 날·같은 대출 회차의 원금+이자 한 가지뿐이다. */
final class UpcomingEstimatedCash {
    private UpcomingEstimatedCash() {}
    record Kind(String kind,String label) {}
    // 매일·매주 추정 매출(cash-sales·weekly-sales)과 계좌 구매(purchase)는 목록에서 뺀다.
    private static final Map<String,Kind> KINDS=new LinkedHashMap<>();
    static {
        KINDS.put("loan-principal:",new Kind("LOAN_REPAYMENT","대출 상환"));
        KINDS.put("loan-interest:",new Kind("LOAN_REPAYMENT","대출 상환"));
        KINDS.put("card-bill:",new Kind("CARD_BILL","카드대금"));
        KINDS.put("card-unbilled:",new Kind("CARD_BILL","카드대금"));
        KINDS.put("tax:",new Kind("TAX","세금 납부"));
        // 근거 문서 제목은 스냅숏에 없다.
        KINDS.put("documented-other:",new Kind("SCHEDULED_EXPENSE","예정 지출"));
        KINDS.put("settlement:",new Kind("SETTLEMENT","카드·배달 정산 입금"));
    }
    record Row(LocalDate date,String direction,long amount,String kind,String label) {}
    static List<Row> of(List<FutureCash> futureCash,LocalDate baseDate) {
        var rows=new LinkedHashMap<String,Row>();
        var sorted=futureCash.stream().sorted(Comparator.comparing(FutureCash::dueDate).thenComparing(FutureCash::sourceKey)).toList();
        for(var cash:sorted) {
            if(!cash.dueDate().isAfter(baseDate) || cash.dueDate().isAfter(baseDate.plusDays(30)))continue;
            String prefix=KINDS.keySet().stream().filter(cash.sourceKey()::startsWith).findFirst().orElse(null);
            if(prefix==null)continue;
            var kind=KINDS.get(prefix);
            // 원금·이자는 같은 회차 참조를 쓴다 → 같은 날 한 줄.
            String key=kind.kind().equals("LOAN_REPAYMENT")?"loan:"+cash.dueDate()+":"+cash.sourceKey().substring(prefix.length()):cash.sourceKey();
            rows.merge(key,new Row(cash.dueDate(),cash.direction(),cash.amount(),kind.kind(),kind.label()),
                    (a,b)->new Row(a.date(),a.direction(),Math.addExact(a.amount(),b.amount()),a.kind(),a.label()));
        }
        return List.copyOf(rows.values());
    }
}
