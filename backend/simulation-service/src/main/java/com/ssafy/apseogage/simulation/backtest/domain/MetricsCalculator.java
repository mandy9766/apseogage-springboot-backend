package com.ssafy.apseogage.simulation.backtest.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * MAE·WAPE 계산 (QA-009 Spec §구현범위 5, FR-BT-005).
 *
 * <p><b>MAE</b> 는 원 단위 {@code HALF_UP} — 반올림은 평균을 낸 마지막 단계에서 한 번만 한다.
 * <b>WAPE</b> 는 소수 6자리이고, 분모(실제값 절댓값 합)가 0 이면 값은 {@code null} 이고 사유가
 * {@code ZERO_ACTUAL_DENOMINATOR} 다 — 0 으로 나누거나 0 으로 대체하지 않는다(BR-007 정신).
 */
public final class MetricsCalculator {

	private MetricsCalculator() {
	}

	/** {@code wape}·{@code wapeUnavailableReason} 는 서로 배타적이다 — 하나가 있으면 다른 하나는 {@code null}. */
	public record ErrorMetric(long mae, BigDecimal wape, WapeUnavailableReason wapeUnavailableReason) {
	}

	public record WapeUnavailableReason(String code, String message) {
		public static final WapeUnavailableReason ZERO_ACTUAL_DENOMINATOR = new WapeUnavailableReason(
				"ZERO_ACTUAL_DENOMINATOR", "실제값이 모두 0원이라 오차율(WAPE)을 계산할 수 없습니다.");
	}

	/**
	 * @param predicted 예측값(원 단위). {@code actual} 과 같은 순서·같은 개수여야 한다
	 * @param actual 실제값(원 단위)
	 */
	public static ErrorMetric compute(List<Long> predicted, List<Long> actual) {
		Objects.requireNonNull(predicted, "predicted");
		Objects.requireNonNull(actual, "actual");
		if (predicted.size() != actual.size() || predicted.isEmpty()) {
			throw new IllegalArgumentException(
					"predicted·actual 은 같은 개수(1개 이상)여야 한다: predicted=" + predicted.size()
							+ " actual=" + actual.size());
		}

		MathContext mc = MathContext.DECIMAL128;
		BigDecimal errorSum = BigDecimal.ZERO;
		BigDecimal actualAbsSum = BigDecimal.ZERO;
		for (int i = 0; i < predicted.size(); i++) {
			long error = Math.absExact(Math.subtractExact(actual.get(i), predicted.get(i)));
			errorSum = errorSum.add(BigDecimal.valueOf(error));
			actualAbsSum = actualAbsSum.add(BigDecimal.valueOf(Math.absExact(actual.get(i))));
		}

		long mae = errorSum.divide(BigDecimal.valueOf(predicted.size()), mc)
				.setScale(0, RoundingMode.HALF_UP)
				.longValueExact();

		if (actualAbsSum.signum() == 0) {
			return new ErrorMetric(mae, null, WapeUnavailableReason.ZERO_ACTUAL_DENOMINATOR);
		}
		BigDecimal wape = errorSum.divide(actualAbsSum, mc).setScale(6, RoundingMode.HALF_UP);
		return new ErrorMetric(mae, wape, null);
	}
}
