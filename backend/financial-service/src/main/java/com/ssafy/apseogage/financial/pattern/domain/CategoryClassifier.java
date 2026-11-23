package com.ssafy.apseogage.financial.pattern.domain;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 상대방·적요 규칙으로 분류를 판정한다 (AI-001, FR-NORM-005).
 *
 * <p>Spec 핵심 설계 2 의 <b>2 층</b>이다. 1 층이 만든 숫자에 의미를 얹는다.
 * 3 층(AI, {@code AI-007})은 이 작업 범위가 아니다.
 *
 * <h2>사용자 규칙을 먼저 해석한다</h2>
 * 사용자가 교정한 거래처는 그 결정이 <b>결론</b>이다. 내장 사전의 추정과 같은 점수표에
 * 넣으면 모호성 나눗셈에 걸려 임계값 아래로 떨어지고, 사용자가 고쳐놓은 거래처가 다시
 * 미분류로 제시된다 — FR-NORM-008·BR-004 의 <i>사용자 확정 &gt; Rule</i> 을 어긴다.
 *
 * <p>그래서 층을 나눈다.
 * <ol>
 *   <li>사용자 규칙이 하나라도 걸리면 <b>그 층 안에서만</b> 결론을 낸다
 *   <li>없으면 내장 사전 층에서 낸다
 * </ol>
 * 모호성 나눗셈은 <b>같은 층 안</b>에서만 적용한다. 사용자 규칙끼리 충돌하면 그때는
 * 미분류가 맞다 — 어느 쪽이 사용자의 뜻인지 코드가 알 수 없다.
 *
 * <h2>점수 모형</h2>
 * 요구사항에 산식이 없다. 재현성을 위해 여기서 고정한다.
 * <pre>
 *   사용자 규칙 일치        10000
 *   내장 · 상대방명 일치     9000
 *   내장 · 적요 일치         7500
 *   내장 · 양쪽 일치         9500
 *
 *   결론을 낸 층의 후보가 N 개면   점수 / N
 * </pre>
 * 임계값은 계약이 준 값이다 — {@link CategoryJudgement#AUTO_APPLY_THRESHOLD} 이상이면
 * 적용하고, {@link CategoryJudgement#UNCLASSIFIED_THRESHOLD} 미만이면 분류하지 않는다.
 * 그 사이는 적용하되 검토를 요청한다.
 *
 * <h2>모호하면 고르지 않는다</h2>
 * {@code 관리비} 는 임대료에도 공과금에도 쓰인다. 둘이 걸리면 점수를 2 로 나누므로
 * 9000 이 4500 이 되어 임계값 밑으로 떨어지고 {@link RecurringCategory#UNCLASSIFIED}
 * 가 된다. 걸렸던 분류는 {@code alternatives} 로 남아 화면의 선택지가 된다.
 *
 * <p>하나를 임의로 고르는 것보다 사용자에게 묻는 편이 FR-NORM-009 에 맞다. 임의 선택은
 * 틀렸을 때 사용자가 알아차릴 방법이 없다.
 *
 * <h2>{@code OTHER} 는 사용자만 고른다</h2>
 * 자동 추정의 판정 실패는 {@code UNCLASSIFIED} 다. {@code OTHER} 로 내리면 "분류했다" 는
 * 뜻이 되어 확인할 목록에서 빠진다 (FR-NORM-009).
 *
 * <p>다만 <b>사용자가 직접 고른 {@code OTHER} 는 다르다.</b> 그것은 결론이고, 사용자
 * 규칙으로 표현되어 이 판정을 통과한다. 내장 사전만 {@code OTHER} 를 쓸 수 없다
 * ({@link MerchantRule} 생성자가 막는다).
 */
public final class CategoryClassifier {

	private static final int USER_RULE_SCORE = 10_000;
	private static final int MERCHANT_MATCH_SCORE = 9_000;
	private static final int DESCRIPTION_MATCH_SCORE = 7_500;
	private static final int BOTH_MATCH_SCORE = 9_500;

	private CategoryClassifier() {
	}

	/**
	 * 상대방명과 적요로 분류를 판정한다.
	 *
	 * <p>방향은 보지 않는다. 탐지가 유출만 다루므로 상수이며, 상수를 조건에 넣으면
	 * 읽는 사람이 의미 있는 분기라고 오해한다.
	 *
	 * @param merchantNameNormalized 정규화된 상대방명
	 * @param descriptions           이 후보의 근거 거래 적요. 비어 있을 수 있다
	 * @param ruleSet                내장 사전 + 주입된 사용자 규칙
	 */
	public static CategoryJudgement classify(
			String merchantNameNormalized, List<String> descriptions, MerchantRuleSet ruleSet) {

		Objects.requireNonNull(merchantNameNormalized, "merchantNameNormalized");
		Objects.requireNonNull(descriptions, "descriptions");
		Objects.requireNonNull(ruleSet, "ruleSet");

		// EnumMap 은 enum 선언 순서로 순회한다. 동점일 때 승자가 흔들리지 않는다 (FR-NORM-004).
		Map<RecurringCategory, Integer> userScores = new EnumMap<>(RecurringCategory.class);
		Map<RecurringCategory, Integer> builtInScores = new EnumMap<>(RecurringCategory.class);
		Map<RecurringCategory, String> matchedKeywords = new EnumMap<>(RecurringCategory.class);

		for (MerchantRule rule : ruleSet.rules()) {
			boolean onMerchant = rule.matchesMerchant(merchantNameNormalized);
			boolean onDescription = descriptions.stream().anyMatch(rule::matchesDescription);
			if (!onMerchant && !onDescription) {
				continue;
			}
			int score = scoreOf(rule, onMerchant, onDescription);
			Map<RecurringCategory, Integer> tier =
					rule.origin() == MerchantRule.Origin.USER ? userScores : builtInScores;
			// 같은 분류에 여러 낱말이 걸리면 가장 강한 근거만 남긴다.
			if (score > tier.getOrDefault(rule.category(), 0)) {
				tier.put(rule.category(), score);
				matchedKeywords.put(rule.category(), rule.keyword());
			}
		}

		if (userScores.isEmpty() && builtInScores.isEmpty()) {
			return noMatch();
		}

		// 걸린 분류 전체. alternativeCategories 는 "규칙이 걸렸으나 채택하지 않은 분류" 다.
		Map<RecurringCategory, Integer> allMatched = new EnumMap<>(builtInScores);
		allMatched.putAll(userScores);

		boolean decidedByUser = !userScores.isEmpty();
		return decide(decidedByUser ? userScores : builtInScores, allMatched, matchedKeywords, decidedByUser);
	}

	/**
	 * 같은 날 여러 수취인 묶음을 급여 후보로 제시한다 (FR-NORM-007).
	 *
	 * <p>구조 신호만 쓴다 — 사람 이름({@code 박○○})에는 걸릴 낱말이 없어서 규칙이
	 * 소용없다. 그래서 <b>확정하지 않는다.</b> 신뢰도를 자동 적용 임계값 아래로 두고
	 * 검토를 요청한다. FR-NORM-007 의 <i>"직원 수를 확정하지 않고"</i>,
	 * <i>"판단 불가 시 사용자 확인을 요청한다"</i> 가 이 처리를 요구한다.
	 *
	 * <p>5 일에 나가는 임대료와 공과금도 "같은 날 2 명" 이다. 구조만으로는 급여와
	 * 구분되지 않으므로 사용자 확인이 유일한 근거가 된다.
	 */
	public static CategoryJudgement classifyPayeeCluster(PayeeCluster cluster) {
		Objects.requireNonNull(cluster, "cluster");

		return new CategoryJudgement(
				RecurringCategory.PAYROLL,
				ClassificationSource.MERCHANT_RULE,
				CategoryJudgement.UNCLASSIFIED_THRESHOLD,
				"상대방 " + cluster.payeeCount() + "인에게 매월 "
						+ cluster.key().expectedDayOfMonth() + "일 반복 이체",
				true,
				ReviewReason.PAYEE_COUNT_UNCERTAIN,
				// 날짜 구조만 보는 함수는 규칙 일치를 만들어낼 수 없다. alternativeCategories 는
				// "규칙이 걸렸으나 채택하지 않은 분류" 이므로 여기서는 비어 있다.
				List.of(),
				"급여성 반복 수취인 " + cluster.payeeCount() + "명으로 추정됩니다. 직원 수는 확정하지 않습니다.");
	}

	private static int scoreOf(MerchantRule rule, boolean onMerchant, boolean onDescription) {
		if (rule.origin() == MerchantRule.Origin.USER) {
			return USER_RULE_SCORE;
		}
		if (onMerchant && onDescription) {
			return BOTH_MATCH_SCORE;
		}
		return onMerchant ? MERCHANT_MATCH_SCORE : DESCRIPTION_MATCH_SCORE;
	}

	/**
	 * @param decidingTier 결론을 내는 층. 모호성 나눗셈은 이 안에서만 적용한다
	 * @param allMatched   양쪽 층에서 걸린 분류 전체. {@code alternativeCategories} 의 재료다
	 * @param decidedByUser 사용자 규칙이 결론을 냈는가. 근거 문장에 남긴다
	 */
	private static CategoryJudgement decide(
			Map<RecurringCategory, Integer> decidingTier,
			Map<RecurringCategory, Integer> allMatched,
			Map<RecurringCategory, String> matchedKeywords,
			boolean decidedByUser) {

		RecurringCategory best = null;
		int bestScore = 0;
		for (Map.Entry<RecurringCategory, Integer> entry : decidingTier.entrySet()) {
			if (entry.getValue() > bestScore) {
				best = entry.getKey();
				bestScore = entry.getValue();
			}
		}

		// 같은 층에서 여러 분류가 걸렸으면 그만큼 확신이 떨어진다.
		int confidence = bestScore / decidingTier.size();

		if (confidence < CategoryJudgement.UNCLASSIFIED_THRESHOLD) {
			return new CategoryJudgement(
					RecurringCategory.UNCLASSIFIED,
					ClassificationSource.MERCHANT_RULE,
					confidence,
					(decidedByUser ? "사용자 규칙 " : "규칙 ") + decidingTier.size()
							+ "개가 서로 다른 분류를 가리켜 확정하지 못함",
					true,
					ReviewReason.UNCLASSIFIED,
					new ArrayList<>(allMatched.keySet()),
					null);
		}

		List<RecurringCategory> alternatives = new ArrayList<>(allMatched.keySet());
		alternatives.remove(best);

		boolean needsReview = confidence < CategoryJudgement.AUTO_APPLY_THRESHOLD;
		return new CategoryJudgement(
				best,
				ClassificationSource.MERCHANT_RULE,
				confidence,
				decidedByUser
						? "사용자 규칙 '" + matchedKeywords.get(best) + "' 일치"
						: "상대방·적요에서 '" + matchedKeywords.get(best) + "' 일치",
				needsReview,
				needsReview ? ReviewReason.LOW_CONFIDENCE : null,
				alternatives,
				null);
	}

	/**
	 * 일치하는 규칙이 없다.
	 *
	 * <p>신뢰도가 <b>0</b> 이다. 어떤 분류에도 근거가 없으므로 0 이 아닌 값을 쓰면
	 * 그 숫자가 무엇의 신뢰도인지 설명할 수 없다 (BR-013 — 모든 숫자는 추적 가능해야 한다).
	 *
	 * <p>그래도 {@code source} 는 {@code MERCHANT_RULE} 이다. Rule 이 "일치 항목 없음" 을
	 * 판정한 것이며, 이 덕에 {@code category_source} 가 {@code NOT NULL} 로 성립한다.
	 */
	private static CategoryJudgement noMatch() {
		return new CategoryJudgement(
				RecurringCategory.UNCLASSIFIED,
				ClassificationSource.MERCHANT_RULE,
				0,
				"상대방·적요에 일치하는 규칙이 없음",
				true,
				ReviewReason.UNCLASSIFIED,
				List.of(),
				null);
	}
}
