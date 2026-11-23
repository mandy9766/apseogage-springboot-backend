package com.ssafy.apseogage.simulation.ai.explanation.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 결과가 이렇게 나온 원인 하나 ({@code AI-06} 의 {@code why[]}).
 *
 * <p><b>Engine 이 계산한 값이다.</b> AI 가 만들지 않는다 — 원인 귀속은 숫자 판정이고
 * 그건 Backend 몫이다 (`CLAUDE.md` §7, {@code FR-AI-010}).
 *
 * <p><b>지금도 항상 비어 있다 — 이유가 바뀌었다.</b> {@code BE-025}(원인 기여도 계산)는
 * 2026-09-11 에 머지되어 {@code simulation_result.cause_contributions} 에 쓰는 코드가
 * 생겼다. 그러나 {@code SimulationJobWorker} 가 카드를 {@code CashflowEntry} 로 전개하지
 * 않아({@code scenarioEntries} 가 항상 빈 리스트) 저장되는 값이 **빈 배열**이다.
 * 생산자는 카드 전개({@code BE-028~033})이고 미배선이다.
 *
 * <p>{@code BE-025} Spec §예외상황 7 이 이 상태를 "결함이 아니다" 로 명시한다. 읽는 자리는
 * 이미 있으므로 카드 전개가 들어오면 <b>코드 변경 없이</b> 채워진다. 판단 근거는 {@code OQ-032}.
 *
 * @param cardPublicId 원인이 된 카드. <b>가정에서 온 원인이면 {@code null}</b> 이며
 *                     그 자체가 의미다 ("겨울 매출 감소 가정" 처럼 카드가 없는 원인)
 * @param label        원인 명칭. 화면에 그대로 나간다
 * @param impactAmount 영향 금액 (원 단위 정수). 음수는 현금이 줄었다는 뜻이다
 * @param share        기여 비율 {@code 0.0 ~ 1.0}. 상호작용을 여러 카드에 중복
 *                     귀속하지 않으므로 합이 1.0 이 아닐 수 있다 ({@code FR-SIM-012})
 */
public record CauseContribution(
		String cardPublicId,
		String label,
		long impactAmount,
		BigDecimal share) {

	public CauseContribution {
		Objects.requireNonNull(label, "label");
		Objects.requireNonNull(share, "share");
	}
}
