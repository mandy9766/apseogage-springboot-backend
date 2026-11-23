package com.ssafy.apseogage.simulation.backtest.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;
import java.util.Set;

/**
 * 영업일 판정 (QA-009 Spec §3·§4·§핵심설계). {@code calendar.json} 하나만 참조한다 — 공휴일
 * 정본이 아니라 이 Fixture 안에서만 쓰는 고정 달력이다.
 *
 * <p>매주 쉬는 요일({@code weeklyClosedDay}) + 개별 휴무일({@code closedDates}) 이 아니면
 * 영업일이다. 예측 규칙(§3)의 영업일 보정과 벤치마크(§4)의 요일별 평균 모두 이 판정 하나를
 * 공유한다 — 각자 계산하면 갈릴 수 있다.
 */
public record BusinessDayCalendar(DayOfWeek weeklyClosedDay, Set<LocalDate> closedDates) {

	public BusinessDayCalendar {
		Objects.requireNonNull(weeklyClosedDay, "weeklyClosedDay");
		Objects.requireNonNull(closedDates, "closedDates");
		closedDates = Set.copyOf(closedDates);
	}

	public boolean isBusinessDay(LocalDate date) {
		return date.getDayOfWeek() != weeklyClosedDay && !closedDates.contains(date);
	}

	/** 그 달의 영업일 수 — 예측 규칙 §3 ②④의 분모·배율이다. */
	public int businessDaysIn(YearMonth month) {
		int count = 0;
		LocalDate d = month.atDay(1);
		LocalDate end = month.atEndOfMonth();
		while (!d.isAfter(end)) {
			if (isBusinessDay(d)) {
				count++;
			}
			d = d.plusDays(1);
		}
		return count;
	}
}
