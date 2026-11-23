package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;

/**
 * 기준월 칸의 실제 누적과 잔여 예상 분리 근거 (SIM-02·TWIN-05 {@code currentMonthBasis}).
 *
 * <p>{@code months[0].cashIn = actualCashIn + expectedCashIn}, {@code cashOut}도 같은 식이다.
 * 화면과 테스트가 이 합을 확인할 수 있어야 한다는 것이 이 객체의 존재 이유다
 * (FR-TWIN-007 "중복 없이 결합").
 *
 * @param month 기준월
 * @param monthStartBalance 기준월 1일 시작 잔액
 * @param actualThrough 실제 누적이 반영된 마지막 시각 ({@code balanceAsOf})
 * @param actualCashIn 기준월 1일 ~ actualThrough 의 실제 유입 누적
 * @param actualCashOut 기준월 1일 ~ actualThrough 의 실제 유출 누적
 * @param expectedCashIn actualThrough 이후 기준월 안의 잔여 예상 유입
 * @param expectedCashOut actualThrough 이후 기준월 안의 잔여 예상 유출
 */
public record CurrentMonthBasis(
		YearMonth month,
		Money monthStartBalance,
		LocalDate actualThrough,
		Money actualCashIn,
		Money actualCashOut,
		Money expectedCashIn,
		Money expectedCashOut) {

	public CurrentMonthBasis {
		Objects.requireNonNull(month, "month");
		Objects.requireNonNull(monthStartBalance, "monthStartBalance");
		Objects.requireNonNull(actualThrough, "actualThrough");
		Objects.requireNonNull(actualCashIn, "actualCashIn");
		Objects.requireNonNull(actualCashOut, "actualCashOut");
		Objects.requireNonNull(expectedCashIn, "expectedCashIn");
		Objects.requireNonNull(expectedCashOut, "expectedCashOut");
	}
}
