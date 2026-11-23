package com.ssafy.apseogage.simulation.backtest.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * QA-009 Spec §Edge Case — 검증 구간 휴무일(매주 월요일 + 2026-08-15)이 영업일 수에서
 * 제외된다. 값은 {@code infra/seed/1.0.0/golden/expected-metrics.json.monthly[*].businessDays}
 * 와 직접 대조했다(수작업 대조, NFR-002) — Seed 생성기가 같은 규칙으로 이미 계산해 둔 값이다.
 */
class BusinessDayCalendarTest {

	private static final BusinessDayCalendar CALENDAR = new BusinessDayCalendar(
			DayOfWeek.MONDAY, Set.of(
					LocalDate.of(2025, 10, 6), LocalDate.of(2025, 10, 7), LocalDate.of(2025, 12, 25),
					LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 17), LocalDate.of(2026, 2, 18),
					LocalDate.of(2026, 5, 5), LocalDate.of(2026, 8, 15)));

	@Test
	void countsMatchGoldenExpectedMetricsBusinessDays() {
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2025, 9))).isEqualTo(25);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2025, 10))).isEqualTo(26);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2025, 11))).isEqualTo(26);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2025, 12))).isEqualTo(25);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2026, 1))).isEqualTo(26);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2026, 2))).isEqualTo(22);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2026, 3))).isEqualTo(26);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2026, 4))).isEqualTo(26);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2026, 5))).isEqualTo(26);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2026, 6))).isEqualTo(25);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2026, 7))).isEqualTo(27);
		assertThat(CALENDAR.businessDaysIn(YearMonth.of(2026, 8)))
				.as("검증 구간 휴무일 2026-08-15(광복절)이 제외된다")
				.isEqualTo(25);
	}

	@Test
	@DisplayName("월요일은 매주 쉰다 — 개별 휴무일 목록에 없어도 영업일이 아니다")
	void mondayIsNeverBusinessRegardlessOfClosedDatesList() {
		LocalDate aMonday = LocalDate.of(2026, 6, 1);
		assertThat(aMonday.getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
		assertThat(CALENDAR.isBusinessDay(aMonday)).isFalse();
	}

	@Test
	@DisplayName("개별 휴무일이 월요일이 아니어도 영업일에서 빠진다")
	void closedDateOnNonMondayIsExcluded() {
		LocalDate childrensDay = LocalDate.of(2026, 5, 5);
		assertThat(childrensDay.getDayOfWeek()).as("2026-05-05 은 화요일이다").isEqualTo(DayOfWeek.TUESDAY);
		assertThat(CALENDAR.isBusinessDay(childrensDay)).isFalse();
	}
}
