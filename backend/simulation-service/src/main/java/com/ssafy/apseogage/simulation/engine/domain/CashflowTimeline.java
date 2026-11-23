package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 구간별 시작 잔액 · 수입 · 지출 · 종료 잔액 (FR-SIM-004).
 *
 * <p>Cash Gap · 최저 잔액 · 안전마진은 모두 이 타임라인에서 읽어낸다.
 * 각각을 따로 계산하면 서로 어긋날 수 있다.
 */
public record CashflowTimeline(List<Point> points) {

	public CashflowTimeline {
		Objects.requireNonNull(points, "points");
		if (points.isEmpty()) {
			throw new IllegalArgumentException("타임라인이 비어 있다");
		}
		points = List.copyOf(points);
	}

	/**
	 * 최저 종료 잔액을 가진 지점 (FR-SIM-007).
	 *
	 * <p>같은 최저값이 여러 번 나오면 <b>가장 이른</b> 지점을 준다.
	 * 뒤엣것을 주면 같은 입력에 대해 순회 순서에 따라 답이 흔들릴 수 있다 (NFR-001).
	 */
	public Point lowestPoint() {
		Point lowest = points.get(0);
		for (Point p : points) {
			if (p.closingBalance().isLessThan(lowest.closingBalance())) {
				lowest = p;
			}
		}
		return lowest;
	}

	/**
	 * 한 구간의 계산 결과.
	 *
	 * @param date 구간 시작일. 일 단위면 그날, 월 단위면 그 달의 첫날
	 * @param granularity 이 구간이 일 단위인지 월 단위인지 (FR-SIM-003)
	 * @param openingBalance 구간 시작 잔액
	 * @param inflow 유입 합계 (양수)
	 * @param outflow 유출 합계 (양수로 표현)
	 * @param closingBalance 구간 종료 잔액
	 */
	public record Point(
			LocalDate date,
			PlanningPeriod.Granularity granularity,
			Money openingBalance,
			Money inflow,
			Money outflow,
			Money closingBalance) {

		public Point {
			Objects.requireNonNull(date, "date");
			Objects.requireNonNull(granularity, "granularity");
			Objects.requireNonNull(openingBalance, "openingBalance");
			Objects.requireNonNull(inflow, "inflow");
			Objects.requireNonNull(outflow, "outflow");
			Objects.requireNonNull(closingBalance, "closingBalance");
		}

		/** Cash Gap 판정 (BR-005) — 종료 잔액이 0원 미만인가. */
		public boolean isCashGap() {
			return closingBalance.isNegative();
		}

		/** 최소 유지 잔액 위반 판정 (BR-006) — 0원 이상이지만 기준 미만인가. */
		public boolean isReserveBreach(Money minimumReserve) {
			return !closingBalance.isNegative() && closingBalance.isLessThan(minimumReserve);
		}
	}
}
