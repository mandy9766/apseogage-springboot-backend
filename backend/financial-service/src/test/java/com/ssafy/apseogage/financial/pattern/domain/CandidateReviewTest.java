package com.ssafy.apseogage.financial.pattern.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 검토 사유 합성 검증 (FR-NORM-007, FR-NORM-009, FR-NORM-013).
 *
 * <p>확인하는 것:
 * <ul>
 *   <li>사유가 동시에 여러 개일 때 <b>하나만</b> 고르고, 그 순서가 고정돼 있다
 *   <li>금액 혼합이라는 1 층 사실이 최종 {@code needsReview} 까지 <b>도달한다</b> —
 *       3 차 리뷰가 {@code BE-012} 로 넘긴 항목이다
 *   <li>{@link ReviewReason} 에 값이 늘면 순위표에 넣는 것을 잊지 못한다
 * </ul>
 */
class CandidateReviewTest {

	@Nested
	@DisplayName("순위표")
	class Priority {

		@Test
		@DisplayName("모든 ReviewReason 이 순위표에 정확히 한 번씩 있다")
		void coversEveryReason() {
			List<ReviewReason> ranked = List.of(CandidateReview.priority());

			assertThat(ranked)
					.as("""
							enum 에 값을 더하고 순위표에 넣지 않으면 그 사유는 절대 선택되지 않는다. \
							needsReview 가 참인데 사유가 없는 후보가 되어 DB CHECK 에서 터진다.""")
					.containsExactlyInAnyOrder(ReviewReason.values())
					.doesNotHaveDuplicates();
		}

		@Test
		@DisplayName("답할 수 있는 질문이 구체적인 순서다")
		void ordersByHowAnswerableTheQuestionIs() {
			assertThat(CandidateReview.priority()).containsExactly(
					ReviewReason.EVIDENCE_CHANGED,
					ReviewReason.PAYEE_COUNT_UNCERTAIN,
					ReviewReason.MIXED_AMOUNTS,
					ReviewReason.UNCLASSIFIED,
					ReviewReason.LOW_CONFIDENCE);
		}
	}

	@Nested
	@DisplayName("가장 우선하는 사유 하나를 고른다")
	class Strongest {

		@Test
		@DisplayName("사유가 없으면 확인이 필요 없다")
		void noneMeansNotNeeded() {
			assertThat(CandidateReview.strongest()).isEqualTo(CandidateReview.NOT_NEEDED);
			assertThat(CandidateReview.strongest((ReviewReason) null))
					.isEqualTo(CandidateReview.NOT_NEEDED);
		}

		@Test
		@DisplayName("사유가 하나면 그것이다")
		void singleReasonWins() {
			for (ReviewReason reason : ReviewReason.values()) {
				assertThat(CandidateReview.strongest(reason))
						.isEqualTo(new CandidateReview(true, reason));
			}
		}

		@Test
		@DisplayName("수취인 수 불확실이 금액 혼합을 이긴다")
		void payeeCountBeatsMixedAmounts() {
			assertThat(CandidateReview.strongest(
					ReviewReason.MIXED_AMOUNTS, ReviewReason.PAYEE_COUNT_UNCERTAIN).reason())
					.isEqualTo(ReviewReason.PAYEE_COUNT_UNCERTAIN);
		}

		@Test
		@DisplayName("금액 혼합이 미분류를 이긴다")
		void mixedAmountsBeatsUnclassified() {
			assertThat(CandidateReview.strongest(
					ReviewReason.UNCLASSIFIED, ReviewReason.MIXED_AMOUNTS).reason())
					.isEqualTo(ReviewReason.MIXED_AMOUNTS);
		}

		@Test
		@DisplayName("미분류가 낮은 신뢰도를 이긴다")
		void unclassifiedBeatsLowConfidence() {
			assertThat(CandidateReview.strongest(
					ReviewReason.LOW_CONFIDENCE, ReviewReason.UNCLASSIFIED).reason())
					.isEqualTo(ReviewReason.UNCLASSIFIED);
		}

		@Test
		@DisplayName("모든 사유가 해당하면 근거 변경 재검토가 우선한다")
		void picksOneWhenEverythingApplies() {
			assertThat(CandidateReview.strongest(ReviewReason.values()))
					.isEqualTo(new CandidateReview(true, ReviewReason.EVIDENCE_CHANGED));
		}

		@Test
		@DisplayName("인자 순서를 바꿔도 결과가 같다")
		void independentOfArgumentOrder() {
			assertThat(CandidateReview.strongest(
					ReviewReason.PAYEE_COUNT_UNCERTAIN, ReviewReason.LOW_CONFIDENCE))
					.isEqualTo(CandidateReview.strongest(
							ReviewReason.LOW_CONFIDENCE, ReviewReason.PAYEE_COUNT_UNCERTAIN));
		}
	}

