package com.ssafy.apseogage.simulation.ai.summary.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 요약이 인용할 수 있는 확정 <b>시점</b>.
 *
 * <p><b>왜 {@link SummaryMetric} 과 나누는가.</b> 날짜는 숫자가 아니다.
 * {@code SummaryMetric.value} 는 {@code BigDecimal} 이라 날짜를 담으려면
 * {@code 20260910} 같은 인코딩이 필요하고, 그러면 프런트가 되파싱해야 한다.
 * 별도 배열로 두면 {@code metrics[].value} 가 계속 순수한 숫자다.
 *
 * <p><b>왜 검증해야 하는가.</b> 챗봇에서 가장 흔한 질문이 "언제 부족해져요?" 다.
 * AI 가 시점을 틀리게 말해도 잡지 못하면 사용자가 그 날짜를 믿고 자금을 준비한다 —
 * 금액을 틀리는 것과 같은 무게의 피해다 (`FR-AI-010`).
 *
 * @param code  안정적인 식별자 (예: {@code FIRST_CASH_GAP_AT})
 * @param label 화면 표시 이름
 * @param date  확정 시점. {@code null} 이면 "그런 시점이 없다"는 뜻이며 그 자체가 의미다
 *              (예: {@code firstCashGapAt} 가 null 이면 자금 부족이 발생하지 않는다, `FR-SIM-009`)
 */
public record SummaryTimepoint(String code, String label, LocalDate date) {

	public SummaryTimepoint {
		Objects.requireNonNull(code, "code");
		Objects.requireNonNull(label, "label");
	}

	/** 시점이 있는지. {@code null} 은 결함이 아니라 "해당 없음" 이다. */
	public boolean exists() {
		return date != null;
	}
}
