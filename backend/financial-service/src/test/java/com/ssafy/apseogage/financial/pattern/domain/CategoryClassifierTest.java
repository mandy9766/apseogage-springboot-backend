package com.ssafy.apseogage.financial.pattern.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link CategoryClassifier} — Rule 카테고리 판정 (AI-001, FR-NORM-005).
 *
 * <p>점수 기대값은 모형에서 직접 계산한 것이다.
 * <pre>
 *   가나부동산 / "가나부동산 자동이체"  → '부동산' 이 양쪽 일치 → 9500, 분류 1개 → 9500
 *   김○○ / "10월 관리비"             → '관리비' 가 RENT·UTILITY 양쪽 → 7500 / 2 = 3750
 *   김○○ / "9월 발주대금"            → '발주' 가 적요만 → 7500, 분류 1개 → 7500
 *   가나상사 / "월 정기이체"           → '상사' 는 적요 전용이라 상호에 걸리지 않음 → 0
 * </pre>
 */
class CategoryClassifierTest {

	private static final MerchantRuleSet BUILT_IN = MerchantRuleSet.builtInOnly();

	@Nested
	@DisplayName("판정에 성공하는 경우")
	class Classified {

		@Test
		@DisplayName("상대방명과 적요가 함께 일치하면 검토 없이 적용한다")
		void appliesWhenBothMatch() {
			CategoryJudgement judgement =
					CategoryClassifier.classify("가나부동산", List.of("가나부동산 자동이체"), BUILT_IN);

			assertThat(judgement.category()).isEqualTo(RecurringCategory.RENT);
			assertThat(judgement.source()).isEqualTo(ClassificationSource.MERCHANT_RULE);
			assertThat(judgement.confidenceBasisPoints()).isEqualTo(9_500);
			assertThat(judgement.confidence()).isEqualByComparingTo(new BigDecimal("0.9500"));
			assertThat(judgement.needsReview())
					.as("0.85 이상은 자동 적용이다")
					.isFalse();
			assertThat(judgement.reviewReason()).isNull();
			assertThat(judgement.alternatives()).isEmpty();
			assertThat(judgement.reason()).contains("부동산");
		}

		@Test
		@DisplayName("적요만 일치하면 적용하되 검토를 요청한다 (0.60~0.85 구간)")
		void flagsReviewWhenOnlyDescriptionMatches() {
			CategoryJudgement judgement =
					CategoryClassifier.classify("김○○", List.of("9월 발주대금"), BUILT_IN);

			assertThat(judgement.category()).isEqualTo(RecurringCategory.SUPPLY);
			assertThat(judgement.confidenceBasisPoints()).isEqualTo(7_500);
			assertThat(judgement.needsReview()).isTrue();
			assertThat(judgement.reviewReason()).isEqualTo(ReviewReason.LOW_CONFIDENCE);
		}

		@Test
		@DisplayName("사용자 규칙은 내장 사전보다 강하다 — 사람 이름도 판정된다")
		void userRuleOutranksBuiltIn() {
			MerchantRuleSet withUserRule = MerchantRuleSet.withUserRules(List.of(
					MerchantRule.user(RecurringCategory.PAYROLL, "박○○", MerchantRule.Target.MERCHANT)));

			CategoryJudgement judgement =
					CategoryClassifier.classify("박○○", List.of("박○○ 자동이체"), withUserRule);

			assertThat(judgement.category())
					.as("사람 이름에는 걸릴 낱말이 없다. 사용자 규칙이 유일한 근거다")
					.isEqualTo(RecurringCategory.PAYROLL);
			assertThat(judgement.confidenceBasisPoints()).isEqualTo(10_000);
			assertThat(judgement.needsReview()).isFalse();
		}
	}

	@Nested
	@DisplayName("판정하지 못하는 경우 (FR-NORM-009)")
	class Unclassified {

		@Test
		@DisplayName("일치하는 규칙이 없으면 신뢰도 0 으로 미분류다")
		void noMatchYieldsZeroConfidence() {
			CategoryJudgement judgement =
					CategoryClassifier.classify("박○○", List.of("박○○ 자동이체"), BUILT_IN);

			assertThat(judgement.category()).isEqualTo(RecurringCategory.UNCLASSIFIED);
			assertThat(judgement.confidenceBasisPoints())
					.as("어떤 분류에도 근거가 없다. 0 이 아닌 값은 무엇의 신뢰도인지 설명할 수 없다")
					.isZero();
			assertThat(judgement.needsReview()).isTrue();
			assertThat(judgement.reviewReason()).isEqualTo(ReviewReason.UNCLASSIFIED);
			assertThat(judgement.alternatives()).isEmpty();
		}

