package com.ssafy.apseogage.simulation.engine.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * 기준월 포함 12개월 월별 원장 계산의 입력 (BE-022, Spec 2026-09-10-monthly-projection-engine).
 *
 * <p>{@link DailyLedgerInput}과 <b>같은 입력 Snapshot</b>을 쓴다 — 두 축이 같은 Twin Snapshot
 * 위에서 각자 계산한다는 계약(BR-008)이 {@code entries} 타입을 공유하는 것으로 드러난다.
 *
 * <p>{@code monthStartBalance}·{@code actualCashIn}·{@code actualCashOut}은 기준월 1일부터
 * {@code balanceAsOf}까지의 <b>실제 누적</b>이고, {@code openingBalance}는 {@code balanceAsOf}
 * 시점 잔액이다. 둘은 독립값이 아니라 {@code monthStartBalance + actualCashIn - actualCashOut =
 * openingBalance}를 만족해야 한다 — 어긋나면 같은 흐름이 이중 계산됐거나 어느 쪽에서도
 * 빠졌다는 뜻이라 <b>거부</b>한다 (FR-TWIN-007 "중복 없이 결합").
 *
 * <p>{@code coverageThrough}는 {@code entries}가 빠짐없이 채워진 마지막 날짜다. 12개월
 * ({@code baseMonth+11} 말일)을 채우지 못하면 거부한다 — 월별 전망 입력을 Financial이
 * 만드는지 Simulation이 전개하는지는 <b>OQ-031 미결</b>이고, 결정 전 방침은 "필수 입력으로
 * 요구하고 없으면 0원·추정으로 채우지 않는다"이다.
 *
 * @param storeId 어느 매장의 계산인지
 * @param twinVersion 입력으로 쓴 Twin 버전
 * @param baseDate 계산 기준일. 접수 Snapshot 이 정한다. {@code baseMonth() = YearMonth.from(baseDate)}
 * @param balanceAsOf openingBalance 가 반영된 마지막 데이터 기준 시각 (FIN-I01 {@code asOf})
 * @param openingBalance balanceAsOf 시점 현금 잔액
 * @param monthStartBalance 기준월 1일 시작 잔액 (FIN-I01 {@code monthToDate.monthStartBalance})
 * @param actualCashIn 기준월 1일 ~ balanceAsOf 의 당월 실제 유입 누적
 * @param actualCashOut 기준월 1일 ~ balanceAsOf 의 당월 실제 유출 누적
 * @param minimumReserve 접수 시 고정한 최소 유지 잔액. 음수 불가
 * @param monthlyGoals 월별 보유 목표 12개. 없으면 {@code null} — {@code Optional} 이 아니라
 *     {@code null} 자체가 계약값이다(BR-007). 있으면 정확히 12개여야 한다
 * @param coverageThrough entries 가 빠짐없이 채워진 마지막 날짜. {@code baseMonth+11} 말일에
 *     못 미치면 거부한다
 * @param confidenceLevel Twin 신뢰 수준
 * @param limitations 부족 항목·근사 가정·검증 한계
 * @param entries 정규화된 현금흐름 (Twin + 시나리오)
 */
