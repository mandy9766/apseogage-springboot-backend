package com.ssafy.apseogage.financial.pattern.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link RecurringDetector} — 결정론 반복 탐지 (AI-001, FR-NORM-004).
 *
 * <p>기대값은 구현을 호출해 얻은 것이 아니다. 산식을 따로 계산해 얻은 값이다.
 * 예를 들어 임대료 6 회의 간격은 {@code [31, 30, 31, 30, 31]} 이고 중앙값 31,
 * 간격 표본표준편차 1, 일관성 {@code 10000 - 1 * 10000 / 31 = 9678},
 * 횟수요소 {@code 10000}, 신뢰도 {@code (7 x 9678 + 3 x 10000) / 10 = 9774} 다.
 */
class RecurringDetectorTest {

	/** 기준일. 고정값이다 — 오늘 날짜를 쓰면 어제 통과한 테스트가 오늘 깨진다. */
	private static final LocalDate BASE_DATE = LocalDate.of(2026, 9, 9);

	private static final long BUSINESS_ID = 1L;
	private static final Long STORE_ID = 10L;

	@Nested
	@DisplayName("주기 판정과 산출값")
	class Detection {

		@Test
		@DisplayName("매달 같은 날 같은 금액이 나가면 MONTHLY 후보가 된다 (FR-NORM-005)")
		void detectsMonthlyRent() {
			List<CashFlowSample> samples = monthlyOn5th("가나부동산", 2_500_000L, 3, 8);

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates).hasSize(1);
			DetectedCandidate rent = candidates.get(0);
			assertThat(rent.key().frequency()).isEqualTo(Frequency.MONTHLY);
			assertThat(rent.key().group().merchantNameNormalized()).isEqualTo("가나부동산");
			assertThat(rent.periodicity().medianGapDays()).isEqualTo(31);
			assertThat(rent.periodicity().expectedDayOfMonth()).isEqualTo(5);
			assertThat(rent.periodicity().consistencyBasisPoints()).isEqualTo(9_678);
			assertThat(rent.averageAmount()).isEqualTo(2_500_000L);
			assertThat(rent.amountVariance()).isZero();
			assertThat(rent.occurrenceCount()).isEqualTo(6);
			assertThat(rent.firstOccurredOn()).isEqualTo(LocalDate.of(2026, 3, 5));
			assertThat(rent.lastOccurredOn()).isEqualTo(LocalDate.of(2026, 8, 5));
			assertThat(rent.detectionConfidenceBasisPoints()).isEqualTo(9_774);
			assertThat(rent.detectionConfidence())
					.as("DECIMAL(5,4) 자리수로 노출한다")
					.isEqualByComparingTo(new BigDecimal("0.9774"));
		}

		@Test
		@DisplayName("기준일 다음 예상 발생일을 낸다 — 기준일 당일은 세지 않는다")
		void computesNextExpectedDate() {
			List<CashFlowSample> samples = monthlyOn5th("가나부동산", 2_500_000L, 3, 8);

			DetectedCandidate rent = RecurringDetector.detect(samples, BASE_DATE).get(0);

			assertThat(rent.nextExpectedOn())
					.as("기준일 2026-09-09 이므로 09-05 는 지났다")
					.isEqualTo(LocalDate.of(2026, 10, 5));
		}

