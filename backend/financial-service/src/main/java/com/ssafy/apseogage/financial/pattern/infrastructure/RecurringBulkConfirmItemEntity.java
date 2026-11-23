package com.ssafy.apseogage.financial.pattern.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;

/**
 * 일괄 확정에서 후보 하나가 어떻게 됐는가.
 *
 * <h2>왜 결과를 저장하는가</h2>
 * 같은 {@code Idempotency-Key} 로 다시 오면 <b>당시 결과</b>를 그대로 줘야 한다. 현재
 * 상태로 다시 판단하면 안 된다 — 이 호출로 {@code CONFIRMED} 가 된 후보와 이미
 * {@code CONFIRMED} 라 실패한 후보가 지금은 <b>둘 다 {@code CONFIRMED}</b> 라 구분되지
 * 않는다 (Spec §핵심 설계 6).
 *
 * <h2>왜 내부 PK 가 아니라 {@code public_id} 인가</h2>
 * 실패 사유 중 하나가 "그 후보가 없다" 다. 존재하지 않는 {@code candidateId} 는 가리킬
 * 내부 PK 가 없어 FK 를 걸 수 없고, 그 행을 남기지 못하면 재요청의 {@code failedCount}
 * 가 첫 응답과 달라진다. 응답의 {@code failures[].candidateId} 도 공개 식별자라 조립에
 * 조인이 필요 없다.
 */
@Entity
@Table(name = "recurring_bulk_confirm_item")
public class RecurringBulkConfirmItemEntity {

	/** {@code failure_reason} 컬럼 길이. */
	static final int REASON_MAX_LENGTH = 200;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "recurring_bulk_confirm_item_id", nullable = false)
	private Long recurringBulkConfirmItemId;

	@Column(name = "recurring_bulk_confirm_id", nullable = false)
	private long recurringBulkConfirmId;

	@Column(name = "candidate_public_id", nullable = false, length = 40)
	private String candidatePublicId;

	@Column(name = "succeeded", nullable = false)
	private boolean succeeded;

	@Column(name = "failure_reason", length = REASON_MAX_LENGTH)
	private String failureReason;

	protected RecurringBulkConfirmItemEntity() {
		// JPA
	}

	public static RecurringBulkConfirmItemEntity succeeded(long bulkConfirmId, String candidatePublicId) {
		return of(bulkConfirmId, candidatePublicId, true, null);
	}

	/** @param reason 사용자에게 그대로 보여줄 문구. 길면 자른다 — 사유 하나 때문에 저장이 실패하지 않게 */
	public static RecurringBulkConfirmItemEntity failed(
			long bulkConfirmId, String candidatePublicId, String reason) {

		Objects.requireNonNull(reason, "reason");
		String fitted = reason.length() <= REASON_MAX_LENGTH
				? reason
				: reason.substring(0, REASON_MAX_LENGTH - 1) + "…";
		return of(bulkConfirmId, candidatePublicId, false, fitted);
	}

	private static RecurringBulkConfirmItemEntity of(
			long bulkConfirmId, String candidatePublicId, boolean succeeded, String reason) {

		RecurringBulkConfirmItemEntity entity = new RecurringBulkConfirmItemEntity();
		entity.recurringBulkConfirmId = bulkConfirmId;
		entity.candidatePublicId = Objects.requireNonNull(candidatePublicId, "candidatePublicId");
		entity.succeeded = succeeded;
		entity.failureReason = reason;
		return entity;
	}

	public String getCandidatePublicId() {
		return candidatePublicId;
	}

	public boolean isSucceeded() {
		return succeeded;
	}

	public String getFailureReason() {
		return failureReason;
	}
}
