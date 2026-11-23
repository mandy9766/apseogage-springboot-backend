package com.ssafy.apseogage.simulation.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link PlanningPeriod} — 30일 일단위 + 12개월 월단위 (FR-SIM-003). */
class PlanningPeriodTest {

	private static final LocalDate BASE = LocalDate.of(2026, 3, 15);

	@Test
	@DisplayName("30일은 일 단위, 이후 12개월은 월 단위다 (FR-SIM-003)")
	void splitsIntoDailyThenMonthly() {
		List<PlanningPeriod.Bucket> buckets = PlanningPeriod.standardFrom(BASE).buckets();

		assertThat(buckets).hasSize(42);
		assertThat(buckets.subList(0, 30))
				.allMatch(b -> b.granularity() == PlanningPeriod.Granularity.DAILY);
		assertThat(buckets.subList(30, 42))
				.allMatch(b -> b.granularity() == PlanningPeriod.Granularity.MONTHLY);
	}

	@Test
	@DisplayName("일 단위 구간은 기준일부터 하루씩이다")
	void dailyBucketsAreSingleDays() {
		List<PlanningPeriod.Bucket> buckets = PlanningPeriod.standardFrom(BASE).buckets();

		assertThat(buckets.get(0).start()).isEqualTo(BASE);
		assertThat(buckets.get(0).end()).isEqualTo(BASE);
		assertThat(buckets.get(29).start()).isEqualTo(BASE.plusDays(29));
	}

	@Test
	@DisplayName("구간에 겹침도 빈틈도 없다")
	void bucketsAreContiguous() {
		List<PlanningPeriod.Bucket> buckets = PlanningPeriod.standardFrom(BASE).buckets();

		for (int i = 1; i < buckets.size(); i++) {
			assertThat(buckets.get(i).start())
					.as("구간 %d 는 직전 구간 종료 다음날에 시작해야 한다", i)
					.isEqualTo(buckets.get(i - 1).end().plusDays(1));
		}
	}

	@Test
	@DisplayName("윤년 2월을 지나도 월 단위 구간이 어긋나지 않는다")
	void handlesLeapFebruary() {
		// 2028 은 윤년. 2월 구간이 29일이어야 한다.
		PlanningPeriod period = new PlanningPeriod(LocalDate.of(2028, 2, 1), 0, 1);
		PlanningPeriod.Bucket february = period.buckets().get(0);

		assertThat(february.start()).isEqualTo(LocalDate.of(2028, 2, 1));
		assertThat(february.end()).isEqualTo(LocalDate.of(2028, 2, 29));
	}

	@Test
	@DisplayName("빈 기간은 만들 수 없다")
	void rejectsEmptyPeriod() {
		assertThatThrownBy(() -> new PlanningPeriod(BASE, 0, 0))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
