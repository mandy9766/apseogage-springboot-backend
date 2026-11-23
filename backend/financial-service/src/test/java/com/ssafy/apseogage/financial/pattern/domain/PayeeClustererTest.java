package com.ssafy.apseogage.financial.pattern.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link PayeeClusterer} — 같은 날 여러 수취인 묶기 (FR-NORM-007).
 *
 * <p>입력은 {@link RecurringDetector} 의 실제 출력을 쓴다. 후처리 단계이므로 손으로
 * 만든 후보를 넣으면 ① 이 실제로 내는 값과 어긋난 채로 통과할 수 있다.
 *
 * <p>총액 기대값은 수취인별 평균의 합이다 — {@code 2,400,000 + 1,800,000 + 900,000
 * = 5,100,000}.
 */
class PayeeClustererTest {

	private static final LocalDate BASE_DATE = LocalDate.of(2026, 9, 9);

	private static final long BUSINESS_ID = 1L;
	private static final Long STORE_ID = 10L;

	@Nested
	@DisplayName("묶는 경우")
	class Clustered {

		@Test
		@DisplayName("매월 25일 세 사람에게 나가면 수취인 3명 묶음이 된다 (FR-NORM-007)")
		void clustersThreePayeesOnSameDay() {
			ClusteringResult result = PayeeClusterer.cluster(payrollCandidates());

			assertThat(result.clusters()).hasSize(1);
			PayeeCluster payroll = result.clusters().get(0);
			assertThat(payroll.payeeCount())
					.as("직원 수가 아니라 수취인 수다")
					.isEqualTo(3);
			assertThat(payroll.key().expectedDayOfMonth()).isEqualTo(25);
			assertThat(payroll.key().frequency()).isEqualTo(Frequency.MONTHLY);
			assertThat(payroll.totalAverageAmount())
					.as("수취인별 평균의 합이다 — 근거 거래 금액의 합이 아니다")
					.isEqualTo(5_100_000L);
		}

		@Test
		@DisplayName("묶음은 카테고리를 말하지 않는다 — 급여 판정은 2층의 몫이다")
		void clusterCarriesNoCategory() {
			PayeeCluster payroll = PayeeClusterer.cluster(payrollCandidates()).clusters().get(0);

			assertThat(PayeeCluster.class.getRecordComponents())
					.extracting(java.lang.reflect.RecordComponent::getName)
					.as("구조적 사실만 담는다. PAYROLL 이라는 단어가 이 타입에 없다")
					.containsExactly("key", "members", "payeeCount", "totalAverageAmount");
			assertThat(payroll.members()).hasSize(3);
		}

		@Test
		@DisplayName("구성 후보를 상대방 순서로 들고 있다 — 오탐이면 되돌릴 원본이다")
		void keepsMembersInKeyOrder() {
			PayeeCluster payroll = PayeeClusterer.cluster(payrollCandidates()).clusters().get(0);

			assertThat(payroll.members())
					.extracting(member -> member.key().group().merchantNameNormalized())
					.containsExactly("박○○", "이○○", "최○○");
			assertThat(payroll.members())
					.extracting(DetectedCandidate::averageAmount)
					.containsExactly(2_400_000L, 1_800_000L, 900_000L);
		}

		@Test
		@DisplayName("근거 거래는 구성 후보의 근거를 사람별로 이어붙인 것이다 (FR-NORM-005)")
		void evidenceIsUnionOfMembers() {
			PayeeCluster payroll = PayeeClusterer.cluster(payrollCandidates()).clusters().get(0);

			assertThat(payroll.evidenceEventIds())
					.hasSize(18)
					.startsWith(301L, 302L, 303L, 304L, 305L, 306L)
					.endsWith(501L, 502L, 503L, 504L, 505L, 506L);
		}

		@Test
		@DisplayName("금액이 크게 달라도 묶는다 — 점장과 알바는 둘 다 급여다")
		void doesNotRequireSimilarAmounts() {
			PayeeCluster payroll = PayeeClusterer.cluster(payrollCandidates()).clusters().get(0);

			assertThat(payroll.members())
					.extracting(DetectedCandidate::averageAmount)
					.as("2,400,000 과 900,000 은 2.7 배 차이다")
					.contains(2_400_000L, 900_000L);
		}

