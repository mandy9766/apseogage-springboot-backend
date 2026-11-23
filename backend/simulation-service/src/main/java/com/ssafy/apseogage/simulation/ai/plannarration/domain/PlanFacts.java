package com.ssafy.apseogage.simulation.ai.plannarration.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 추천안 하나에 대해 <b>인용해도 되는 확정 사실</b> ({@code S15P21A308-296}).
 *
 * <p>여기 없는 값은 {@code AI-005} 문장에 쓸 수 없다. 특히 {@code OPT-02}
 * {@code plans[].metrics} 의 {@code additionalFinanceCost}·{@code scheduleDelayDays}·
 * {@code newDebt} <b>세 값은 일부러 빠져 있다</b> — 카드 전개 비교가 없어 항상 0 인데,
 * 그 0 은 "없다"가 아니라 "모른다"다 (Spec 설계 2).
 *
 * <p><b>금액은 원 단위 정수다.</b> 실수로 다루면 표시 단계의 반올림이 교차검증을
 * 자기 값과 어긋나게 만든다.
 *
 * @param candidatePublicId 후보 공개 ID ({@code cnd_…}). 추적용이며 문장에 넣지 않는다
 * @param perspective       관점. {@code KEEP_RESERVE} 또는 {@code MAX_REVENUE}
 * @param title             화면에 쓰는 이름 (예: 지키기형 추천)
 * @param changes           이 추천안이 바꾸는 것. 카드 제목과 이동 월만 담는다
 * @param kept              그대로 두는 것 (잠금·직접 선택 카드)
 * @param minimumBalance    최저 잔액 (원)
 * @param safetyMargin      안전마진 (원)
 * @param firstCashGapAt    자금 부족이 처음 생기는 날. <b>{@code null} 이면 결함이 아니라
 *                          "부족이 없다"는 뜻이고, 그건 가장 좋은 결과다</b> ({@code FR-SIM-009})
 */
public record PlanFacts(
		String candidatePublicId,
		String perspective,
		String title,
		List<String> changes,
		List<String> kept,
		long minimumBalance,
		long safetyMargin,
		LocalDate firstCashGapAt) {

	public PlanFacts {
		Objects.requireNonNull(candidatePublicId, "candidatePublicId");
		Objects.requireNonNull(perspective, "perspective");
		changes = List.copyOf(Objects.requireNonNullElse(changes, List.of()));
		kept = List.copyOf(Objects.requireNonNullElse(kept, List.of()));
	}

	/** 자금 부족이 한 번도 생기지 않는 추천안인가. */
	public boolean withoutCashGap() {
		return firstCashGapAt == null;
	}

	/**
	 * 설명할 것이 있는가.
	 *
	 * <p>바꾸는 것이 없으면 "무엇을 감수하는가"에 답할 수 없다. 그때 문장을 만들면
	 * 근거 없는 서술이 된다 — 만들지 않는다 ({@code FR-SIM-022}).
	 */
	public boolean nothingToExplain() {
		return changes.isEmpty();
	}
}
