package com.ssafy.apseogage.financial.integration.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * "요청한 구간" 과 "실제로 받은 구간" 을 함께 들고 다닌다.
 *
 * <p>FR-DATA-002 는 <b>실제 수집 기간·거래 건수·부족 기간과 분석 신뢰 수준</b>을 표시하라고
 * 요구한다. 요청 구간만 저장하면 12개월을 달라고 했고 3개월을 받았을 때
 * 화면이 12개월을 수집한 것처럼 보인다.
 *
 * <p>부족 기간을 0으로 만들려고 없는 기간을 추정 생성하지 않는다 (BR-045).
 *
 * @param actualFrom 실제 반환된 가장 이른 거래일. 0건이면 null
 * @param actualTo 실제 반환된 가장 늦은 거래일. 0건이면 null
 */
public record CollectionWindow(
		LocalDate requestedFrom,
		LocalDate requestedTo,
		LocalDate actualFrom,
		LocalDate actualTo,
		int recordCount) {

	public static CollectionWindow empty(LocalDate requestedFrom, LocalDate requestedTo) {
		return new CollectionWindow(requestedFrom, requestedTo, null, null, 0);
	}

	/** 실제로 커버된 개월 수. 0건이면 0 이다. */
	public long coveredMonths() {
		if (actualFrom == null || actualTo == null) {
			return 0;
		}
		return ChronoUnit.MONTHS.between(actualFrom.withDayOfMonth(1), actualTo.withDayOfMonth(1)) + 1;
	}

	/** 목표(보통 12개월) 대비 부족 개월 수. 화면에 그대로 표시한다. */
	public long shortfallMonths(int targetMonths) {
		return Math.max(0, targetMonths - coveredMonths());
	}
}
