package com.ssafy.apseogage.financial.pattern.presentation;

import com.ssafy.apseogage.financial.pattern.domain.PatternStatus;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringPatternEntity;

/**
 * {@code REC-02} 응답 본문 ({@code rec.md} §2).
 *
 * @param category 확정 분류. 확정이 없으면 추정값이다 — 제외한 후보는 사용자가 분류를
 *                 고를 이유가 없지만 계약이 이 필드를 필수로 두므로
 *                 <i>"임대료로 추정했지만 사용자가 제외했다"</i> 를 남긴다 (Spec §예외 상황)
 * @param amount   확정 금액. 없으면 탐지 평균이다
 * @param twinRebuildRequired 현재 Twin 이 낡았다는 <b>상태 표시</b>. 즉시 재생성 지시가 아니다
 */
public record RecurringCandidateDecisionResponse(
		String candidateId,
		PatternStatus status,
		RecurringCategory category,
		long amount,
		String label,
		boolean twinRebuildRequired) {

	/**
	 * 확정이 일어났으면 Twin 은 낡았다.
	 *
	 * <p>항상 {@code true} 인 이유: {@code REC-02} 가 성공했다는 것은 사용자가 후보를
	 * 확정·수정·제외했다는 뜻이고, 그것은 Twin 이 계산에 쓰는 <b>입력이 바뀌었다</b>는
	 * 뜻이다. Twin 이 아직 없어도 사용자가 할 일은 같다 — {@code TWIN-01} 은 "생성·재생성"
	 * 이다. Twin 존재 여부를 조회해 {@code false} 를 내려도 화면의 다음 행동이 달라지지
	 * 않으므로 조회하지 않는다.
	 *
	 * <p>더 세밀한 신호가 필요해지면 {@code TWIN-01} 이 정한다 — 낡음 판정은 Twin 의 몫이다.
	 */
	private static final boolean TWIN_REBUILD_REQUIRED = true;

	public static RecurringCandidateDecisionResponse from(RecurringPatternEntity p) {
		RecurringCategory category = p.effectiveCategory() != null
				? p.effectiveCategory()
				: RecurringCategory.UNCLASSIFIED;

		return new RecurringCandidateDecisionResponse(
				p.getPublicId(),
				p.getPatternStatus(),
				category,
				p.effectiveAmount(),
				p.getLabel(),
				TWIN_REBUILD_REQUIRED);
	}
}
