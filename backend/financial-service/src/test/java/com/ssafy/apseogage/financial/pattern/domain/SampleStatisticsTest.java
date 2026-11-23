package com.ssafy.apseogage.financial.pattern.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link SampleStatistics} — 정수 평균·표본표준편차 (FR-NORM-003, FR-NORM-004).
 *
 * <p>기대값은 <b>구현을 호출해 얻은 것이 아니다.</b> 실수 연산으로 참 표본표준편차를
 * 따로 구해 반올림한 값이다. 구현을 그대로 불러 비교하면 자기 검증이 되어 산식이 틀려도
 * 통과한다.
 *
 * <pre>
 *   [100, 200, 300]                    참값 100.0000    → 100
 *   [1, 2]                             참값   0.7071    →   1
 *   [120000, 135000, 128000, 141000]   참값 9055.3851   → 9055
 *   [100000000000, 0]                  참값 70710678118.6548 → 70710678119
 *   [30, 31, 30, 29]                   참값   0.8165    →   1
 * </pre>
 */
class SampleStatisticsTest {

	@Test
	@DisplayName("Spec 골든 — 편차 없는 표본은 0 이다")
	void identicalValuesHaveNoDeviation() {
		SampleStatistics stats = SampleStatistics.of(100L, 100L, 100L);

		assertThat(stats.count()).isEqualTo(3);
		assertThat(stats.mean()).isEqualTo(100L);
		assertThat(stats.standardDeviation()).isZero();
	}

	@Test
	@DisplayName("Spec 골든 — [100, 200, 300] 의 표본표준편차는 100 이다")
	void specGoldenCase() {
		SampleStatistics stats = SampleStatistics.of(100L, 200L, 300L);

		assertThat(stats.mean()).isEqualTo(200L);
		assertThat(stats.standardDeviation())
				.as("표본표준편차(n-1 분모)다. 모표준편차(n 분모)면 81 이 나온다")
				.isEqualTo(100L);
	}

	@Test
	@DisplayName("표본이 하나면 편차는 0 이다 (Spec 핵심 설계 4)")
	void singleSampleHasZeroDeviation() {
		SampleStatistics stats = SampleStatistics.of(777L);

		assertThat(stats.count()).isEqualTo(1);
		assertThat(stats.mean()).isEqualTo(777L);
		assertThat(stats.standardDeviation()).isZero();
	}

	@Test
	@DisplayName("평균은 0 에서 먼 쪽으로 반올림한다 — 1.5 는 2 다")
	void meanRoundsHalfUp() {
		assertThat(SampleStatistics.of(1L, 2L).mean()).isEqualTo(2L);
		assertThat(SampleStatistics.of(1L, 1L, 2L).mean())
				.as("4/3 = 1.33 → 1")
				.isEqualTo(1L);
		assertThat(SampleStatistics.of(1L, 2L, 2L).mean())
				.as("5/3 = 1.67 → 2")
				.isEqualTo(2L);
	}

	@Test
	@DisplayName("금액이 매달 다른 공과금형 반복도 원 단위로 계산된다")
	void utilityLikeVaryingAmounts() {
		SampleStatistics stats = SampleStatistics.of(120_000L, 135_000L, 128_000L, 141_000L);

		assertThat(stats.mean()).isEqualTo(131_000L);
		assertThat(stats.standardDeviation())
				.as("참값 9055.3851 → 9055")
				.isEqualTo(9_055L);
	}

	@Test
	@DisplayName("편차 제곱합이 long 을 넘겨도 조용히 음수가 되지 않는다")
	void doesNotOverflowOnLargeAmounts() {
		// 편차 5e10 의 제곱이 2.5e21 이다. 두 건만 더해도 5e21 로
		// long 상한(약 9.2e18)의 500 배를 넘는다.
		SampleStatistics stats = SampleStatistics.of(100_000_000_000L, 0L);

		assertThat(stats.mean()).isEqualTo(50_000_000_000L);
		assertThat(stats.standardDeviation())
				.as("long 으로 누적하면 오버플로로 0 이나 음수가 된다. 참값 70710678118.6548 → 70710678119")
				.isEqualTo(70_710_678_119L);
	}

