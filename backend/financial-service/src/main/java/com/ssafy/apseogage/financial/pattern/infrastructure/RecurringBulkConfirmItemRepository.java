package com.ssafy.apseogage.financial.pattern.infrastructure;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecurringBulkConfirmItemRepository
		extends JpaRepository<RecurringBulkConfirmItemEntity, Long> {

	/**
	 * 일괄 확정 한 건의 후보별 결과.
	 *
	 * <p>{@code candidate_public_id} 오름차순으로 준다. 정렬 없는 조회는 순서를 보장하지
	 * 않고, 그러면 같은 재요청이 {@code failures} 를 다른 순서로 낸다.
	 */
	List<RecurringBulkConfirmItemEntity> findByRecurringBulkConfirmIdOrderByCandidatePublicIdAsc(
			long recurringBulkConfirmId);
}
