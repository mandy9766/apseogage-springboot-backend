package com.ssafy.apseogage.simulation.engine.domain;

import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * 기준월 포함 12개월 월별 원장 계산 결과 (BE-022, Spec 2026-09-10-monthly-projection-engine).
 *
 * <p>기존 {@link SimulationEngine#run}(두 축 결합 경로)·{@link SimulationEngine#runDaily}와
 * <b>별도 진입점</b>({@link SimulationEngine#runMonthly})의 결과다. 30일 뒤에 이어 붙이지 않고
 * <b>같은 입력으로 따로</b> 계산한다 (BR-008). 두 축을 합산하는 코드는 어디에도 없다 —
 * 합산할 일이 없기 때문이다.
 *
 * @param engineVersion 이 결과를 만든 엔진 버전. 재현에 필요하다 (FR-SIM-015). 두 축은 같은
 *     입력 Snapshot과 같은 engineVersion에서 각각 계산한다 — {@link SimulationOutcome}과 같은
 *     상수({@link SimulationEngine#ENGINE_VERSION})를 쓴다
 * @param storeId 어느 매장의 계산인지
 * @param twinVersion 입력으로 쓴 Twin 버전
 * @param baseMonth 12칸의 첫 달
 * @param months 12개 월별 행. {@code baseMonth} ~ {@code baseMonth+11}
 * @param risk 12개월 월말 위험 지표
 * @param currentMonthBasis 기준월 칸의 실제 누적과 잔여 예상 분리 근거
 * @param limitations 입력 limitations + 월중 위험 판정 한계 문구
 */
public record MonthlyProjection(
		String engineVersion,
		long storeId,
		long twinVersion,
		YearMonth baseMonth,
		List<Month> months,
		MonthlyRisk risk,
		CurrentMonthBasis currentMonthBasis,
		List<String> limitations) {

	public MonthlyProjection {
		Objects.requireNonNull(engineVersion, "engineVersion");
		Objects.requireNonNull(baseMonth, "baseMonth");
		Objects.requireNonNull(months, "months");
		Objects.requireNonNull(risk, "risk");
		Objects.requireNonNull(currentMonthBasis, "currentMonthBasis");
		Objects.requireNonNull(limitations, "limitations");
		months = List.copyOf(months);
		limitations = List.copyOf(limitations);
	}

	/**
	 * 한 달 원장.
	 *
	 * @param month 캘린더 월
	 * @param startingBalance 월 시작 잔액
	 * @param cashIn 유입 합계 (양수)
	 * @param cashOut 유출 합계 (양수로 표현)
	 * @param endingBalance 월말 잔액
	 * @param confidence 이 결과의 신뢰 수준 (FR-TWIN-008)
	 */
	public record Month(
			YearMonth month,
			Money startingBalance,
			Money cashIn,
			Money cashOut,
			Money endingBalance,
			String confidence) {

		public Month {
			Objects.requireNonNull(month, "month");
			Objects.requireNonNull(startingBalance, "startingBalance");
			Objects.requireNonNull(cashIn, "cashIn");
			Objects.requireNonNull(cashOut, "cashOut");
			Objects.requireNonNull(endingBalance, "endingBalance");
			Objects.requireNonNull(confidence, "confidence");
		}

		/** 순현금흐름 = 유입 - 유출. {@code 매출 - 비용}으로 대체하지 않는다 (BE-022 상세 동작). */
		public Money netCashFlow() {
			return cashIn.minus(cashOut);
		}

		/** 월말 잔액이 0원 미만인가 (BR-005). */
		public boolean isCashGap() {
			return endingBalance.isNegative();
		}

		/**
		 * 월말 잔액이 minimumReserve 미만인가 (BR-006).
		 *
		 * <p>음수 잔액도 포함한다 — Cash Gap 과 배타적이지 않다. {@link MonthlyRisk} 클래스 주석 참조.
		 */
		public boolean isReserveBreach(Money minimumReserve) {
			return endingBalance.isLessThan(minimumReserve);
		}
	}
}
