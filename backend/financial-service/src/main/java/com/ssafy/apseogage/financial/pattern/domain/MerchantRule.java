package com.ssafy.apseogage.financial.pattern.domain;

import java.util.Objects;

/**
 * 키워드 하나를 카테고리에 잇는 규칙 (FR-NORM-005).
 *
 * <h2>내장 규칙과 사용자 규칙</h2>
 * <ul>
 *   <li>{@link Origin#BUILT_IN} — FR-NORM-005 의 여섯 항목을 잡는 엔진 지식이다.
 *       <b>코드가 정본</b>이다. 테이블이 없다
 *   <li>{@link Origin#USER} — {@code financial.classification_rule} 에서 온다.
 *       그 테이블은 {@code created_by_user_id NOT NULL} 이고 {@code rule_status} 로
 *       되돌리기를 표현한다 (FR-NORM-010, {@code TX-03}·{@code TX-04})
 * </ul>
 * 도메인은 규칙을 <b>주입받는다</b>. 테이블 읽기는 infrastructure 의 일이며, 그래야
 * 판정 로직을 DB 없이 검증할 수 있다.
 *
 * <h2>{@code target} 이 필요한 이유</h2>
 * {@code 상사}·{@code 유통} 처럼 넓은 낱말은 상대방명에 흔히 들어간다. {@code 가나상사}
 * 를 {@code SUPPLY} 로 단정하면 무관한 지출이 식자재가 된다. 그런 낱말은
 * {@link Target#DESCRIPTION} 으로 두어 적요에서만 보게 하고, 점수도 낮게 매긴다.
 *
 * <p>사용자 규칙의 {@code target} 은 {@code classification_rule.rule_type} 에서 온다.
 *
 * @param category 이 규칙이 가리키는 분류. {@link RecurringCategory#UNCLASSIFIED} 는 규칙이
 *                 될 수 없고, {@link RecurringCategory#OTHER} 는 <b>사용자 규칙만</b> 쓸 수 있다 —
 *                 자동 추정의 기타 폴백과 사용자의 명시적 선택은 다르다
 * @param keyword  찾을 낱말. 부분 일치로 본다
 * @param target   어디에서 찾는가
 * @param origin   누가 만든 규칙인가
 */
public record MerchantRule(
		RecurringCategory category,
		String keyword,
		Target target,
		Origin origin) {

	/** 규칙을 어디에 적용하는가. {@code classification_rule.rule_type} 과 대응한다. */
	public enum Target {

		/** 상대방 정규화명에서만 찾는다. */
		MERCHANT,

		/** 적요에서만 찾는다. 넓은 낱말에 쓴다. */
		DESCRIPTION,

		/** 양쪽에서 찾는다. */
		ANY
	}

	/** 규칙의 출처. 점수가 달라진다. */
	public enum Origin {

		/** 엔진 내장 사전. */
		BUILT_IN,

		/** 사용자가 만든 규칙. 내장 사전보다 강하다. */
		USER
	}

	public MerchantRule {
		Objects.requireNonNull(category, "category");
		Objects.requireNonNull(keyword, "keyword");
		Objects.requireNonNull(target, "target");
		Objects.requireNonNull(origin, "origin");
		if (category == RecurringCategory.UNCLASSIFIED) {
			throw new IllegalArgumentException(
					"UNCLASSIFIED 는 판정 실패이지 규칙의 결론이 아니다 (FR-NORM-009)");
		}
		if (category == RecurringCategory.OTHER && origin == Origin.BUILT_IN) {
			throw new IllegalArgumentException(
					"내장 사전은 OTHER 를 결론으로 쓸 수 없다. 자동 추정이 판정 실패를 기타로 숨기면 "
							+ "사용자가 확인할 목록에서 빠진다 (FR-NORM-009). "
							+ "사용자가 직접 고른 OTHER 는 Origin.USER 로 표현한다");
		}
		if (keyword.isBlank()) {
			throw new IllegalArgumentException("빈 낱말은 모든 문자열에 일치한다");
		}
	}

	/** 내장 규칙. 상대방명과 적요 양쪽에서 찾는다. */
	public static MerchantRule builtIn(RecurringCategory category, String keyword) {
		return new MerchantRule(category, keyword, Target.ANY, Origin.BUILT_IN);
	}

	/** 넓은 낱말용 내장 규칙. 적요에서만 찾는다. */
	public static MerchantRule builtInDescriptionOnly(RecurringCategory category, String keyword) {
		return new MerchantRule(category, keyword, Target.DESCRIPTION, Origin.BUILT_IN);
	}

	/** 사용자 규칙. {@code classification_rule} 한 행에 대응한다. */
	public static MerchantRule user(RecurringCategory category, String keyword, Target target) {
		return new MerchantRule(category, keyword, target, Origin.USER);
	}

	boolean matchesMerchant(String merchantNameNormalized) {
		return target != Target.DESCRIPTION && contains(merchantNameNormalized);
	}

	boolean matchesDescription(String description) {
		return target != Target.MERCHANT && contains(description);
	}

	private boolean contains(String text) {
		return text != null && text.contains(keyword);
	}
}
