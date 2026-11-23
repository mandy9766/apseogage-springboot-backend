package com.ssafy.apseogage.financial.pattern.infrastructure;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecurringPatternEventRepository
		extends JpaRepository<RecurringPatternEventEntity, Long> {

	/**
	 * 후보의 근거 거래 (FR-NORM-005).
	 *
	 * <p>{@code cash_flow_event_id} 오름차순으로 준다. 탐지가 넘긴 목록이 발생일
	 * 오름차순이고 ID 는 수집 순서로 증가하므로 대개 같은 순서가 되지만, 그것에
	 * 기대지 않고 <b>정렬을 명시</b>한다 — 정렬 없는 조회는 순서를 보장하지 않고
	 * 그러면 같은 후보의 근거 목록이 호출마다 달라 보인다 (FR-NORM-004).
	 */
	List<RecurringPatternEventEntity> findByRecurringPatternIdOrderByCashFlowEventIdAsc(
			long recurringPatternId);

	void deleteByRecurringPatternId(long recurringPatternId);
}
