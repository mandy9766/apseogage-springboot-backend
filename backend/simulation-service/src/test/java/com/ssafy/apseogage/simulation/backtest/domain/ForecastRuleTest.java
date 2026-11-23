package com.ssafy.apseogage.simulation.backtest.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.simulation.backtest.domain.ForecastRule.MonthPrediction;
import com.ssafy.apseogage.simulation.backtest.domain.ForecastRule.TrainingMonth;
import java.time.DayOfWeek;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code recent-3m-businessday-v1} — 값은 {@code infra/seed/hand-check/1.0.0.md} §9.2 의
 * 수작업 계산과 원 단위로 일치해야 한다(NFR-002, Engine 출력 복사 금지).
 */
class ForecastRuleTest {

	private static final BusinessDayCalendar CALENDAR = new BusinessDayCalendar(
			DayOfWeek.MONDAY, Set.of());

	private static final List<TrainingMonth> LAST_3_TRAINING_MONTHS = List.of(
			new TrainingMonth(YearMonth.of(2026, 3), 425_700L, 26),
			new TrainingMonth(YearMonth.of(2026, 4), 3_153_700L, 26),
			new TrainingMonth(YearMonth.of(2026, 5), -1_974_200L, 26));

	private static final long TRAINING_END_BALANCE = 8_900_400L;

	@Test
	@DisplayName("영업일 25·27·25 인 세 예측 월의 예측값이 hand-check §9.2 와 원 단위로 같다")
	void predictsExactHandCheckedValues() {
		// 이 캘린더는 예측 월의 영업일 수만 필요하다 — 2026-06=25, 07=27, 08=25 가 되도록
		// 실제 seed calendar.json 의 휴무일(매주 월요일 + 2026-08-15)을 그대로 반영한다.
		BusinessDayCalendar seedCalendar = new BusinessDayCalendar(DayOfWeek.MONDAY,
				Set.of(java.time.LocalDate.of(2026, 8, 15)));

		List<MonthPrediction> predictions = ForecastRule.predict(LAST_3_TRAINING_MONTHS,
				TRAINING_END_BALANCE, List.of(YearMonth.of(2026, 6), YearMonth.of(2026, 7), YearMonth.of(2026, 8)),
				seedCalendar);

		assertThat(predictions).hasSize(3);
		assertThat(predictions.get(0).netCashFlow()).isEqualTo(514_487L);
		assertThat(predictions.get(0).closingBalance()).isEqualTo(9_414_887L);
		assertThat(predictions.get(1).netCashFlow()).isEqualTo(555_646L);
		assertThat(predictions.get(1).closingBalance()).isEqualTo(9_970_533L);
		assertThat(predictions.get(2).netCashFlow()).isEqualTo(514_487L);
		assertThat(predictions.get(2).closingBalance()).isEqualTo(10_485_020L);
	}

	@Test
	@DisplayName("학습 마지막 3개월이 3개가 아니면 거절한다 — 규칙 이름 자체가 3개월 고정이다")
	void rejectsWrongTrainingMonthCount() {
		assertThatThrownBy(() -> ForecastRule.predict(
				List.of(LAST_3_TRAINING_MONTHS.get(0), LAST_3_TRAINING_MONTHS.get(1)),
				TRAINING_END_BALANCE, List.of(YearMonth.of(2026, 6)), CALENDAR))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("반올림은 예측 월별 순현금흐름을 만드는 단계에서 한 번만 한다 — 중간 반올림 누적과 값이 달라야 한다")
	void roundsOnlyOnceNotAtEachIntermediateStep() {
		// 각 학습 월의 영업일당 값을 먼저 반올림한 뒤(중간 반올림) 평균 내면 최종 예측값이 달라진다는
		// 사실 자체가 "중간 반올림을 하지 않는다"는 요구가 실질적임을 보여준다.
		long perDay1 = Math.round(425_700.0 / 26); // 16373 (반내림)
		long perDay2 = Math.round(3_153_700.0 / 26); // 121296
		long perDay3 = Math.round(-1_974_200.0 / 26); // -75931
		double prematurelyRoundedAverage = (perDay1 + perDay2 + perDay3) / 3.0;
		long prematurelyRoundedPrediction = Math.round(prematurelyRoundedAverage * 25);

		BusinessDayCalendar seedCalendar = new BusinessDayCalendar(DayOfWeek.MONDAY, Set.of());
		List<MonthPrediction> predictions = ForecastRule.predict(LAST_3_TRAINING_MONTHS,
				TRAINING_END_BALANCE, List.of(YearMonth.of(2026, 6)), seedCalendar);

		// isNotEqualTo 를 뒤에 붙이면 앞의 isEqualTo 가 통과하는 순간 자동으로 참이 되는
		// 중복 단언이다. 두 값이 실제로 갈린다는 사실 자체를 먼저 고정한다 — 영업일 수가
		// 나눠떨어지는 입력으로 바뀌면 이 테스트가 의미를 잃는데, 그때 여기서 먼저 깨진다.
		assertThat(prematurelyRoundedPrediction)
				.as("중간 반올림 해석은 다른 값(514,483)을 낸다 — 두 해석이 갈리는 입력이어야 검증이 성립한다")
				.isEqualTo(514_483L);
		assertThat(predictions.get(0).netCashFlow())
				.as("한 번만 반올림한 값이어야 한다")
				.isEqualTo(514_487L);
	}
}
