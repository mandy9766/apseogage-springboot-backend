package com.ssafy.apseogage.financial.pattern.application;

import com.ssafy.apseogage.financial.pattern.infrastructure.RecurringBulkConfirmItemEntity;
import java.util.List;
import java.util.Objects;

/**
 * {@code REC-03} 일괄 확정의 결과 ({@code rec.md} §2).
 *
 * <p>저장된 후보별 행에서 조립한다 — 첫 처리든 재요청이든 <b>같은 곳에서</b> 만든다.
 * 재요청 경로가 현재 상태를 다시 보면 첫 응답과 달라진다.
 *
 * @param confirmedCount 성공 건수. 계약의 이름이 {@code confirmedCount} 이며
 *                       {@code EXCLUDED} 일괄에도 같은 필드를 쓴다
 * @param failures       실패 목록. {@code candidatePublicId} 오름차순
 */
public record BulkConfirmResult(int confirmedCount, List<Failure> failures) {

	/** @param reason 사용자에게 그대로 보여줄 문구 */
	public record Failure(String candidateId, String reason) {
	}

	public BulkConfirmResult {
		Objects.requireNonNull(failures, "failures");
		failures = List.copyOf(failures);
	}

	public int failedCount() {
		return failures.size();
	}

	/** 저장된 후보별 행에서 조립한다. */
	public static BulkConfirmResult from(List<RecurringBulkConfirmItemEntity> items) {
		List<Failure> failures = items.stream()
				.filter(item -> !item.isSucceeded())
				.map(item -> new Failure(item.getCandidatePublicId(), item.getFailureReason()))
				.toList();
		return new BulkConfirmResult(items.size() - failures.size(), failures);
	}
}
