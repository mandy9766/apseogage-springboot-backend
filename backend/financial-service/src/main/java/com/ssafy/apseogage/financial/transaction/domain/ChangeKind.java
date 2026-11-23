package com.ssafy.apseogage.financial.transaction.domain;

/**
 * 거래 분류 변경의 종류 (Spec §핵심 설계 6).
 *
 * <p>복원에 쓸 기준과 감사에 쓸 이력은 <b>다른 것</b>이다. 한 행으로 겸하면 복원 기준을
 * 갱신할 때 감사가 사라진다. 그래서 사용자 결정에 해당하는 모든 변경을 한 행씩 남기고,
 * 그중 {@link #RULE_APPLY} 만 복원 기준이 된다.
 */
public enum ChangeKind {

	/** {@code THIS_ONLY} 로 한 건을 고쳤다. 규칙이 없다. */
	INDIVIDUAL_EDIT,

	/**
	 * 규칙이 이 거래의 <b>소유를 가져갔다</b> (최초 또는 재적용).
	 *
	 * <p>이 행의 {@code before_*} 가 되돌리기의 복원 기준이다. 소유를 가져올 때마다 새 행이
	 * 쌓이고 기존 행은 덮지 않는다 — 최초 적용 기록이 남는다.
	 */
	RULE_APPLY,

	/**
	 * 이미 소유한 상태에서 규칙의 값이 바뀌어 거래도 바뀌었다.
	 *
	 * <p>소유가 유지되므로 복원 기준을 만들지 않는다. 그래서 되돌리면 규칙이 처음 가져갔을
	 * 때의 값으로 돌아가고, 규칙의 이전 버전이 남지 않는다.
	 */
	RULE_VALUE_CHANGE,

	/** 되돌리기로 복원했다. {@code before_*} 는 <b>되돌리기 직전</b> 값이다. */
	REVERT;

	public boolean needsRule() {
		return this != INDIVIDUAL_EDIT;
	}
}
