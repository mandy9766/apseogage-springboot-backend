package com.ssafy.apseogage.simulation.backtest.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.backtest.domain.MetricsCalculator.ErrorMetric;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 값은 {@code infra/seed/hand-check/1.0.0.md} §9.4 의 수작업 계산과 원 단위·소수 6자리로 같아야 한다. */
class MetricsCalculatorTest {

	@Test
	@DisplayName("예측 규칙의 순현금흐름 MAE·WAPE(overall)가 hand-check §9.4 와 같다")
	void forecastNetCashFlowOverallMatchesHandCheck() {
		List<Long> predicted = List.of(514_487L, 555_646L, 514_487L);
		List<Long> actual = List.of(1_874_500L, 5_957_000L, 1_276_000L);

		ErrorMetric metric = MetricsCalculator.compute(predicted, actual);

		assertThat(metric.mae()).isEqualTo(2_507_627L);
		assertThat(metric.wape()).isEqualByComparingTo(new BigDecimal("0.826009"));
		assertThat(metric.wapeUnavailableReason()).isNull();
	}

	@Test
	@DisplayName("예측 거리별(horizon) MAE·WAPE 가 hand-check §9.4 와 같다")
	void perHorizonMatchesHandCheck() {
		record Case(long predicted, long actual, long expectedMae, String expectedWape) {
		}
		List<Case> cases = List.of(
				new Case(514_487L, 1_874_500L, 1_360_013L, "0.725534"),
				new Case(555_646L, 5_957_000L, 5_401_354L, "0.906724"),
				new Case(514_487L, 1_276_000L, 761_513L, "0.596797"));
		for (Case c : cases) {
			ErrorMetric metric = MetricsCalculator.compute(List.of(c.predicted()), List.of(c.actual()));
			assertThat(metric.mae()).as("actual=%d", c.actual()).isEqualTo(c.expectedMae());
			assertThat(metric.wape()).as("actual=%d", c.actual())
					.isEqualByComparingTo(new BigDecimal(c.expectedWape()));
		}
	}

	@Test
	@DisplayName("종료 잔액 MAE(overall)가 hand-check §9.4 와 같다")
	void balanceOverallMatchesHandCheck() {
		List<Long> predicted = List.of(9_414_887L, 9_970_533L, 10_485_020L);
		List<Long> actual = List.of(10_774_900L, 16_731_900L, 18_007_900L);

		ErrorMetric metric = MetricsCalculator.compute(predicted, actual);

		assertThat(metric.mae()).isEqualTo(5_214_753L);
	}

	@Test
	@DisplayName("실제값이 전부 0원이면 WAPE 는 null 이고 ZERO_ACTUAL_DENOMINATOR 사유가 실린다 — 0으로 나누지 않는다")
	void zeroActualDenominatorReturnsNullWapeWithReason() {
		ErrorMetric metric = MetricsCalculator.compute(List.of(100_000L), List.of(0L));

		assertThat(metric.mae()).isEqualTo(100_000L);
		assertThat(metric.wape()).isNull();
		assertThat(metric.wapeUnavailableReason())
				.isEqualTo(MetricsCalculator.WapeUnavailableReason.ZERO_ACTUAL_DENOMINATOR);
		assertThat(metric.wapeUnavailableReason().code()).isEqualTo("ZERO_ACTUAL_DENOMINATOR");
	}

	@Test
	@DisplayName("predicted·actual 개수가 다르면 거절한다")
	void rejectsMismatchedSizes() {
		assertThatThrownBy(() -> MetricsCalculator.compute(List.of(1L, 2L), List.of(1L)))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
