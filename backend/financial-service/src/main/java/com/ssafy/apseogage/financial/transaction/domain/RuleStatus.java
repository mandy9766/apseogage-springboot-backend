package com.ssafy.apseogage.financial.transaction.domain;

/**
 * 분류 규칙의 상태 ({@code TX-03} · {@code TX-04}).
 *
 * <p>V1 주석이 정한 값은 {@code ACTIVE / REVERTED / ARCHIVED} 다. 되돌리기와 재적용은
 * {@code ACTIVE} 만 본다. 컬럼을 {@code valueOf} 로 읽으면 {@code ARCHIVED} 행에서 500 이 나므로
 * {@link #fromColumn} 으로 읽는다 (3차 코드 리뷰).
 */
public enum RuleStatus {

	ACTIVE,

	/**
	 * 되돌려진 규칙.
	 *
	 * <p>행을 지우지 않는다 — 감사 이력이 남아야 한다 ({@code FR-DATA-013}). 부분 유니크
	 * 인덱스가 {@code ACTIVE} 만 보므로, 되돌린 뒤 같은 거래처에 규칙을 다시 만들 수 있다.
	 */
	REVERTED,

	/** V1 이 정한 세 번째 상태. 적용도 되돌리기도 하지 않는다 — 목록에는 나온다. */
	ARCHIVED,

	/** 문서에 없는 값. 500 을 내지 않되, 어떤 판정에서도 {@code ACTIVE} 로 치지 않는다. */
	UNKNOWN;

	/** 컬럼 값을 읽는다. 아는 값은 그대로, 모르는 값은 {@link #UNKNOWN} 이다. */
	public static RuleStatus fromColumn(String raw) {
		for (RuleStatus status : values()) {
			if (status != UNKNOWN && status.name().equals(raw)) {
				return status;
			}
		}
		return UNKNOWN;
	}
}
