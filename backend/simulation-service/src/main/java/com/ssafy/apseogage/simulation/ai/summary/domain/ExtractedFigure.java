package com.ssafy.apseogage.simulation.ai.summary.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * AI 가 만든 문장에서 뽑아낸 숫자 하나.
 *
 * <p>이 값은 <b>검증 대상</b>이다. {@link SummaryMetric} 과 대조해 일치하지 않으면
 * 요약 전체를 폐기한다 (FR-AI-010, Spec 설계 1).
 *
 * @param raw   문장에 있던 원래 표기. 오류 진단용이며 로그에 남기지 않는다 (Spec 설계 7)
 * @param value 정규화한 값
 * @param unit  추정 단위
 * @param valid 전체 표기가 유효한지. false이면 value와 관계없이 검증 실패로 처리한다
 */
public record ExtractedFigure(String raw, BigDecimal value, MetricUnit unit, boolean valid) {

	public ExtractedFigure(String raw, BigDecimal value, MetricUnit unit) {
		this(raw, value, unit, true);
	}

	/** 파싱 불가 표기도 검증 대상으로 남긴다. 0은 자리표시자이며 값 비교에 사용하지 않는다. */
	public static ExtractedFigure invalidMoney(String raw) {
		return new ExtractedFigure(raw, BigDecimal.ZERO, MetricUnit.KRW, false);
	}

	public ExtractedFigure {
		Objects.requireNonNull(raw, "raw");
		Objects.requireNonNull(value, "value");
		Objects.requireNonNull(unit, "unit");
	}
}