	@Test
	@DisplayName("발생 간격(일)에도 같은 산식을 쓴다")
	void worksForDayGaps() {
		SampleStatistics stats = SampleStatistics.of(30L, 31L, 30L, 29L);

		assertThat(stats.mean()).isEqualTo(30L);
		assertThat(stats.standardDeviation())
				.as("참값 0.8165 → 1")
				.isEqualTo(1L);
	}

	@Test
	@DisplayName("입력 순서가 결과를 바꾸지 않는다 (FR-NORM-004 재현성)")
	void orderDoesNotAffectResult() {
		SampleStatistics ascending = SampleStatistics.of(120_000L, 128_000L, 135_000L, 141_000L);
		SampleStatistics shuffled = SampleStatistics.of(135_000L, 120_000L, 141_000L, 128_000L);

		assertThat(shuffled.mean()).isEqualTo(ascending.mean());
		assertThat(shuffled.standardDeviation()).isEqualTo(ascending.standardDeviation());
	}

	@Test
	@DisplayName("같은 입력을 두 번 계산하면 원 단위까지 같다 (NFR-001)")
	void isDeterministicAcrossRuns() {
		long[] values = {2_500_000L, 2_500_000L, 2_480_000L, 2_520_000L, 2_500_000L};

		SampleStatistics first = SampleStatistics.of(values);
		SampleStatistics second = SampleStatistics.of(values);

		assertThat(second.mean()).isEqualTo(first.mean());
		assertThat(second.standardDeviation()).isEqualTo(first.standardDeviation());
	}

	@Test
	@DisplayName("목록 형태도 배열과 같은 값을 낸다")
	void listFormMatchesArrayForm() {
		SampleStatistics fromList = SampleStatistics.of(List.of(100L, 200L, 300L));

		assertThat(fromList.mean()).isEqualTo(200L);
		assertThat(fromList.standardDeviation()).isEqualTo(100L);
	}

	@Test
	@DisplayName("평균에 소수가 남아도 편차를 잃지 않는다 (리뷰 재현 · P2-5)")
	void keepsHalfUnitWhenMeanIsNotAnInteger() {
		// 간격 [7, 7, 7, 8] — 참 표본평균 7.25, 표본분산 0.25, 표본표준편차 0.5 → 반올림 1
		// 평균을 먼저 7 로 반올림하면 편차 제곱합이 1 이 되고 1/3 을 정수화해 0 이 된다.
		assertThat(SampleStatistics.of(7L, 7L, 7L, 8L).standardDeviation())
				.as("참값 0.5 → 1. 중간 반올림으로 0 이 되면 서로 다른 간격이 완전 일정으로 평가된다")
				.isEqualTo(1L);

		assertThat(SampleStatistics.of(10L, 10L, 10L, 11L).standardDeviation())
				.as("참값 0.5 → 1")
				.isEqualTo(1L);
	}

	@Test
	@DisplayName("표시용 평균은 정수로 반올림하되 편차는 정확한 평균에서 잰다")
	void meanIsRoundedButDeviationIsNot() {
		SampleStatistics stats = SampleStatistics.of(7L, 7L, 7L, 8L);

		assertThat(stats.mean())
				.as("average_amount 는 BIGINT 다. 7.25 → 7")
				.isEqualTo(7L);
		assertThat(stats.standardDeviation())
				.as("편차는 반올림한 7 이 아니라 참평균 7.25 기준이다")
				.isEqualTo(1L);
	}

	@Test
	@DisplayName("빈 표본은 평균을 정의할 수 없어 예외다 — 0 으로 넘기지 않는다")
	void rejectsEmptySample() {
		assertThatThrownBy(SampleStatistics::of)
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("표본이 비어 있다");

		assertThatThrownBy(() -> SampleStatistics.of(List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("합이 long 을 넘치면 예외로 터진다 — 조용히 감싸지 않는다")
	void throwsOnSumOverflow() {
		assertThatThrownBy(() -> SampleStatistics.of(Long.MAX_VALUE, Long.MAX_VALUE))
				.isInstanceOf(ArithmeticException.class);
	}
}