		@Test
		@DisplayName("임대료와 공과금이 같은 날이면 묶음이 된다 — 오탐이므로 사용자 확인이 필요하다")
		void clustersUnrelatedOutflowsOnSameDay() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.addAll(monthlyOn(5, 100L, "가나부동산", 2_500_000L));
			samples.addAll(monthlyOn(5, 200L, "한국전력", 180_000L));

			ClusteringResult result =
					PayeeClusterer.cluster(RecurringDetector.detect(samples, BASE_DATE));

			assertThat(result.clusters())
					.as("구조만으로는 급여와 구분되지 않는다. FR-NORM-007 의 "
							+ "'판단 불가 시 사용자 확인' 이 이 상황을 위한 문장이다")
					.hasSize(1);
			assertThat(result.clusters().get(0).payeeCount()).isEqualTo(2);
		}

		@Test
		@DisplayName("사업자 공용과 매장별은 서로 다른 묶음이다")
		void separatesClustersByStore() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.addAll(monthlyOn(25, 100L, "박○○", 2_400_000L, STORE_ID));
			samples.addAll(monthlyOn(25, 200L, "이○○", 1_800_000L, STORE_ID));
			samples.addAll(monthlyOn(25, 300L, "정○○", 2_000_000L, null));
			samples.addAll(monthlyOn(25, 400L, "한○○", 2_100_000L, null));

			ClusteringResult result =
					PayeeClusterer.cluster(RecurringDetector.detect(samples, BASE_DATE));