		@Test
		@DisplayName("금액이 매주 다른 발주는 WEEKLY 후보가 되고 편차가 계산된다")
		void detectsWeeklySupplyWithVaryingAmounts() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.add(sample(1L, "마바식자재", 450_000L, LocalDate.of(2026, 8, 3)));
			samples.add(sample(2L, "마바식자재", 470_000L, LocalDate.of(2026, 8, 10)));
			samples.add(sample(3L, "마바식자재", 460_000L, LocalDate.of(2026, 8, 17)));
			samples.add(sample(4L, "마바식자재", 480_000L, LocalDate.of(2026, 8, 24)));

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates).hasSize(1);
			DetectedCandidate supply = candidates.get(0);
			assertThat(supply.key().frequency()).isEqualTo(Frequency.WEEKLY);
			assertThat(supply.periodicity().expectedDayOfMonth())
					.as("월 중 일자는 MONTHLY 에만 의미가 있다")
					.isNull();
			assertThat(supply.periodicity().consistencyBasisPoints())
					.as("간격이 모두 7 일이라 만점이다")
					.isEqualTo(10_000);
			assertThat(supply.averageAmount()).isEqualTo(465_000L);
			assertThat(supply.amountVariance())
					.as("참 표본표준편차 12909.944 → 12910")
					.isEqualTo(12_910L);
			assertThat(supply.detectionConfidenceBasisPoints()).isEqualTo(8_999);
			assertThat(supply.nextExpectedOn()).isEqualTo(LocalDate.of(2026, 9, 14));
		}

		@Test
		@DisplayName("한 번 밀린 월세도 MONTHLY 로 잡고 신뢰도만 낮춘다 — 중앙값을 쓰는 이유다")
		void oneLateOccurrenceDoesNotBreakMonthly() {
			// 5월을 건너뛴다. 간격은 [31, 61, 30, 31] 이고 평균은 38 이지만 중앙값은 31 이다.
			List<CashFlowSample> samples = new ArrayList<>();
			samples.add(sample(1L, "가나부동산", 2_500_000L, LocalDate.of(2026, 3, 5)));
			samples.add(sample(2L, "가나부동산", 2_500_000L, LocalDate.of(2026, 4, 5)));
			samples.add(sample(3L, "가나부동산", 2_500_000L, LocalDate.of(2026, 6, 5)));
			samples.add(sample(4L, "가나부동산", 2_500_000L, LocalDate.of(2026, 7, 5)));
			samples.add(sample(5L, "가나부동산", 2_500_000L, LocalDate.of(2026, 8, 5)));

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates).hasSize(1);
			assertThat(candidates.get(0).key().frequency())
					.as("평균 간격 38 일이면 어느 구간에도 안 들어가 후보가 사라진다")
					.isEqualTo(Frequency.MONTHLY);
			assertThat(candidates.get(0).periodicity().consistencyBasisPoints()).isEqualTo(5_162);
			assertThat(candidates.get(0).detectionConfidenceBasisPoints()).isEqualTo(6_113);
		}

		@Test
		@DisplayName("근거 거래는 발생일 오름차순이다 (FR-NORM-005)")
		void evidenceIsOrderedByOccurrence() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.add(sample(30L, "가나부동산", 2_500_000L, LocalDate.of(2026, 8, 5)));
			samples.add(sample(10L, "가나부동산", 2_500_000L, LocalDate.of(2026, 6, 5)));
			samples.add(sample(20L, "가나부동산", 2_500_000L, LocalDate.of(2026, 7, 5)));
			samples.add(sample(40L, "가나부동산", 2_500_000L, LocalDate.of(2026, 9, 5)));

			DetectedCandidate candidate = RecurringDetector.detect(samples, BASE_DATE).get(0);

			assertThat(candidate.evidenceEventIds()).containsExactly(10L, 20L, 30L, 40L);
		}
	}

	@Nested
	@DisplayName("후보로 만들지 않는 경우")
	class NotDetected {

		@Test
		@DisplayName("간격이 어느 구간에도 안 들어가면 억지로 분류하지 않는다")
		void rejectsGapOutsideAllBuckets() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.add(sample(1L, "사아상사", 100_000L, LocalDate.of(2026, 8, 1)));
			samples.add(sample(2L, "사아상사", 100_000L, LocalDate.of(2026, 8, 16)));
			samples.add(sample(3L, "사아상사", 100_000L, LocalDate.of(2026, 8, 31)));

			assertThat(RecurringDetector.detect(samples, BASE_DATE))
					.as("15 일 간격은 주 단위도 월 단위도 아니다")
					.isEmpty();
		}

		@Test
		@DisplayName("월 간격이라도 2 회면 후보가 아니다 — 간격 하나로는 일관성을 못 잰다")
		void rejectsTwoOccurrences() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.add(sample(1L, "가나부동산", 2_500_000L, LocalDate.of(2026, 7, 5)));
			samples.add(sample(2L, "가나부동산", 2_500_000L, LocalDate.of(2026, 8, 5)));

			assertThat(RecurringDetector.detect(samples, BASE_DATE)).isEmpty();
		}

		@Test
		@DisplayName("유입 반복은 후보로 만들지 않는다 (FR-REC-001, FR-REC-006)")
		void ignoresInflows() {
			List<CashFlowSample> samples = new ArrayList<>();
			for (int month = 3; month <= 8; month++) {
				samples.add(new CashFlowSample(
						month, BUSINESS_ID, STORE_ID, Direction.IN, 1_400_000L,
						LocalDate.of(2026, month, 5), "카드정산", "카드 정산 입금",
						true, true, false));
			}

			assertThat(RecurringDetector.detect(samples, BASE_DATE))
					.as("정산 입금을 반복 유입으로 잡으면 같은 돈을 두 번 센다")
					.isEmpty();
		}

		@Test
		@DisplayName("OBSERVED 가 아닌 흐름은 제외한다 — 예측에서 반복을 찾으면 순환이다")
		void ignoresNonObserved() {
			List<CashFlowSample> samples = monthlyOn5th("가나부동산", 2_500_000L, 3, 8).stream()
					.map(s -> withFlags(s, false, true, false))
					.toList();

			assertThat(RecurringDetector.detect(samples, BASE_DATE)).isEmpty();
		}

		@Test
		@DisplayName("현금 잔액에 영향 없는 거래는 제외한다 (BR-001 POS 매출)")
		void ignoresNonCashAffecting() {
			List<CashFlowSample> samples = monthlyOn5th("가나부동산", 2_500_000L, 3, 8).stream()
					.map(s -> withFlags(s, true, false, false))
					.toList();

			assertThat(RecurringDetector.detect(samples, BASE_DATE)).isEmpty();
		}

		@Test
		@DisplayName("사용자가 분석에서 제외한 거래는 평균에 섞지 않는다 (FR-DATA-013)")
		void ignoresExcluded() {
			List<CashFlowSample> samples = monthlyOn5th("가나부동산", 2_500_000L, 3, 8).stream()
					.map(s -> withFlags(s, true, true, true))
					.toList();

			assertThat(RecurringDetector.detect(samples, BASE_DATE)).isEmpty();
		}

		@Test
		@DisplayName("상대방명이 없으면 묶지 않는다 — 모르는 지출끼리 묶이면 가짜 반복이 된다")
		void ignoresUnknownMerchant() {
			List<CashFlowSample> samples = new ArrayList<>();
			for (int month = 3; month <= 8; month++) {
				samples.add(new CashFlowSample(
						month, BUSINESS_ID, STORE_ID, Direction.OUT, 2_500_000L,
						LocalDate.of(2026, month, 5), null, "출금",
						true, true, false));
			}

			assertThat(RecurringDetector.detect(samples, BASE_DATE)).isEmpty();
		}

		@Test
		@DisplayName("금액에 음수를 넣으면 만들 때 터진다 (FR-NORM-003)")
		void rejectsNegativeAmount() {
			assertThatThrownBy(() -> sample(1L, "가나부동산", -2_500_000L, LocalDate.of(2026, 8, 5)))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("금액은 절댓값이다");
		}
	}

	@Nested
	@DisplayName("결정론 (FR-NORM-004, NFR-001)")
	class Determinism {

		@Test
		@DisplayName("입력 순서를 섞어도 같은 후보·같은 값·같은 순서가 나온다")
		void inputOrderDoesNotMatter() {
			List<CashFlowSample> ascending = twoMerchants();
			List<CashFlowSample> shuffled = new ArrayList<>(ascending);
			Collections.reverse(shuffled);

			List<DetectedCandidate> fromAscending = RecurringDetector.detect(ascending, BASE_DATE);
			List<DetectedCandidate> fromShuffled = RecurringDetector.detect(shuffled, BASE_DATE);

			assertThat(fromShuffled).isEqualTo(fromAscending);
		}

		@Test
		@DisplayName("같은 입력을 두 번 호출하면 원 단위까지 같다")
		void repeatedCallsAreIdentical() {
			List<CashFlowSample> samples = twoMerchants();

			assertThat(RecurringDetector.detect(samples, BASE_DATE))
					.isEqualTo(RecurringDetector.detect(samples, BASE_DATE));
		}

		@Test
		@DisplayName("후보는 동일성 키 순서로 정렬된다")
		void candidatesAreSortedByKey() {
			List<DetectedCandidate> candidates = RecurringDetector.detect(twoMerchants(), BASE_DATE);

			assertThat(candidates).hasSize(2);
			assertThat(candidates.get(0).key().group().merchantNameNormalized()).isEqualTo("가나부동산");
			assertThat(candidates.get(1).key().group().merchantNameNormalized()).isEqualTo("마바식자재");
		}

		@Test
		@DisplayName("사업자 공용 고정비와 매장별 항목은 다른 묶음이다")
		void nullStoreIsADistinctGroup() {
			List<CashFlowSample> samples = new ArrayList<>();
			for (int month = 3; month <= 8; month++) {
				samples.add(new CashFlowSample(
						month, BUSINESS_ID, null, Direction.OUT, 800_000L,
						LocalDate.of(2026, month, 5), "가나부동산", "본사 임대료",
						true, true, false));
				samples.add(new CashFlowSample(
						100L + month, BUSINESS_ID, STORE_ID, Direction.OUT, 2_500_000L,
						LocalDate.of(2026, month, 5), "가나부동산", "매장 임대료",
						true, true, false));
			}

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates)
					.as("합치면 평균 1,650,000 원이라는 뜻 없는 값이 나온다")
					.hasSize(2);
			assertThat(candidates.get(0).key().group().storeId())
					.as("사업자 공용을 먼저 둔다")
					.isNull();
			assertThat(candidates.get(0).averageAmount()).isEqualTo(800_000L);
			assertThat(candidates.get(1).key().group().storeId()).isEqualTo(STORE_ID);
			assertThat(candidates.get(1).averageAmount()).isEqualTo(2_500_000L);
		}

		@Test
		@DisplayName("기준일만 바꾸면 다음 예상일만 달라진다 — 시계를 직접 읽지 않는다는 증거")
		void baseDateOnlyAffectsNextExpectedDate() {
			List<CashFlowSample> samples = monthlyOn5th("가나부동산", 2_500_000L, 3, 8);

			DetectedCandidate atSeptember = RecurringDetector.detect(samples, BASE_DATE).get(0);
			DetectedCandidate atDecember =
					RecurringDetector.detect(samples, LocalDate.of(2026, 12, 20)).get(0);

			assertThat(atDecember.nextExpectedOn()).isEqualTo(LocalDate.of(2027, 1, 5));
			assertThat(atSeptember.nextExpectedOn()).isEqualTo(LocalDate.of(2026, 10, 5));
			assertThat(atDecember.averageAmount()).isEqualTo(atSeptember.averageAmount());
			assertThat(atDecember.amountVariance()).isEqualTo(atSeptember.amountVariance());
			assertThat(atDecember.detectionConfidenceBasisPoints())
					.isEqualTo(atSeptember.detectionConfidenceBasisPoints());
		}
	}

	@Nested
	@DisplayName("리뷰 재현 — 거래처당 후보 하나 (2026-09-09 2차)")
	class ReviewRegression {

		/**
		 * 흐름 분리기를 폐기한 뒤의 기대값이다.
		 *
		 * <p>1 차 리뷰가 "같은 거래처의 주간·월간이 섞인다" 를 지적해 날짜 구조로 흐름을
		 * 나누는 분리기를 넣었으나, 2 차 리뷰에서 다섯 갈래로 깨졌다 — 같은 요일의 월세가
		 * 주간에 흡수되고, 주간 거래의 흩어진 일자가 가짜 월간을 만들고, 평일 매일 반복이
		 * 주간 다섯 개가 되고, 말일 반복이 사라지고, 앵커 실패 시 다른 앵커를 안 찾았다.
		 *
		 * <p>되돌리고 <b>금액이 섞였다는 사실을 알리는</b> 방향으로 바꿨다. 한 거래처의
		 * 흐름을 가르는 실제 신호는 날짜가 아니라 금액이며, 정확한 분리는 AI-001 의
		 * 인수조건을 넘는다.
		 */
		@Test
		@DisplayName("주간·월간이 섞인 거래처는 후보 하나이고 금액이 섞였다고 알린다")
		void mixedMerchantIsFlaggedInsteadOfSplit() {
			List<CashFlowSample> samples = mixedWeeklyAndMonthly();

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates).hasSize(1);
			DetectedCandidate mixed = candidates.get(0);
			assertThat(mixed.averageAmount())
					.as("13 x 100,000 + 3 x 1,000,000 = 4,300,000 을 16 으로 나눈 값이다. "
							+ "청소료도 월세도 아닌 값이며 1 차 리뷰가 지적한 바로 그 숫자다")
					.isEqualTo(268_750L);
			assertThat(mixed.amountsLookMixed())
					.as("변동계수가 임계값을 넘어 확정된 평균으로 제시하지 않는다")
					.isTrue();
			assertThat(mixed.amountVariationBasisPoints())
					.as("편차 362,802 / 평균 268,750 = 135% 이며 10000 에서 상한")
					.isEqualTo(10_000);
		}

		@Test
		@DisplayName("정상 반복은 금액이 섞였다고 하지 않는다")
		void cleanStreamsAreNotFlagged() {
			assertThat(RecurringDetector.detect(monthlyOn5th("가나부동산", 2_500_000L, 3, 8), BASE_DATE)
					.get(0).amountsLookMixed())
					.as("완전 정액 — 변동계수 0%")
					.isFalse();

			List<CashFlowSample> utility = new ArrayList<>();
			utility.add(sample(1L, "한국전력", 120_000L, LocalDate.of(2026, 5, 12)));
			utility.add(sample(2L, "한국전력", 135_000L, LocalDate.of(2026, 6, 12)));
			utility.add(sample(3L, "한국전력", 128_000L, LocalDate.of(2026, 7, 12)));
			utility.add(sample(4L, "한국전력", 141_000L, LocalDate.of(2026, 8, 12)));

			DetectedCandidate bill = RecurringDetector.detect(utility, BASE_DATE).get(0);
			assertThat(bill.amountVariationBasisPoints())
					.as("공과금형 변동은 6.9% 다 — 정상 반복이다")
					.isEqualTo(691);
			assertThat(bill.amountsLookMixed()).isFalse();
		}

		@Test
		@DisplayName("3차 재검토 · 금액이 커도 변동 비율이 0~10000 을 벗어나지 않는다")
		void amountVariationDoesNotOverflow() {
			// amountVariance * 10000 이 long 상한(약 9.2e18)을 넘으면 음수로 감싸이고
			// Math.min 이 그것을 복구하지 못해 amountsLookMixed() 가 false 가 된다.
			// 거짓 안전 판정이므로 결과를 0 으로 보정해 숨겨서도 안 된다.
			List<CashFlowSample> samples = new ArrayList<>();
			samples.add(sample(1L, "가나법인", 1_000_000_000_000_000L, LocalDate.of(2026, 5, 10)));
			samples.add(sample(2L, "가나법인", 1_000_000_000_000_000L, LocalDate.of(2026, 6, 10)));
			samples.add(sample(3L, "가나법인", 1_000_000_000_000_000L, LocalDate.of(2026, 7, 10)));
			samples.add(sample(4L, "가나법인", 4_000_000_000_000_000L, LocalDate.of(2026, 8, 10)));

			DetectedCandidate candidate = RecurringDetector.detect(samples, BASE_DATE).get(0);

			assertThat(candidate.averageAmount()).isEqualTo(1_750_000_000_000_000L);
			assertThat(candidate.amountVariance()).isEqualTo(1_500_000_000_000_000L);
			assertThat(candidate.amountVariationBasisPoints())
					.as("1.5e15 * 10000 / 1.75e15 = 8571. 곱셈이 먼저면 -1969 이 된다")
					.isEqualTo(8_571);
			assertThat(candidate.amountsLookMixed())
					.as("음수가 되면 임계값 비교가 false 로 뒤집힌다")
					.isTrue();
		}

		@Test
		@DisplayName("3차 재검토 · 같은 거래처에 월간 흐름이 둘이면 후보가 없다 (한계 관측)")
		void twoMonthlyStreamsToSameMerchantYieldNothing() {
			// 일회성 거래가 전혀 없어도 발생한다. 매월 5일 월세와 20일 보험료를 섞으면
			// 간격이 15·16 일로 번갈아 나와 중앙값이 어느 주기 구간에도 들지 않는다.
			List<CashFlowSample> samples = new ArrayList<>();
			for (int month = 3; month <= 8; month++) {
				samples.add(sample(month, "가나관리", 1_000_000L, LocalDate.of(2026, month, 5)));
				samples.add(sample(100L + month, "가나관리", 200_000L, LocalDate.of(2026, month, 20)));
			}

			assertThat(RecurringDetector.detect(samples, BASE_DATE))
					.as("키 충돌은 사라졌지만 탐지 범위가 줄었다. 검토 후보 하나로 전환되지도 않는다 "
							+ "— Spec 핵심 설계 4-1 의 한계다")
					.isEmpty();
		}

		@Test
		@DisplayName("거래처·주기당 후보가 하나라 동일성 키가 겹치지 않는다")
		void candidateKeysAreUnique() {
			// 분리기가 있을 때는 한 거래처에서 후보 2 개가 나와 같은 키를 공유했다.
			// 지금은 거래처별로 하나씩 나오므로 키가 겹치지 않는다.
			//
			// 입력을 서로 다른 거래처로 둔 이유는 후보가 실제로 만들어져야 이 단언이
			// 의미를 갖기 때문이다. 같은 거래처의 5일·20일 지출은 후보가 0 개여서
			// 키 유일성을 검사하지 못한다 — 그 한계는
			// twoMonthlyStreamsToSameMerchantYieldNothing 이 따로 관측한다.
			List<CashFlowSample> samples = new ArrayList<>();
			samples.addAll(monthlyOn5th("가나부동산", 2_500_000L, 3, 8));
			for (int month = 3; month <= 8; month++) {
				samples.add(sample(100L + month, "한국전력", 180_000L, LocalDate.of(2026, month, 20)));
			}

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates)
					.as("후보가 비어 있으면 이 단언은 0 == 0 으로 공허하게 통과한다. "
							+ "키 유일성을 실제로 검사하려면 후보가 있어야 한다")
					.isNotEmpty();
			assertThat(candidates.stream().map(DetectedCandidate::key).distinct().count())
					.as("키가 겹치면 재동기화에서 어느 후보를 갱신할지 알 수 없다 (Spec 핵심 설계 5)")
					.isEqualTo(candidates.size());
		}

		@Test
		@DisplayName("평일 매일 반복은 BUSINESS_DAY 하나다")
		void weekdayDailyIsOneBusinessDayCandidate() {
			List<CashFlowSample> samples = new ArrayList<>();
			long id = 1L;
			for (LocalDate date = LocalDate.of(2026, 1, 5);
					!date.isAfter(LocalDate.of(2026, 1, 30)); date = date.plusDays(1)) {
				if (date.getDayOfWeek() != DayOfWeek.SATURDAY
						&& date.getDayOfWeek() != DayOfWeek.SUNDAY) {
					samples.add(sample(id++, "마바식자재", 50_000L, date));
				}
			}

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates)
					.as("요일별로 나누면 주간 다섯 개가 된다")
					.hasSize(1);
			assertThat(candidates.get(0).key().frequency()).isEqualTo(Frequency.BUSINESS_DAY);
			assertThat(candidates.get(0).occurrenceCount()).isEqualTo(20);
		}

		@Test
		@DisplayName("말일 반복도 월간 후보가 된다 — 1/31 · 2/28 · 3/31")
		void monthEndRecurrenceIsMonthly() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.add(sample(1L, "가나부동산", 2_000_000L, LocalDate.of(2026, 1, 31)));
			samples.add(sample(2L, "가나부동산", 2_000_000L, LocalDate.of(2026, 2, 28)));
			samples.add(sample(3L, "가나부동산", 2_000_000L, LocalDate.of(2026, 3, 31)));

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates)
					.as("정확 일자 3 회를 요구하면 말일 반복이 사라진다. 간격 중앙값 30 일로 잡는다")
					.hasSize(1);
			assertThat(candidates.get(0).key().frequency()).isEqualTo(Frequency.MONTHLY);
		}

		@Test
		@DisplayName("지급일이 흔들려도 월간 후보가 된다 — 1/25 · 2/26 · 3/25")
		void shiftedPaydayIsMonthly() {
			List<CashFlowSample> samples = new ArrayList<>();
			samples.add(sample(1L, "가나부동산", 2_000_000L, LocalDate.of(2026, 1, 25)));
			samples.add(sample(2L, "가나부동산", 2_000_000L, LocalDate.of(2026, 2, 26)));
			samples.add(sample(3L, "가나부동산", 2_000_000L, LocalDate.of(2026, 3, 25)));

			List<DetectedCandidate> candidates = RecurringDetector.detect(samples, BASE_DATE);

			assertThat(candidates).hasSize(1);
			assertThat(candidates.get(0).key().frequency()).isEqualTo(Frequency.MONTHLY);
		}
	}

	// ────────────────────────────────────────────────────────────
	// 픽스처

	private static List<CashFlowSample> monthlyOn5th(
			String merchant, long amount, int fromMonth, int toMonth) {
		List<CashFlowSample> samples = new ArrayList<>();
		for (int month = fromMonth; month <= toMonth; month++) {
			samples.add(sample(month, merchant, amount, LocalDate.of(2026, month, 5)));
		}
		return samples;
	}

	/** 임대료(월) 와 식자재(주) 를 함께 담는다 — 묶음이 둘로 갈리는지 본다. */
	private static List<CashFlowSample> twoMerchants() {
		List<CashFlowSample> samples = new ArrayList<>(monthlyOn5th("가나부동산", 2_500_000L, 3, 8));
		samples.add(sample(101L, "마바식자재", 450_000L, LocalDate.of(2026, 8, 3)));
		samples.add(sample(102L, "마바식자재", 470_000L, LocalDate.of(2026, 8, 10)));
		samples.add(sample(103L, "마바식자재", 460_000L, LocalDate.of(2026, 8, 17)));
		samples.add(sample(104L, "마바식자재", 480_000L, LocalDate.of(2026, 8, 24)));
		return samples;
	}

	/** 매주 청소료 10 만원 13 건 + 매월 5 일 월세 100 만원 3 건. 평균이 섞인다. */
	private static List<CashFlowSample> mixedWeeklyAndMonthly() {
		List<CashFlowSample> samples = new ArrayList<>();
		long id = 1L;
		for (LocalDate date = LocalDate.of(2026, 1, 5);
				!date.isAfter(LocalDate.of(2026, 3, 30)); date = date.plusWeeks(1)) {
			samples.add(sample(id++, "가나관리", 100_000L, date));
		}
		for (int month = 1; month <= 3; month++) {
			samples.add(sample(100L + month, "가나관리", 1_000_000L, LocalDate.of(2026, month, 5)));
		}
		return samples;
	}

	private static CashFlowSample sample(long id, String merchant, long amount, LocalDate occurredOn) {
		return new CashFlowSample(
				id, BUSINESS_ID, STORE_ID, Direction.OUT, amount, occurredOn,
				merchant, merchant + " 자동이체", true, true, false);
	}

	private static CashFlowSample withFlags(
			CashFlowSample source, boolean observed, boolean affectsCashBalance, boolean excluded) {
		return new CashFlowSample(
				source.cashFlowEventId(), source.businessId(), source.storeId(), source.direction(),
				source.amount(), source.occurredOn(), source.merchantNameNormalized(),
				source.description(), observed, affectsCashBalance, excluded);
	}
}
