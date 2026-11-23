package com.ssafy.apseogage.simulation.run.application;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import com.ssafy.apseogage.simulation.engine.domain.PlanningPeriod;
import java.util.Map;

/**
 * 접수 시 고정된 입력 Snapshot 의 해석 (SIM-01 Body → Engine 인자).
 *
 * <p>Worker 는 Job 행의 {@code input} 만 읽는다. 여기서 다른 테이블을 조회하면
 * 실행 시점의 값이 섞여 재현이 깨진다 (BR-020, NFR-001).
 *
 * @param horizonMonths SIM-01 {@code horizonMonths}. 1~12, 기본 12
 * @param minimumReserve 최소 유지 잔액(원). SIM-01·FIN-I01 어디에도 없어 {@code input.minimumReserve}
 *     로 받고, 없으면 0원이다 — Scenario/Store 설정 도메인이 붙기 전까지의 잠정 경로다.
 *     0원이면 Reserve 위반은 나지 않고 Cash Gap 만 판정된다 (BR-005/006 은 독립)
 */
public record SimulationInput(int horizonMonths, Money minimumReserve) {

	static final int DEFAULT_HORIZON_MONTHS = PlanningPeriod.DEFAULT_MONTHLY_MONTHS;

	/**
	 * @throws IllegalArgumentException 범위·형식 위반 — 호출자가 {@code INVALID_JOB_INPUT} 으로 바꾼다
	 */
	public static SimulationInput parse(Map<String, Object> input) {
		Map<String, Object> in = input == null ? Map.of() : input;

		int months = intOf(in.get("horizonMonths"), DEFAULT_HORIZON_MONTHS);
		if (months < 1 || months > PlanningPeriod.DEFAULT_MONTHLY_MONTHS) {
			throw new IllegalArgumentException("horizonMonths 는 1~12 다: " + months);
		}

		long reserve = longOf(in.get("minimumReserve"), 0L);
		if (reserve < 0) {
			throw new IllegalArgumentException("minimumReserve 는 음수일 수 없다: " + reserve);
		}
		return new SimulationInput(months, Money.of(reserve));
	}

	private static int intOf(Object v, int fallback) {
		if (v == null) {
			return fallback;
		}
		if (v instanceof Number n) {
			return n.intValue();
		}
		throw new IllegalArgumentException("정수가 아니다: " + v);
	}

	private static long longOf(Object v, long fallback) {
		if (v == null) {
			return fallback;
		}
		// 금액은 원 단위 정수다. 소수가 오면 입력 오류다 (FR-NORM-003).
		if (v instanceof Integer || v instanceof Long) {
			return ((Number) v).longValue();
		}
		if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
			return n.longValue();
		}
		throw new IllegalArgumentException("원 단위 정수가 아니다: " + v);
	}
}
