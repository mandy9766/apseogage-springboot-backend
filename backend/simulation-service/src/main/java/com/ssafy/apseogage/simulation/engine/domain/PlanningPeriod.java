package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 시뮬레이션 대상 기간 (FR-SIM-003).
 *
 * <p>기준일부터 30일은 <b>일 단위</b>, 그 뒤 12개월은 <b>월 단위</b>로 계산한다.
 *
 * <p>{@code baseDate} 는 <b>인자로 받는다</b>. {@code LocalDate.now()} 를 부르지 않는다.
 * 지금 시각을 안에서 읽으면 같은 입력으로 돌려도 어제와 오늘의 결과가 달라지고,
 * 백테스트(FR-BT-003)에서 과거 시점 기준으로 돌릴 방법이 없어진다.
 */
public record PlanningPeriod(LocalDate baseDate, int dailyDays, int monthlyMonths) {

	public static final int DEFAULT_DAILY_DAYS = 30;
	public static final int DEFAULT_MONTHLY_MONTHS = 12;

	public PlanningPeriod {
		Objects.requireNonNull(baseDate, "baseDate");
		if (dailyDays < 0 || monthlyMonths < 0) {
			throw new IllegalArgumentException(
					"기간은 음수일 수 없다: dailyDays=" + dailyDays + ", monthlyMonths=" + monthlyMonths);
		}
		if (dailyDays == 0 && monthlyMonths == 0) {
			throw new IllegalArgumentException("기간이 비어 있다");
		}
	}

	/** 기준일부터 30일 일단위 + 12개월 월단위 (FR-SIM-003 기본값). */
	public static PlanningPeriod standardFrom(LocalDate baseDate) {
		return new PlanningPeriod(baseDate, DEFAULT_DAILY_DAYS, DEFAULT_MONTHLY_MONTHS);
	}

	/**
	 * 계산 구간을 순서대로 만든다.
	 *
	 * <p>일 단위 구간이 먼저, 그 다음 월 단위 구간이다. 구간은 겹치지 않고 빈틈도 없다.
	 */
	public List<Bucket> buckets() {
		List<Bucket> buckets = new ArrayList<>(dailyDays + monthlyMonths);

		LocalDate cursor = baseDate;
		for (int i = 0; i < dailyDays; i++) {
			buckets.add(new Bucket(Granularity.DAILY, cursor, cursor));
			cursor = cursor.plusDays(1);
		}
		for (int i = 0; i < monthlyMonths; i++) {
			LocalDate end = cursor.plusMonths(1).minusDays(1);
			buckets.add(new Bucket(Granularity.MONTHLY, cursor, end));
			cursor = end.plusDays(1);
		}
		return List.copyOf(buckets);
	}

	/** 기간의 마지막 날. */
	public LocalDate endDate() {
		List<Bucket> buckets = buckets();
		return buckets.get(buckets.size() - 1).end();
	}

	public enum Granularity {
		DAILY,
		MONTHLY
	}

	/** 계산 단위 구간. {@code start} 와 {@code end} 를 모두 포함한다. */
	public record Bucket(Granularity granularity, LocalDate start, LocalDate end) {

		public boolean contains(LocalDate date) {
			return !date.isBefore(start) && !date.isAfter(end);
		}
	}
}