		@Test
		@DisplayName("미분류여도 출처는 MERCHANT_RULE 이다 — Rule 이 일치 없음을 판정했다")
		void noMatchStillHasSource() {
			CategoryJudgement judgement =
					CategoryClassifier.classify("박○○", List.of(), BUILT_IN);

			assertThat(judgement.source())
					.as("이 덕에 category_source 를 NOT NULL 로 둘 수 있다")
					.isEqualTo(ClassificationSource.MERCHANT_RULE);
		}

		@Test
		@DisplayName("여러 분류가 걸리면 고르지 않고 선택지로 남긴다")
		void ambiguousMatchBecomesAlternatives() {
			CategoryJudgement judgement =
					CategoryClassifier.classify("김○○", List.of("10월 관리비"), BUILT_IN);

			assertThat(judgement.category())
					.as("'관리비' 는 임대료에도 공과금에도 쓰인다. 임의로 고르면 사용자가 알아차릴 방법이 없다")
					.isEqualTo(RecurringCategory.UNCLASSIFIED);
			assertThat(judgement.confidenceBasisPoints())
					.as("7500 을 걸린 분류 2 개로 나눈다")
					.isEqualTo(3_750);
			assertThat(judgement.alternatives())
					.containsExactly(RecurringCategory.RENT, RecurringCategory.UTILITY);
			assertThat(judgement.reviewReason()).isEqualTo(ReviewReason.UNCLASSIFIED);
		}

		@Test
		@DisplayName("넓은 낱말은 상호에 들어 있어도 걸리지 않는다")
		void broadKeywordDoesNotMatchMerchantName() {
			CategoryJudgement judgement =
					CategoryClassifier.classify("가나상사", List.of("월 정기이체"), BUILT_IN);

			assertThat(judgement.category())
					.as("'상사' 는 상호에 흔하다. 이것으로 식자재라고 단정하면 무관한 지출이 섞인다")
					.isEqualTo(RecurringCategory.UNCLASSIFIED);
			assertThat(judgement.confidenceBasisPoints()).isZero();
		}

		@Test
		@DisplayName("같은 낱말이 적요에 있으면 걸린다 — 제한은 상호에만 걸려 있다")
		void broadKeywordStillMatchesDescription() {
			CategoryJudgement judgement =
					CategoryClassifier.classify("가나컴퍼니", List.of("가나상사 발주대금"), BUILT_IN);

			assertThat(judgement.category()).isEqualTo(RecurringCategory.SUPPLY);
			assertThat(judgement.confidenceBasisPoints()).isEqualTo(7_500);
		}
	}

	@Nested
	@DisplayName("OTHER 는 판정 결과가 될 수 없다 (FR-NORM-009)")
	class OtherIsNotAVerdict {

		@Test
		@DisplayName("규칙의 결론으로 OTHER 를 쓸 수 없다")
		void ruleCannotConcludeOther() {
			assertThatThrownBy(() ->
					MerchantRule.builtIn(RecurringCategory.OTHER, "기타"))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("내장 사전은 OTHER");
		}

		@Test
		@DisplayName("규칙의 결론으로 UNCLASSIFIED 도 쓸 수 없다 — 판정 실패는 규칙이 아니다")
		void ruleCannotConcludeUnclassified() {
			assertThatThrownBy(() ->
					MerchantRule.builtIn(RecurringCategory.UNCLASSIFIED, "아무거나"))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("판정에 OTHER 를 담을 수 있다 — 사용자가 고른 결론이다")
		void judgementMayBeOtherWhenUserChoseIt() {
			CategoryJudgement judgement = new CategoryJudgement(
					RecurringCategory.OTHER, ClassificationSource.MERCHANT_RULE,
					10_000, "사용자 규칙 '가나업체' 일치", false, null, List.of(), null);

			assertThat(judgement.category()).isEqualTo(RecurringCategory.OTHER);
		}

		@Test
		@DisplayName("미분류를 검토 없이 두면 터진다 — 확인 목록에서 빠진다")
		void unclassifiedMustNeedReview() {
			assertThatThrownBy(() -> new CategoryJudgement(
					RecurringCategory.UNCLASSIFIED, ClassificationSource.MERCHANT_RULE,
					0, "근거", false, null, List.of(), null))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("FR-NORM-009");
		}

		@Test
		@DisplayName("내장 사전 전체가 OTHER·UNCLASSIFIED 를 가리키지 않는다")
		void builtInDictionaryNeverPointsToNonVerdicts() {
			assertThat(BUILT_IN.rules())
					.extracting(MerchantRule::category)
					.doesNotContain(RecurringCategory.OTHER, RecurringCategory.UNCLASSIFIED);
		}
	}

