package com.ssafy.apseogage.financial.pattern.presentation;

import com.ssafy.apseogage.financial.pattern.application.BulkConfirmResult;
import java.util.List;

/**
 * {@code REC-03} 응답 본문 ({@code rec.md} §2).
 *
 * <p>부분 실패도 {@code 200} 이다. 실패는 예외가 아니라 {@code failures} 항목이며,
 * 성공한 확정은 그대로 남는다.
 *
 * @param twinRebuildRequired 현재 Twin 이 낡았다는 <b>상태 표시</b>. 즉시 재생성 지시가 아니다
 */
public record RecurringCandidateBulkConfirmResponse(
		int confirmedCount,
		int failedCount,
		List<Failure> failures,
		boolean twinRebuildRequired) {

	public record Failure(String candidateId, String reason) {
	}

	/**
	 * 확정이 일어났으면 Twin 은 낡았다 — {@code REC-02} 와 같은 판단이다.
	 *
	 * <p>전부 실패한 경우에도 {@code true} 다. 그 후보들은 <b>이미</b> 확정돼 있고 그
	 * 확정이 아직 Twin 에 반영되지 않았을 수 있다. {@code false} 로 내리면 사용자가
	 * 재생성이 필요 없다고 읽는다 — 낡음 판정은 Twin 의 몫이고 여기서 단정하지 않는다.
	 */
	private static final boolean TWIN_REBUILD_REQUIRED = true;

	public static RecurringCandidateBulkConfirmResponse from(BulkConfirmResult result) {
		return new RecurringCandidateBulkConfirmResponse(
				result.confirmedCount(),
				result.failedCount(),
				result.failures().stream()
						.map(f -> new Failure(f.candidateId(), f.reason()))
						.toList(),
				TWIN_REBUILD_REQUIRED);
	}
}
