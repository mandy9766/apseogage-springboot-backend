package com.ssafy.apseogage.simulation.engine.domain;

import java.util.List;
import java.util.Objects;

/**
 * 엔진에 주입되는 Financial Twin 스냅샷.
 *
 * <p><b>엔진은 Twin 을 조회하지 않는다. 인자로 받는다.</b>
 * Repository 나 Internal REST 를 여기서 부르면 세 가지가 동시에 깨진다.
 * <ol>
 *   <li>Scenario 가 Financial 스키마에 의존하게 된다 (CLAUDE.md §6)
 *   <li>같은 입력으로 다시 돌려도 그 사이 Twin 이 바뀌면 결과가 달라진다 (NFR-001)
 *   <li>후보를 100개 평가하면 Twin 을 100번 가져오게 된다
 * </ol>
 *
 * <p><b>1 SimulationRun = 1 TwinSnapshot</b> — Run 시작 시 한 번 받아 모든 후보에 같은 것을 쓴다.
 *
 * @param storeId 어느 매장의 Twin 인지 (기획서 §77 Store 1:1 Financial Twin).
 *     {@code business_id} 는 권한 경계이고 {@code store_id} 가 분석 단위다.
 *     엔진은 권한을 판정하지 않으므로 businessId 를 받지 않는다 — Ownership 은 Edge 책임이다
 * @param twinVersion 어느 Twin 버전으로 계산했는지. 결과에 반드시 기록된다 (FR-SIM-015)
 * @param openingBalance 기준일 시작 잔액
 * @param minimumReserve 사용자가 정한 최소 유지 잔액 (BR-006, BR-007)
 * @param entries Twin 이 이미 알고 있는 현금흐름
 */
public record TwinSnapshot(
		long storeId,
		long twinVersion,
		Money openingBalance,
		Money minimumReserve,
		List<CashflowEntry> entries) {

	public TwinSnapshot {
		Objects.requireNonNull(openingBalance, "openingBalance");
		Objects.requireNonNull(minimumReserve, "minimumReserve");
		Objects.requireNonNull(entries, "entries");
		if (minimumReserve.isNegative()) {
			throw new IllegalArgumentException("최소 유지 잔액은 음수일 수 없다: " + minimumReserve);
		}
		entries = List.copyOf(entries);
	}
}
