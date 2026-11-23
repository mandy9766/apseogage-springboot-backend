package com.ssafy.apseogage.financial.transaction.presentation;

import com.ssafy.apseogage.financial.transaction.application.ClassificationRuleRevert;

/**
 * {@code TX-04} 응답.
 *
 * <p>{@code 204} 가 아닌 이유 — 규칙 적용 이후 개별로 고친 거래는 되돌리지 않으므로
 * ({@code BR-004}) 몇 건이 건너뛰어졌는지 알려야 한다. 알리지 못하면 사용자는 전부 되돌아간
 * 줄 안다.
 *
 * @param skippedCount <b>거래 단위</b>로 센다. 이력 행 수로 세면 한 거래에 적용이 둘 쌓였을 때
 *                     정상 복원인데도 건너뜀이 된다
 */
public record ClassificationRuleRevertResponse(
		String ruleId,
		int revertedCount,
		int skippedCount,
		boolean twinRebuildRequired) {

	public static ClassificationRuleRevertResponse from(ClassificationRuleRevert.Result r) {
		return new ClassificationRuleRevertResponse(
				r.ruleId(), r.revertedCount(), r.skippedCount(), r.twinRebuildRequired());
	}
}