	@Nested
	@DisplayName("수취인 묶음 판정 (FR-NORM-007)")
	class PayeeClusterJudgement {

		@Test
		@DisplayName("급여로 제시하되 확정하지 않고 확인을 요청한다")
		void suggestsPayrollWithoutAsserting() {
			CategoryJudgement judgement = CategoryClassifier.classifyPayeeCluster(payrollCluster());

			assertThat(judgement.category()).isEqualTo(RecurringCategory.PAYROLL);
			assertThat(judgement.confidenceBasisPoints())
					.as("자동 적용 임계값 아래다 — 구조 신호만으로는 확정할 수 없다")
					.isLessThan(CategoryJudgement.AUTO_APPLY_THRESHOLD);
			assertThat(judgement.needsReview()).isTrue();
			assertThat(judgement.reviewReason()).isEqualTo(ReviewReason.PAYEE_COUNT_UNCERTAIN);
		}

		@Test
		@DisplayName("직원 수를 확정하지 않는다는 문구를 붙인다")
		void attachsNoteAboutEmployeeCount() {
			CategoryJudgement judgement = CategoryClassifier.classifyPayeeCluster(payrollCluster());

			assertThat(judgement.note())
					.contains("수취인 3명")
					.contains("직원 수는 확정하지 않습니다");
			assertThat(judgement.reason()).contains("3인").contains("25일");
		}
	}

	@Nested
	@DisplayName("결정론과 계약 검증")
	class DeterminismAndContract {

		@Test
		@DisplayName("같은 입력을 두 번 판정하면 결과가 같다 (FR-NORM-004)")
		void repeatedCallsAreIdentical() {
			assertThat(CategoryClassifier.classify("김○○", List.of("10월 관리비"), BUILT_IN))
					.isEqualTo(CategoryClassifier.classify("김○○", List.of("10월 관리비"), BUILT_IN));
		}

		@Test
		@DisplayName("적요 순서가 결과를 바꾸지 않는다")
		void descriptionOrderDoesNotMatter() {
			List<String> ascending = List.of("10월 관리비", "9월 관리비");
			List<String> reversed = List.of("9월 관리비", "10월 관리비");

			assertThat(CategoryClassifier.classify("김○○", reversed, BUILT_IN))
					.isEqualTo(CategoryClassifier.classify("김○○", ascending, BUILT_IN));
		}

		@Test
		@DisplayName("임계값은 계약이 준 0.85 · 0.60 이다")
		void thresholdsMatchTheContract() {
			assertThat(CategoryJudgement.AUTO_APPLY_THRESHOLD).isEqualTo(8_500);
			assertThat(CategoryJudgement.UNCLASSIFIED_THRESHOLD).isEqualTo(6_000);
		}

		@Test
		@DisplayName("검토가 필요하면 사유가 있어야 한다")
		void reviewRequiresReason() {
			assertThatThrownBy(() -> new CategoryJudgement(
					RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE,
					7_000, "근거", true, null, List.of(), null))
					.isInstanceOf(IllegalArgumentException.class);

			assertThatThrownBy(() -> new CategoryJudgement(
					RecurringCategory.RENT, ClassificationSource.MERCHANT_RULE,
					9_000, "근거", false, ReviewReason.LOW_CONFIDENCE, List.of(), null))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("빈 낱말은 규칙이 될 수 없다 — 모든 문자열에 일치한다")
		void rejectsBlankKeyword() {
			assertThatThrownBy(() -> MerchantRule.builtIn(RecurringCategory.RENT, "  "))
					.isInstanceOf(IllegalArgumentException.class);
		}
	}

	@Nested
	@DisplayName("리뷰 재현 (2026-09-09)")
	class ReviewRegression {

		@Test
		@DisplayName("P1 · 사용자 규칙은 충돌하는 내장 낱말을 이긴다 (FR-NORM-008, BR-004)")
		void explicitUserRuleBeatsConflictingBuiltInKeyword() {
			// 사용자가 가나부동산 → LEASE 로 교정했다. 내장 사전은 '부동산' 으로 RENT 를 가리킨다.
			MerchantRuleSet withUserRule = MerchantRuleSet.withUserRules(List.of(
					MerchantRule.user(RecurringCategory.LEASE, "가나부동산", MerchantRule.Target.MERCHANT)));

			CategoryJudgement judgement =
					CategoryClassifier.classify("가나부동산", List.of("가나부동산 자동이체"), withUserRule);

			assertThat(judgement.category())
					.as("두 분류를 한 점수표에 넣고 10000/2=5000 으로 나누면 임계값 아래로 떨어져 "
							+ "사용자가 교정한 거래처가 다시 미분류로 제시된다")
					.isEqualTo(RecurringCategory.LEASE);
			assertThat(judgement.confidenceBasisPoints()).isEqualTo(10_000);
			assertThat(judgement.needsReview()).isFalse();
			assertThat(judgement.alternatives())
					.as("내장 추정은 채택되지 않은 후보로 남는다")
					.containsExactly(RecurringCategory.RENT);
		}

