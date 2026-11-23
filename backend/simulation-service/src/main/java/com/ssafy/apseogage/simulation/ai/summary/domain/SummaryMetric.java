package com.ssafy.apseogage.simulation.ai.summary.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 요약이 인용할 수 있는 확정 수치 하나 (AI-15 응답의 {@code metrics[]}).
 *
 * <p><b>이 값은 항상 {@code TwinReadTool} 의 payload 에서만 만든다.</b> AI 가 제안한 숫자로
 * 만들지 않는다 — 대조의 기준이 대조 대상에서 나오면 대조가 성립하지 않는다 (Spec 설계 5).
 *
 * <p>{@code code} 는 프런트가 분기하는 안정적인 식별자다. {@code label} 은 표시용이라
 * 바뀔 수 있다.
 *
 * @param code   지표 코드. 한 번 쓰면 다른 의미로 재사용하지 않는다
 * @param label  화면 표시 이름
 * @param value  Twin 확정값. 금액은 정수, 비율은 소수점 첫째 자리
 * @param unit   단위
 * @param from   기준 기간 시작일 (포함)
 * @param to     기준 기간 종료일 (포함)
 */
public record SummaryMetric(
		String code,
		String label,
		BigDecimal value,
		MetricUnit unit,
		LocalDate from,
		LocalDate to) {

	public SummaryMetric {
		Objects.requireNonNull(code, "code");
		Objects.requireNonNull(label, "label");
		Objects.requireNonNull(value, "value");
		Objects.requireNonNull(unit, "unit");
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(to, "to");
	}

	/** 원 단위 정수 지표. */
	public static SummaryMetric money(String code, String label, long value, LocalDate from, LocalDate to) {
		return new SummaryMetric(code, label, BigDecimal.valueOf(value), MetricUnit.KRW, from, to);
	}

	/**
	 * 백분율 지표. 소수점 첫째 자리로 고정한다.
	 *
	 * <p>{@code TwinReadTool} 이 이미 첫째 자리로 반올림해 돌려주지만, 자리수를 여기서
	 * 다시 고정해 둔다. 비교는 {@link BigDecimal#compareTo} 로 하므로 {@code 25.5} 와
	 * {@code 25.50} 이 같게 취급되지만, 응답 직렬화 결과를 일정하게 유지하려면 자리수도 같아야 한다.
	 */
	public static SummaryMetric percent(String code, String label, double value, LocalDate from, LocalDate to) {
		return new SummaryMetric(
				code, label,
				BigDecimal.valueOf(Math.round(value * 10.0) / 10.0).setScale(1, java.math.RoundingMode.HALF_UP),
				MetricUnit.PERCENT, from, to);
	}

	/** 건수 지표. */
	public static SummaryMetric count(String code, String label, long value, LocalDate from, LocalDate to) {
		return new SummaryMetric(code, label, BigDecimal.valueOf(value), MetricUnit.COUNT, from, to);
	}

	/** 일수 지표. */
	public static SummaryMetric days(String code, String label, long value, LocalDate from, LocalDate to) {
		return new SummaryMetric(code, label, BigDecimal.valueOf(value), MetricUnit.DAYS, from, to);
	}
}
