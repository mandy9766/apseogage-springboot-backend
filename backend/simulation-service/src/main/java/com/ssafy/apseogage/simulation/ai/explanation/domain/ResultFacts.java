package com.ssafy.apseogage.simulation.ai.explanation.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 저장된 시뮬레이션 결과에서 읽어온 <b>확정 사실</b>.
 *
 * <p>이 값들이 설명의 정본이다. AI 가 쓴 문장의 숫자는 전부 여기서 나온 값과 대조되고,
 * 하나라도 어긋나면 문장을 버린다 ({@code FR-AI-010}).
 *
 * <p><b>금액은 원 단위 정수다.</b> 실수로 다루면 표시 단계에서 반올림이 생기고,
 * 그 순간 교차검증이 자기 값과 어긋난다.
 *
 * <p>시점 필드가 {@code null} 인 것은 결함이 아니라 의미다 — {@code firstCashGapAt}
 * 이 {@code null} 이면 "자금 부족이 발생하지 않는다"는 뜻이고, 그건 가장 좋은
 * 결과다 ({@code FR-SIM-009}).
 *
 * @param resultPublicId       결과 공개 ID
 * @param preview              {@code PREVIEW} 결과인가. 참이면 설명하지 않는다 ({@code AI-06} 409)
 * @param riskVerdict          위험 판정
 * @param minimumBalance       최저 잔액 (원)
 * @param minimumBalanceAt     최저 잔액 시점. 없으면 {@code null}
 * @param maximumShortfall     최대 부족액 (원). 부족이 없으면 0
 * @param safetyMargin         안전마진 (원)
 * @param endingBalance        기말 잔액 (원)
 * @param firstCashGapAt       자금 부족이 처음 생기는 날. 없으면 {@code null}
 * @param cashGapRecoveryAt    자금 부족이 회복되는 날
 * @param firstReserveBreachAt 예비비가 처음 깨지는 날
 * @param reserveRecoveryAt    예비비가 회복되는 날
 * @param baseMonth            계산 기준월
 * @param basis                버전·기준 시각·가정
 * @param causes               원인 기여도 ({@code SimulationJobWorker}·BE-025 가 생산한다).
 *     카드 전개(BE-028~033)가 아직 없어 <b>지금은 항상 빈 목록</b> ({@code OQ-032})
 */
public record ResultFacts(
		String resultPublicId,
		boolean preview,
		String riskVerdict,
		long minimumBalance,
		LocalDate minimumBalanceAt,
		long maximumShortfall,
		long safetyMargin,
		long endingBalance,
		LocalDate firstCashGapAt,
		LocalDate cashGapRecoveryAt,
		LocalDate firstReserveBreachAt,
		LocalDate reserveRecoveryAt,
		LocalDate baseMonth,
		Long minimumMonthEndBalance,
		ExplanationBasis basis,
		List<CauseContribution> causes,
		ImprovementSuggestion suggestion) {

	public ResultFacts {
		Objects.requireNonNull(resultPublicId, "resultPublicId");
		Objects.requireNonNull(basis, "basis");
		causes = List.copyOf(Objects.requireNonNullElse(causes, List.of()));
	}

	/**
	 * 인용할 개선안이 있는가 ({@code S15P21A308-420}).
	 *
	 * <p>없는 것이 정상인 경우가 여럿이다 — BASELINE 결과(운영 정책 없음), 최적화 미실행,
	 * 관점 불일치, {@code V8} 이전 행이라 월별 축이 없음. 그때는 {@code whatIf} 를 비우고
	 * 사유를 남긴다. <b>추정하지 않는다</b> ({@code FR-SIM-022}).
	 */
	public boolean suggestionUnavailable() {
		return suggestion == null;
	}

	/** 자금 부족이 한 번도 생기지 않는 결과인가. */
	public boolean withoutCashGap() {
		return firstCashGapAt == null;
	}

	/** 원인 기여도를 아직 제공할 수 없는 상태인가 (카드가 없거나 {@code cause_contributions}가 비어 있음). */
	public boolean causesUnavailable() {
		return causes.isEmpty();
	}

	/** 기준 시각을 계약이 요구하는 offset 포함 형태로 돌려준다. */
	public OffsetDateTime dataSyncedAt() {
		return basis.dataSyncedAt();
	}
}