		@Test
		@DisplayName("사용자 규칙끼리 충돌하면 그때는 미분류다 — 층 안에서만 모호성을 따진다")
		void conflictingUserRulesRemainAmbiguous() {
			MerchantRuleSet conflicting = MerchantRuleSet.withUserRules(List.of(
					MerchantRule.user(RecurringCategory.LEASE, "가나", MerchantRule.Target.MERCHANT),
					MerchantRule.user(RecurringCategory.SUPPLY, "부동산", MerchantRule.Target.MERCHANT)));

			CategoryJudgement judgement =
					CategoryClassifier.classify("가나부동산", List.of(), conflicting);

			assertThat(judgement.category()).isEqualTo(RecurringCategory.UNCLASSIFIED);
			assertThat(judgement.alternatives())
					.as("걸린 분류 전체다. 내장 사전의 '부동산'→RENT 도 실제로 걸렸으므로 "
							+ "채택되지 않은 후보로 함께 남는다")
					.containsExactly(
							RecurringCategory.RENT, RecurringCategory.LEASE, RecurringCategory.SUPPLY);
		}

		@Test
		@DisplayName("P2 · 사용자가 고른 OTHER 도 재사용 가능한 규칙으로 표현된다")
		void explicitUserChoiceOfOtherIsRepresentable() {
			MerchantRule rule =
					MerchantRule.user(RecurringCategory.OTHER, "가나업체", MerchantRule.Target.MERCHANT);

			CategoryJudgement judgement = CategoryClassifier.classify(
					"가나업체", List.of("가나업체 정기이체"), MerchantRuleSet.withUserRules(List.of(rule)));

			assertThat(judgement.category())
					.as("자동 추정의 OTHER 폴백 금지와 사용자의 명시적 선택은 다르다")
					.isEqualTo(RecurringCategory.OTHER);
			assertThat(judgement.needsReview()).isFalse();
		}

		@Test
		@DisplayName("내장 사전은 여전히 OTHER 를 결론으로 쓸 수 없다 (FR-NORM-009)")
		void builtInStillCannotConcludeOther() {
			assertThatThrownBy(() -> MerchantRule.builtIn(RecurringCategory.OTHER, "기타"))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("P2 · 수취인 묶기만으로 SUPPLY 규칙 일치를 만들어내지 않는다")
		void payeeGroupingDoesNotInventASupplyMatch() {
			CategoryJudgement judgement = CategoryClassifier.classifyPayeeCluster(payrollCluster());

			assertThat(judgement.alternatives())
					.as("alternativeCategories 는 실제로 규칙이 걸린 분류다. 날짜 구조만 보는 "
							+ "함수가 식자재 판정 근거를 만들 수는 없다")
					.isEmpty();
		}
	}

	// ────────────────────────────────────────────────────────────
	// 픽스처

	/** 매월 25일 세 사람에게 나가는 묶음. {@link PayeeClustererTest} 와 같은 모양이다. */
	private static PayeeCluster payrollCluster() {
		List<CashFlowSample> samples = new ArrayList<>();
		samples.addAll(monthlyOn25th(301L, "박○○", 2_400_000L));
		samples.addAll(monthlyOn25th(401L, "이○○", 1_800_000L));
		samples.addAll(monthlyOn25th(501L, "최○○", 900_000L));

		List<DetectedCandidate> candidates =
				RecurringDetector.detect(samples, LocalDate.of(2026, 9, 9));
		return PayeeClusterer.cluster(candidates).clusters().get(0);
	}

	private static List<CashFlowSample> monthlyOn25th(long firstId, String merchant, long amount) {
		List<CashFlowSample> samples = new ArrayList<>();
		long id = firstId;
		for (int month = 3; month <= 8; month++) {
			samples.add(new CashFlowSample(
					id++, 1L, 10L, Direction.OUT, amount, LocalDate.of(2026, month, 25),
					merchant, merchant + " 자동이체", true, true, false));
		}
		return samples;
	}
}
