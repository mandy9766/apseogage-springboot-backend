package com.ssafy.apseogage.financial.pattern.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 판정에 쓸 규칙 모음 (FR-NORM-005).
 *
 * <p>내장 사전은 여기 있고, 사용자 규칙은 {@link #withUserRules(List)} 로 <b>주입받는다</b>.
 * {@code financial.classification_rule} 을 읽는 것은 infrastructure 의 일이다 — 도메인이
 * DB 를 알면 판정 로직을 컨테이너 없이 검증할 수 없다.
 *
 * <h2>내장 사전이 코드에 있는 이유</h2>
 * {@code classification_rule} 은 {@code business_id} 와 {@code created_by_user_id} 가
 * 둘 다 {@code NOT NULL} 인 <b>사용자별</b> 저장소다. FR-NORM-005 의 여섯 항목을 잡는
 * 사전은 사업장마다 다르지 않고 엔진 버전에 묶이는 지식이므로 코드가 정본이다.
 *
 * <h2>넓은 낱말을 적요로 제한한 이유</h2>
 * {@code 상사}·{@code 유통}·{@code 물류} 는 상호에 흔히 들어간다. {@code 가나상사} 를
 * {@code SUPPLY} 로 단정하면 무관한 지출이 식자재가 된다. 적요에서만 보게 하면 점수가
 * 낮게 매겨져 검토 대상으로 남는다.
 */
public final class MerchantRuleSet {

	/**
	 * 내장 사전. FR-NORM-005 가 제시하도록 요구한 여섯 항목과 리스를 덮는다.
	 *
	 * <p>겹치는 낱말이 있다 — {@code 관리비} 는 임대료에도 공과금에도 쓰인다.
	 * 일부러 양쪽에 두었다. 여러 카테고리가 걸리면 {@link CategoryClassifier} 가 점수를
	 * 나눠 {@link RecurringCategory#UNCLASSIFIED} 로 떨어뜨리고 선택지로 남긴다.
	 * 하나를 임의로 고르는 것보다 사용자에게 묻는 편이 FR-NORM-009 에 맞다.
	 */
	private static final List<MerchantRule> BUILT_IN = List.of(
			MerchantRule.builtIn(RecurringCategory.RENT, "임대"),
			MerchantRule.builtIn(RecurringCategory.RENT, "월세"),
			MerchantRule.builtIn(RecurringCategory.RENT, "전세"),
			MerchantRule.builtIn(RecurringCategory.RENT, "부동산"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.RENT, "관리비"),

			MerchantRule.builtIn(RecurringCategory.PAYROLL, "급여"),
			MerchantRule.builtIn(RecurringCategory.PAYROLL, "임금"),
			MerchantRule.builtIn(RecurringCategory.PAYROLL, "월급"),
			MerchantRule.builtIn(RecurringCategory.PAYROLL, "주급"),
			MerchantRule.builtIn(RecurringCategory.PAYROLL, "상여"),
			MerchantRule.builtIn(RecurringCategory.PAYROLL, "인건비"),
			MerchantRule.builtIn(RecurringCategory.PAYROLL, "알바비"),

			MerchantRule.builtIn(RecurringCategory.LOAN, "대출"),
			MerchantRule.builtIn(RecurringCategory.LOAN, "원리금"),
			MerchantRule.builtIn(RecurringCategory.LOAN, "융자"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.LOAN, "상환"),

			MerchantRule.builtIn(RecurringCategory.LEASE, "리스"),
			MerchantRule.builtIn(RecurringCategory.LEASE, "렌탈"),
			MerchantRule.builtIn(RecurringCategory.LEASE, "렌트"),

			MerchantRule.builtIn(RecurringCategory.UTILITY, "전력"),
			MerchantRule.builtIn(RecurringCategory.UTILITY, "수도"),
			MerchantRule.builtIn(RecurringCategory.UTILITY, "가스"),
			MerchantRule.builtIn(RecurringCategory.UTILITY, "통신"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.UTILITY, "전기요금"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.UTILITY, "인터넷"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.UTILITY, "관리비"),

			MerchantRule.builtIn(RecurringCategory.SUBSCRIPTION, "구독"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.SUBSCRIPTION, "정기결제"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.SUBSCRIPTION, "멤버십"),

			MerchantRule.builtIn(RecurringCategory.SUPPLY, "식자재"),
			MerchantRule.builtIn(RecurringCategory.SUPPLY, "청과"),
			MerchantRule.builtIn(RecurringCategory.SUPPLY, "축산"),
			MerchantRule.builtIn(RecurringCategory.SUPPLY, "수산"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.SUPPLY, "발주"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.SUPPLY, "원재료"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.SUPPLY, "도매"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.SUPPLY, "유통"),
			MerchantRule.builtInDescriptionOnly(RecurringCategory.SUPPLY, "상사"));

	private final List<MerchantRule> rules;

	private MerchantRuleSet(List<MerchantRule> rules) {
		this.rules = List.copyOf(rules);
	}

	/** 내장 사전만. 사용자 규칙이 없는 사업장이다. */
	public static MerchantRuleSet builtInOnly() {
		return new MerchantRuleSet(BUILT_IN);
	}

	/**
	 * 내장 사전에 사용자 규칙을 얹는다.
	 *
	 * <p>사용자 규칙을 <b>앞에</b> 둔다. 점수가 같을 일은 없지만
	 * ({@link CategoryClassifier} 가 사용자 규칙에 더 높은 점수를 준다) 순회 순서가
	 * 결과에 남지 않도록 순서를 고정해 둔다.
	 *
	 * @param userRules {@code classification_rule} 의 {@code ACTIVE} 행에서 만든 규칙.
	 *                  {@code REVERTED}·{@code ARCHIVED} 는 넘기지 않는다 (FR-NORM-010)
	 */
	public static MerchantRuleSet withUserRules(List<MerchantRule> userRules) {
		Objects.requireNonNull(userRules, "userRules");
		List<MerchantRule> merged = new ArrayList<>(userRules);
		merged.addAll(BUILT_IN);
		return new MerchantRuleSet(merged);
	}

	/** 규칙 전체. 선언 순서를 유지한다. */
	List<MerchantRule> rules() {
		return rules;
	}
}
