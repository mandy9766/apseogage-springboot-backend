package com.ssafy.apseogage.financial.pattern.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * {@code financial.recurring_pattern_event} 한 행 — 후보와 근거 거래의 연결
 * (FR-NORM-005).
 *
 * <h2>왜 후보와 함께 저장하는가</h2>
 * {@code recurring_pattern.occurrence_count} 는 이 테이블의 {@code COUNT(*)} 로 파생할
 * 수 있는데도 별도 컬럼으로 저장한다 (V2 ④). 그 이유가 <i>"이 신뢰도는 이 횟수로
 * 계산했다"</i> 를 한 행에 남기는 것이므로, 근거 행 없이 후보만 저장하면 그 문장이
 * 처음부터 거짓이 된다. 둘은 같은 트랜잭션에서 쓴다.
 *
 * <p>사용자가 "왜 이게 반복인가" 를 물으면 답은 이 거래 목록이다. 목록이 없으면
 * FR-NORM-005 가 요구한 근거 제시를 할 수 없다.
 */
@Entity
@Table(name = "recurring_pattern_event")
public class RecurringPatternEventEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "recurring_pattern_event_id", nullable = false)
	private Long recurringPatternEventId;

	@Column(name = "recurring_pattern_id", nullable = false)
	private long recurringPatternId;

	@Column(name = "cash_flow_event_id", nullable = false)
	private long cashFlowEventId;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected RecurringPatternEventEntity() {
		// JPA
	}

	public static RecurringPatternEventEntity link(long recurringPatternId, long cashFlowEventId,
			Instant now) {

		Objects.requireNonNull(now, "now");
		RecurringPatternEventEntity entity = new RecurringPatternEventEntity();
		entity.recurringPatternId = recurringPatternId;
		entity.cashFlowEventId = cashFlowEventId;
		entity.createdAt = now;
		return entity;
	}

	/**
	 * 후보 하나의 근거 거래를 전부 잇는다.
	 *
	 * <p>{@code evidenceEventIds} 는 발생일 오름차순이고
	 * {@link com.ssafy.apseogage.financial.pattern.domain.DetectedCandidate} 가 그 크기와
	 * {@code occurrenceCount} 가 같다는 것을 이미 보장한다. 여기서 다시 세지 않는다.
	 */
	public static List<RecurringPatternEventEntity> linkAll(long recurringPatternId,
			List<Long> evidenceEventIds, Instant now) {

		Objects.requireNonNull(evidenceEventIds, "evidenceEventIds");
		return evidenceEventIds.stream()
				.map(eventId -> link(recurringPatternId, eventId, now))
				.toList();
	}

	public Long getRecurringPatternEventId() {
		return recurringPatternEventId;
	}

	public long getRecurringPatternId() {
		return recurringPatternId;
	}

	public long getCashFlowEventId() {
		return cashFlowEventId;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
