package com.ssafy.apseogage.simulation.engine.domain;

import java.util.Objects;
import java.util.Optional;

/**
 * 엔진 계산 결과 한 벌.
 *
 * <p>Cash Gap 과 최소 유지 잔액 위반이 <b>별도 필드</b>다 (FR-RES-014).
 * 화면은 이 둘을 다른 문구로 표시해야 한다.
 *
 * <p>AI 설명에 들어가는 모든 금액·날짜는 여기서 나와야 한다 (CLAUDE.md §7).
 * AI 가 만든 숫자를 여기에 채워 넣지 않는다 (FR-SIM-014, FR-AI-010).
 *
 * @param engineVersion 이 결과를 만든 엔진 버전. 재현에 필요하다 (FR-SIM-015)
 * @param storeId 어느 매장 기준 결과인지 (기획서 §77)
 * @param twinVersion 입력으로 쓴 Twin 버전 (FR-SIM-015)
 */
public record SimulationOutcome(
		String engineVersion,
		long storeId,
		long twinVersion,
		CashflowTimeline timeline,
		CashGap cashGap,
		ReserveBreach reserveBreach,
		SafetyMargin safetyMargin) {

	public SimulationOutcome {
		Objects.requireNonNull(engineVersion, "engineVersion");
		Objects.requireNonNull(timeline, "timeline");
		Objects.requireNonNull(safetyMargin, "safetyMargin");
	}

	/** Cash Gap 이 있으면 준다 (BR-005). 최소 유지 잔액 위반과 혼동하지 않는다. */
	public Optional<CashGap> cashGapIfAny() {
		return Optional.ofNullable(cashGap);
	}

	/** 최소 유지 잔액 위반이 있으면 준다 (BR-006). */
	public Optional<ReserveBreach> reserveBreachIfAny() {
		return Optional.ofNullable(reserveBreach);
	}

	/** 최대 부족액 (FR-SIM-008) — 최저 잔액이 음수면 절댓값, 아니면 0원. */
	public Money maximumShortfall() {
		return cashGap == null ? Money.ZERO : cashGap.maximumShortfall();
	}
}
