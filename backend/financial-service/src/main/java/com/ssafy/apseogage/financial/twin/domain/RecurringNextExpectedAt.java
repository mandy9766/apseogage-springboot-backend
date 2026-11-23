package com.ssafy.apseogage.financial.twin.domain;

import com.ssafy.apseogage.financial.pattern.domain.Frequency;
import com.ssafy.apseogage.financial.pattern.domain.NextOccurrence;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 동결된 반복 패턴의 <b>다음 발생일</b>(조회 전용). S15P21A308-492.
 *
 * <p>규칙은 {@link NextOccurrence}(FR-NORM-004) 하나다. 반복 패턴 확인 화면(REC-01)이 같은 규칙으로
 * {@code expectedNextAt} 을 내리므로, Twin 조회가 다른 계산을 쓰면 같은 패턴의 다음 발생일이
 * 화면마다 달라진다. 앞선 구현({@code RecurringNextDate})이 그 상태였다 — 월 주기만 계산하고
 * 기준일 당일을 포함했다. 이 클래스는 그 규칙을 버리고 {@link NextOccurrence#forStored} 에 위임한다.
 *
 * <p>여기서 하는 일은 셋뿐이다.
 * <ul>
 *   <li>기준 시각을 KST 날짜로 바꾼다 — 다음 발생일은 그 날 <b>다음</b>부터 찾는다</li>
 *   <li>저장된 문자열 주기를 {@link Frequency} 로 바꾼다. 모르는 값(예: 컬럼 주석의 {@code DAILY})은
 *       null — 지어내지 않는다</li>
 *   <li>{@code effective_to}(종료 예정일)를 넘긴다 — 종료된 반복의 다음 발생일은 만들지 않는다</li>
 * </ul>
 *
 * <p>이 값은 화면 안내용이며 {@code BaselineInput.scheduledCash()} 에 들어가지 않는다.
 */
public final class RecurringNextExpectedAt {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private RecurringNextExpectedAt() {}

    public static LocalDate of(String frequency, Integer dayOfMonth, LocalDate lastOccurredOn,
            LocalDate effectiveTo, Instant asOf) {
        if (asOf == null || frequency == null) return null;
        Frequency parsed;
        try {
            parsed = Frequency.valueOf(frequency);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
        var baseDate = asOf.atZone(SEOUL).toLocalDate();
        return NextOccurrence.forStored(parsed, dayOfMonth, lastOccurredOn, effectiveTo, baseDate).orElse(null);
    }
}