	@Nested
	@DisplayName("탐지 사실과 분류 판정을 합친다")
	class Composition {

		@Test
		@DisplayName("분류는 멀쩡한데 금액이 섞였으면 확인 대상이 된다")
		void mixedAmountsAloneTriggersReview() {
			CandidateReview review = CandidateReview.of(candidate(100_000L, 60_000L), settled());

			assertThat(review.needsReview())
					.as("""
							amountsLookMixed() 를 최종 needsReview 로 합성하지 않으면 \
							1 층이 발견한 사실이 화면까지 오지 못한다 (3 차 리뷰 이관 항목).""")
					.isTrue();
			assertThat(review.reason()).isEqualTo(ReviewReason.MIXED_AMOUNTS);
		}

		@Test
		@DisplayName("금액이 섞이지 않고 분류도 확실하면 확인이 필요 없다")
		void cleanCandidateNeedsNoReview() {
			CandidateReview review = CandidateReview.of(candidate(100_000L, 1_000L), settled());

			assertThat(review).isEqualTo(CandidateReview.NOT_NEEDED);
			assertThat(review.reasonIfAny()).isEmpty();
		}

		@Test
		@DisplayName("금액 혼합이 낮은 신뢰도를 이긴다")
		void mixedAmountsOutranksLowConfidence() {
			CandidateReview review = CandidateReview.of(
					candidate(100_000L, 60_000L),
					judgement(RecurringCategory.RENT, 7_000, ReviewReason.LOW_CONFIDENCE));

			assertThat(review.reason()).isEqualTo(ReviewReason.MIXED_AMOUNTS);
		}

		@Test
		@DisplayName("수취인 수 불확실은 금액이 섞여도 그대로 남는다")
		void payeeCountSurvivesMixedAmounts() {
			CandidateReview review = CandidateReview.of(
					candidate(100_000L, 60_000L),
					judgement(RecurringCategory.PAYROLL, 9_000,
							ReviewReason.PAYEE_COUNT_UNCERTAIN));

			assertThat(review.reason()).isEqualTo(ReviewReason.PAYEE_COUNT_UNCERTAIN);
		}

		@Test
		@DisplayName("미분류는 금액이 멀쩡해도 확인 대상이다")
		void unclassifiedStaysUnclassified() {
			CandidateReview review = CandidateReview.of(
					candidate(100_000L, 1_000L),
					judgement(RecurringCategory.UNCLASSIFIED, 0, ReviewReason.UNCLASSIFIED));

			assertThat(review.reason()).isEqualTo(ReviewReason.UNCLASSIFIED);
		}
	}

	@Nested
	@DisplayName("사유와 필요 여부는 짝이다")
	class Invariant {

		@Test
		@DisplayName("확인이 필요한데 사유가 없으면 거부한다")
		void rejectsReviewWithoutReason() {
			assertThatThrownBy(() -> new CandidateReview(true, null))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("확인이 필요 없는데 사유가 있으면 거부한다")
		void rejectsReasonWithoutReview() {
			assertThatThrownBy(() -> new CandidateReview(false, ReviewReason.LOW_CONFIDENCE))
					.isInstanceOf(IllegalArgumentException.class);
		}
	}

	// ────────────────────────────────────────────────────────────

	/** 평균 대비 편차로 {@code amountsLookMixed()} 를 조절하는 후보. */
	private static DetectedCandidate candidate(long averageAmount, long amountVariance) {
		return new DetectedCandidate(
				new CandidateKey(
						new MerchantGroup(77L, 42L, Direction.OUT, "가나부동산"),
						Frequency.MONTHLY),
				new Periodicity(Frequency.MONTHLY, 30, 5, 9_500),
				averageAmount,
				amountVariance,
				3,
				LocalDate.of(2026, 6, 5),
				LocalDate.of(2026, 8, 5),
				LocalDate.of(2026, 9, 5),
				9_200,
				List.of(901L, 902L, 903L));
	}

	/** 확인이 필요 없는 판정. */
	private static CategoryJudgement settled() {
		return new CategoryJudgement(RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE,
				9_400, "상대방명이 임대료 규칙과 일치한다", false, null, List.of(), null);
	}

	private static CategoryJudgement judgement(RecurringCategory category,
			int confidenceBasisPoints, ReviewReason reviewReason) {

		return new CategoryJudgement(category, ClassificationSource.MERCHANT_RULE,
				confidenceBasisPoints, "판정 근거", true, reviewReason, List.of(), null);
	}
}
