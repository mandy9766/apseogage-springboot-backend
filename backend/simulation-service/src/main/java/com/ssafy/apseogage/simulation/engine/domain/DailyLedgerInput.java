package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 30일 일별 원장 계산의 입력 (BE-021, Spec 2026-09-10-daily-cashflow-engine).
 *
 * <p>{@code baseDate}(계산 기준일)와 {@code balanceAsOf}(잔액이 반영된 마지막 시각)를
 * <b>분리</b>한다. 하나로 합치면 "{@code asOf}에서 날짜를 파생한다"가 코드 구조상 강제되고,
 * 이는 FIN-I01 계약이 금지한 경로다.
 *
 * <p>{@code minimumReserve}는 <b>필수</b>다. 없으면 0원으로 채우지 않고 거부한다 —
 * 0원으로 채우면 최소 유지 잔액 위반이 영원히 발생하지 않고, 그건 "안전하다"가 아니라
 * "기준이 없다"는 뜻이다 (FR-TWIN-008, FR-SIM-006).
 *
 * @param storeId 어느 매장의 계산인지
 * @param twinVersion 입력으로 쓴 Twin 버전
 * @param baseDate 계산 기준일. 접수 Snapshot 이 정한다 (FR-TWIN-006)
 * @param balanceAsOf openingBalance 가 반영된 마지막 데이터 기준 시각 (FIN-I01 {@code asOf})
 * @param openingBalance balanceAsOf 시점 현금 잔액
 * @param minimumReserve 접수 시 고정한 최소 유지 잔액. 음수 불가
 * @param confidenceLevel Twin 신뢰 수준
 * @param limitations 부족 항목·근사 가정·검증 한계
 * @param entries 정규화된 현금흐름 (Twin + 시나리오)
 */
public record DailyLedgerInput(
		long storeId,
		long twinVersion,
		LocalDate baseDate,
		LocalDate balanceAsOf,
		Money openingBalance,
		Money minimumReserve,
		String confidenceLevel,
		List<String> limitations,
		List<CashflowEntry> entries) {

	public DailyLedgerInput {
		Objects.requireNonNull(baseDate, "baseDate");
		Objects.requireNonNull(balanceAsOf, "balanceAsOf");
		Objects.requireNonNull(openingBalance, "openingBalance");
		Objects.requireNonNull(minimumReserve, "minimumReserve");
		Objects.requireNonNull(confidenceLevel, "confidenceLevel");
		Objects.requireNonNull(limitations, "limitations");
		Objects.requireNonNull(entries, "entries");

		if (minimumReserve.isNegative()) {
			throw new IllegalArgumentException("최소 유지 잔액은 음수일 수 없다: " + minimumReserve);
		}
		if (balanceAsOf.isAfter(baseDate)) {
			// FIN-I01 §2 — 조용히 0원 보정하지 않는다. 호출자(Worker)가 409 TWIN_NOT_READY 로 옮긴다.
			throw new IllegalArgumentException(
					"balanceAsOf(" + balanceAsOf + ") 가 baseDate(" + baseDate + ") 이후일 수 없다");
		}

		long duplicateEventId = entries.stream()
				.map(CashflowEntry::eventId)
				.filter(Objects::nonNull)
				.distinct()
				.count();
		long withEventId = entries.stream().map(CashflowEntry::eventId).filter(Objects::nonNull).count();
		if (duplicateEventId != withEventId) {
			throw new IllegalArgumentException("entries 안에 동일 eventId 가 중복됐다");
		}

		limitations = List.copyOf(limitations);
		entries = List.copyOf(entries);
	}
}