public record MonthlyProjectionInput(
		long storeId,
		long twinVersion,
		LocalDate baseDate,
		LocalDate balanceAsOf,
		Money openingBalance,
		Money monthStartBalance,
		Money actualCashIn,
		Money actualCashOut,
		Money minimumReserve,
		List<Money> monthlyGoals,
		LocalDate coverageThrough,
		String confidenceLevel,
		List<String> limitations,
		List<CashflowEntry> entries) {

	public MonthlyProjectionInput {
		Objects.requireNonNull(baseDate, "baseDate");
		Objects.requireNonNull(balanceAsOf, "balanceAsOf");
		Objects.requireNonNull(openingBalance, "openingBalance");
		Objects.requireNonNull(monthStartBalance, "monthStartBalance");
		Objects.requireNonNull(actualCashIn, "actualCashIn");
		Objects.requireNonNull(actualCashOut, "actualCashOut");
		Objects.requireNonNull(minimumReserve, "minimumReserve");
		Objects.requireNonNull(coverageThrough, "coverageThrough");
		Objects.requireNonNull(confidenceLevel, "confidenceLevel");
		Objects.requireNonNull(limitations, "limitations");
		Objects.requireNonNull(entries, "entries");

		if (minimumReserve.isNegative()) {
			throw new IllegalArgumentException("최소 유지 잔액은 음수일 수 없다: " + minimumReserve);
		}
		if (!"HIGH".equals(confidenceLevel) && !"MEDIUM".equals(confidenceLevel) && !"LOW".equals(confidenceLevel)) {
			// FR-TWIN-008 — 모르는 신뢰 수준을 LOW 로 추정하지 않는다. 거부한다.
			throw new IllegalArgumentException("confidenceLevel 이 없거나 알 수 없다: " + confidenceLevel);
		}
		if (balanceAsOf.isAfter(baseDate)) {
			// FIN-I01 §2 — 조용히 0원 보정하지 않는다. 호출자(Worker)가 409 TWIN_NOT_READY 로 옮긴다.
			throw new IllegalArgumentException(
					"balanceAsOf(" + balanceAsOf + ") 가 baseDate(" + baseDate + ") 이후일 수 없다");
		}

		YearMonth baseMonth = YearMonth.from(baseDate);
		if (YearMonth.from(balanceAsOf).isBefore(baseMonth)
				&& (!actualCashIn.equals(Money.ZERO) || !actualCashOut.equals(Money.ZERO))) {
			throw new IllegalArgumentException("balanceAsOf(" + balanceAsOf
					+ ") 가 기준월 이전인데 당월 실제 유입·유출이 0 이 아니다 — 당월 실제가 있을 수 없다");
		}

		try {
			Money impliedOpening = monthStartBalance.plus(actualCashIn).minus(actualCashOut);
			if (!impliedOpening.equals(openingBalance)) {
				// 네 필드(monthStartBalance·actualCashIn·actualCashOut·openingBalance) 사이의
				// 정합성만 본다. entries 레벨의 중복은 이 식으로 검출할 수 없다 — 그 경계는
				// 어댑터가 asOf 시각으로 가른다 (OQ-034).
				throw new IllegalArgumentException("monthStartBalance + actualCashIn - actualCashOut("
						+ impliedOpening + ") 가 openingBalance(" + openingBalance
						+ ") 와 다르다 — 같은 흐름이 이중 계산됐거나 빠졌을 수 있다");
			}
		} catch (ArithmeticException overflow) {
			throw new IllegalArgumentException(
					"기준월 결합 항등식 계산이 overflow 됐다: " + overflow.getMessage(), overflow);
		}

		LocalDate requiredThrough = baseMonth.plusMonths(11).atEndOfMonth();
		if (coverageThrough.isBefore(requiredThrough)) {
			// OQ-031 미결 — 월별 전망 입력을 0원·추정으로 채우지 않고 거부한다.
			throw new IllegalArgumentException("coverageThrough(" + coverageThrough + ") 가 " + requiredThrough
					+ " 를 채우지 못한다 — 12개월 월별 전망 입력이 불완전하다 (OQ-031)");
		}

		if (monthlyGoals != null && monthlyGoals.size() != 12) {
			throw new IllegalArgumentException("monthlyGoals 는 12개여야 한다: " + monthlyGoals.size());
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
		monthlyGoals = monthlyGoals == null ? null : List.copyOf(monthlyGoals);
	}

	/** 기준월. {@code baseDate} 가 속한 연월이다 (FR-TWIN-007). */
	public YearMonth baseMonth() {
		return YearMonth.from(baseDate);
	}

	/**
	 * {@code monthlyGoals}만 바꾼 새 입력을 만든다 (BE-024, Spec 2026-09-11-dashboard-goal-metrics
	 * §구현범위 5). Twin 정규화({@code RestTwinSnapshotClient})는 목표를 모르므로 {@code null}로
	 * 만들고, Worker가 {@link MonthlyGoals}를 계산한 뒤 이 메서드로 주입한다. canonical 생성자를
	 * 다시 타므로 12칸 검증이 재적용된다.
	 */
	public MonthlyProjectionInput withMonthlyGoals(List<Money> monthlyGoals) {
		return new MonthlyProjectionInput(storeId, twinVersion, baseDate, balanceAsOf, openingBalance,
				monthStartBalance, actualCashIn, actualCashOut, minimumReserve, monthlyGoals,
				coverageThrough, confidenceLevel, limitations, entries);
	}
}
