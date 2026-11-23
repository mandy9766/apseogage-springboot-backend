package com.ssafy.apseogage.financial.twin;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.twin.domain.RecurringNextExpectedAt;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** S15P21A308-492 — Twin 조회의 다음 발생일은 REC-01 과 같은 규칙(NextOccurrence)을 쓴다. */
class RecurringNextExpectedAtTest {
	/** 2026-09-16 00:00 KST (수요일). UTC 로는 전날 15시라 KST 변환을 빠뜨리면 하루가 어긋난다. */
	private static final Instant AS_OF = Instant.parse("2026-09-15T15:00:00Z");

	@Test
	@DisplayName("MONTHLY: 기준일 다음부터 찾는다 — 당일은 세지 않는다 (NextOccurrence 규칙)")
	void monthlyStartsAfterBaseDate() {
		assertThat(RecurringNextExpectedAt.of("MONTHLY", 25, null, null, AS_OF)).isEqualTo(LocalDate.of(2026, 9, 25));
		assertThat(RecurringNextExpectedAt.of("MONTHLY", 5, null, null, AS_OF)).isEqualTo(LocalDate.of(2026, 10, 5));
		assertThat(RecurringNextExpectedAt.of("MONTHLY", 16, null, null, AS_OF)).isEqualTo(LocalDate.of(2026, 10, 16));
	}

	@Test
	@DisplayName("MONTHLY: 말일 초과 일자는 그 달의 마지막 날로 당긴다")
	void monthlyClampsToMonthEnd() {
		var november = Instant.parse("2026-11-09T15:00:00Z");
		assertThat(RecurringNextExpectedAt.of("MONTHLY", 31, null, null, november)).isEqualTo(LocalDate.of(2026, 11, 30));
	}

	@Test
	@DisplayName("WEEKLY: 마지막 발생일 + 7k 중 기준일을 넘는 첫 날. 마지막 발생일이 없으면 null")
	void weeklyStepsFromLastOccurrence() {
		assertThat(RecurringNextExpectedAt.of("WEEKLY", null, LocalDate.of(2026, 9, 7), null, AS_OF))
				.isEqualTo(LocalDate.of(2026, 9, 21));
		assertThat(RecurringNextExpectedAt.of("WEEKLY", null, null, null, AS_OF)).isNull();
	}

	@Test
	@DisplayName("BUSINESS_DAY: 기준일 다음 평일. 금요일 기준이면 월요일")
	void businessDaySkipsWeekend() {
		assertThat(RecurringNextExpectedAt.of("BUSINESS_DAY", null, null, null, AS_OF)).isEqualTo(LocalDate.of(2026, 9, 17));
		var friday = Instant.parse("2026-09-17T15:00:00Z"); // 2026-09-18 금요일 KST
		assertThat(RecurringNextExpectedAt.of("BUSINESS_DAY", null, null, null, friday)).isEqualTo(LocalDate.of(2026, 9, 21));
	}

	@Test
	@DisplayName("종료 예정일을 넘긴 다음 발생일은 만들지 않는다. 종료일 당일은 유효하다")
	void respectsEffectiveTo() {
		assertThat(RecurringNextExpectedAt.of("MONTHLY", 25, null, LocalDate.of(2026, 9, 20), AS_OF)).isNull();
		assertThat(RecurringNextExpectedAt.of("MONTHLY", 25, null, LocalDate.of(2026, 9, 25), AS_OF))
				.isEqualTo(LocalDate.of(2026, 9, 25));
	}

	@Test
	@DisplayName("모르는 주기·발생일 없음·기준 시각 없음은 지어내지 않고 null")
	void unknownShapesStayNull() {
		assertThat(RecurringNextExpectedAt.of("DAILY", 1, null, null, AS_OF)).isNull();
		assertThat(RecurringNextExpectedAt.of(null, 1, null, null, AS_OF)).isNull();
		assertThat(RecurringNextExpectedAt.of("MONTHLY", null, null, null, AS_OF)).isNull();
		assertThat(RecurringNextExpectedAt.of("MONTHLY", 25, null, null, null)).isNull();
	}
}
