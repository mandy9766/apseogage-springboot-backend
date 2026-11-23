package com.ssafy.apseogage.simulation.run.application;

import com.ssafy.apseogage.simulation.engine.domain.Money;
import java.util.Map;

/**
 * 접수 시 고정된 OPTIMIZATION Job 입력 Snapshot 의 해석 (CARD-06 Body → 탐색 인자).
 *
 * <p>{@link SimulationInput}과 같은 이유로 같은 잠정 경로를 쓴다 — {@code minimumReserve}는
 * Scenario/Store 설정 도메인이 붙기 전까지 {@code input.minimumReserve}로 받는다(BR-006/046).
 * CARD-06의 미승인 운영 정책은 같은 Job input의 {@code operatingPolicy}에 고정되며 Worker가
 * 별도로 읽는다. 이 필드가 없는 과거 내부 Job만 고정 scenario_version의 정책을 사용한다.
 *
 * <p>{@code tolerance} 키는 읽지 않는다 — 허용오차 밴딩을 폐기했다(2026-09-24, FR-OPT-007). 과거 Job
 * 입력에 남아 있어도 무시한다.
 *
 * @param minimumReserve 사업장 희망 잔액(BR-046). 없으면 0원
 */
public record OptimizationInput(Money minimumReserve) {

	/**
	 * @throws IllegalArgumentException 범위·형식 위반 — 호출자가 {@code INVALID_JOB_INPUT}으로 옮긴다
	 */
	public static OptimizationInput parse(Map<String, Object> input) {
		Map<String, Object> in = input == null ? Map.of() : input;

		long reserve = longOf(in.get("minimumReserve"), 0L);
		if (reserve < 0) {
			throw new IllegalArgumentException("minimumReserve 는 음수일 수 없다: " + reserve);
		}

		return new OptimizationInput(Money.of(reserve));
	}

	private static long longOf(Object v, long fallback) {
		if (v == null) {
			return fallback;
		}
		if (v instanceof Integer || v instanceof Long) {
			return ((Number) v).longValue();
		}
		if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
			return n.longValue();
		}
		throw new IllegalArgumentException("정수 금액이 아니다: " + v);
	}
}