			assertThat(result.clusters()).hasSize(2);
			assertThat(result.clusters().get(0).key().storeId())
					.as("사업자 공용을 먼저 둔다")
					.isNull();
			assertThat(result.clusters().get(0).totalAverageAmount()).isEqualTo(4_100_000L);
			assertThat(result.clusters().get(1).key().storeId()).isEqualTo(STORE_ID);
			assertThat(result.clusters().get(1).totalAverageAmount()).isEqualTo(4_200_000L);
		}
	}

	@Nested
	@DisplayName("묶지 않는 경우")
	class NotClustered {

		@Test
		@DisplayName("수취인이 한 명이면 묶음이 아니다 — 임대료가 급여로 보이면 안 된다")
		void singlePayeeIsNotACluster() {
			List<DetectedCandidate> rent =
					RecurringDetector.detect(monthlyOn(5, 100L, "가나부동산", 2_500_000L), BASE_DATE);

			ClusteringResult result = PayeeClusterer.cluster(rent);

			assertThat(result.candidates()).hasSize(1);
			assertThat(result.clusters()).isEmpty();
		}

		@Test
		@DisplayName("하루라도 다르면 묶지 않는다 — 허용 오차를 두면 묶기가 비결정적이 된다")
		void doesNotToleratePaydayShift() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.addAll(monthlyOn(25, 100L, "박○○", 2_400_000L));
			samples.addAll(monthlyOn(26, 200L, "이○○", 1_800_000L));

			ClusteringResult result =
					PayeeClusterer.cluster(RecurringDetector.detect(samples, BASE_DATE));

			assertThat(result.clusters())
					.as("25·26·27 을 오차로 이으면 어디서 끊는지가 입력 순서에 달린다")
					.isEmpty();
			assertThat(result.candidates())
					.as("후보 자체는 그대로 남는다")
					.hasSize(2);
		}

		@Test
		@DisplayName("주 단위 반복은 묶지 않는다 — 요일 신호가 Periodicity 에 없다")
		void doesNotClusterWeekly() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.add(sample(1L, "마바식자재", 450_000L, LocalDate.of(2026, 8, 3), STORE_ID));
			samples.add(sample(2L, "마바식자재", 450_000L, LocalDate.of(2026, 8, 10), STORE_ID));
			samples.add(sample(3L, "마바식자재", 450_000L, LocalDate.of(2026, 8, 17), STORE_ID));
			samples.add(sample(4L, "사아청과", 300_000L, LocalDate.of(2026, 8, 3), STORE_ID));
			samples.add(sample(5L, "사아청과", 300_000L, LocalDate.of(2026, 8, 10), STORE_ID));
			samples.add(sample(6L, "사아청과", 300_000L, LocalDate.of(2026, 8, 17), STORE_ID));

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates)
					.as("둘 다 WEEKLY 로 탐지된다")
					.hasSize(2);
			assertThat(PayeeClusterer.cluster(candidates).clusters()).isEmpty();
		}

		@Test
		@DisplayName("후보가 없으면 묶음도 없다")
		void emptyInputYieldsEmptyResult() {
			ClusteringResult result = PayeeClusterer.cluster(List.of());

			assertThat(result.candidates()).isEmpty();
			assertThat(result.clusters()).isEmpty();
			assertThat(result.unclustered()).isEmpty();
		}

		@Test
		@DisplayName("수취인 2명 미만으로 묶음을 만들면 터진다")
		void rejectsUnderMinimumPayees() {
			List<DetectedCandidate> single =
					RecurringDetector.detect(monthlyOn(5, 100L, "가나부동산", 2_500_000L), BASE_DATE);
			PayeeClusterKey key = new PayeeClusterKey(BUSINESS_ID, STORE_ID, Frequency.MONTHLY, 5);

			assertThatThrownBy(() -> new PayeeCluster(key, single, 1, 2_500_000L))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("2명 미만");
		}
	}

	@Nested
	@DisplayName("원본 보존과 결정론")
	class NonDestructiveAndDeterministic {

		@Test
		@DisplayName("묶어도 상대방별 후보를 목록에서 빼지 않는다")
		void keepsAllCandidates() {
			List<DetectedCandidate> input = payrollCandidates();

			ClusteringResult result = PayeeClusterer.cluster(input);

			assertThat(result.candidates())
					.as("묶음이 오탐이면 되돌릴 원본이 있어야 한다")
					.isEqualTo(input);
		}

		@Test
		@DisplayName("묶이지 않은 후보를 따로 알려준다")
		void reportsUnclustered() {
			List<CashFlowSample> samples = new ArrayList<>(payrollSamples());
			samples.addAll(monthlyOn(5, 900L, "가나부동산", 2_500_000L));

			ClusteringResult result =
					PayeeClusterer.cluster(RecurringDetector.detect(samples, BASE_DATE));

			assertThat(result.candidates()).hasSize(4);
			assertThat(result.clusters()).hasSize(1);
			assertThat(result.unclustered())
					.extracting(candidate -> candidate.key().group().merchantNameNormalized())
					.containsExactly("가나부동산");
		}

		@Test
		@DisplayName("입력 순서를 섞어도 같은 묶음이 나온다 (FR-NORM-004)")
		void inputOrderDoesNotMatter() {
			List<DetectedCandidate> ascending = payrollCandidates();
			List<DetectedCandidate> shuffled = new ArrayList<>(ascending);
			Collections.reverse(shuffled);

			assertThat(PayeeClusterer.cluster(shuffled).clusters())
					.isEqualTo(PayeeClusterer.cluster(ascending).clusters());
		}

		@Test
		@DisplayName("같은 입력을 두 번 묶으면 결과가 같다")
		void repeatedCallsAreIdentical() {
			List<DetectedCandidate> input = payrollCandidates();

			assertThat(PayeeClusterer.cluster(input)).isEqualTo(PayeeClusterer.cluster(input));
		}
	}

	@Nested
	@DisplayName("리뷰 재현 (2026-09-09)")
	class ReviewRegression {

		@Test
		@DisplayName("P2 · 지급 기간이 겹치지 않는 수취인은 동시 지급 묶음이 아니다")
		void payeesFromDisjointPeriodsAreNotAGroup() {
			// 직원 A 는 1~4월, 직원 B 는 5~8월. 같은 날짜에 함께 지급한 적이 없다 — 직원 교체다.
			List<CashFlowSample> samples = new ArrayList<>();
			samples.addAll(monthlyOnDay(25, 601L, "박○○", 2_000_000L, 1, 4));
			samples.addAll(monthlyOnDay(25, 701L, "이○○", 2_000_000L, 5, 8));

			ClusteringResult result =
					PayeeClusterer.cluster(RecurringDetector.detect(samples, BASE_DATE));

			assertThat(result.clusters())
					.as("월 400만원이라는 묶음 근거가 없다. 실제 급여 지출은 매월 200만원이다")
					.isEmpty();
			assertThat(result.candidates())
					.as("상대방별 후보는 그대로 남는다")
					.hasSize(2);
		}

		@Test
		@DisplayName("기간이 겹치면 묶고, 겹치는 시점의 구성원만 센다")
		void countsOnlyPayeesPresentAtTheSameTime() {
			// A 는 1~8월, B 는 5~8월 (신규 입사). 5월부터 둘이 함께 나간다.
			List<CashFlowSample> samples = new ArrayList<>();
			samples.addAll(monthlyOnDay(25, 801L, "박○○", 2_000_000L, 1, 8));
			samples.addAll(monthlyOnDay(25, 901L, "이○○", 1_500_000L, 5, 8));

			ClusteringResult result =
					PayeeClusterer.cluster(RecurringDetector.detect(samples, BASE_DATE));

			assertThat(result.clusters()).hasSize(1);
			assertThat(result.clusters().get(0).payeeCount()).isEqualTo(2);
			assertThat(result.clusters().get(0).totalAverageAmount())
					.as("둘이 함께 나가는 시점의 합이다")
					.isEqualTo(3_500_000L);
		}
	}

	// ────────────────────────────────────────────────────────────
	// 픽스처

	/** 매월 25일 세 사람에게 나가는 급여형 지출. 금액은 사람마다 다르다. */
	private static List<CashFlowSample> payrollSamples() {
		List<CashFlowSample> samples = new ArrayList<>();
		samples.addAll(monthlyOn(25, 301L, "박○○", 2_400_000L));
		samples.addAll(monthlyOn(25, 401L, "이○○", 1_800_000L));
		samples.addAll(monthlyOn(25, 501L, "최○○", 900_000L));
		return samples;
	}

	private static List<DetectedCandidate> payrollCandidates() {
		return RecurringDetector.detect(payrollSamples(), BASE_DATE);
	}

	private static List<CashFlowSample> monthlyOn(
			int dayOfMonth, long firstId, String merchant, long amount) {
		return monthlyOn(dayOfMonth, firstId, merchant, amount, STORE_ID);
	}

	/** 2026년 3월부터 8월까지 매월 같은 날. 6 회면 MONTHLY 후보가 된다. */
	private static List<CashFlowSample> monthlyOn(
			int dayOfMonth, long firstId, String merchant, long amount, Long storeId) {
		List<CashFlowSample> samples = new ArrayList<>();
		long id = firstId;
		for (int month = 3; month <= 8; month++) {
			samples.add(sample(id++, merchant, amount, LocalDate.of(2026, month, dayOfMonth), storeId));
		}
		return samples;
	}

	/** 시작·종료 월을 지정한다. 기간이 겹치는지 보는 테스트에 쓴다. */
	private static List<CashFlowSample> monthlyOnDay(
			int dayOfMonth, long firstId, String merchant, long amount, int fromMonth, int toMonth) {
		List<CashFlowSample> samples = new ArrayList<>();
		long id = firstId;
		for (int month = fromMonth; month <= toMonth; month++) {
			samples.add(sample(id++, merchant, amount, LocalDate.of(2026, month, dayOfMonth), STORE_ID));
		}
		return samples;
	}

	private static CashFlowSample sample(
			long id, String merchant, long amount, LocalDate occurredOn, Long storeId) {
		return new CashFlowSample(
				id, BUSINESS_ID, storeId, Direction.OUT, amount, occurredOn,
				merchant, merchant + " 자동이체", true, true, false);
	}
}
