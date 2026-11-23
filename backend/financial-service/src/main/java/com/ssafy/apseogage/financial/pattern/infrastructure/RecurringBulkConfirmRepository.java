package com.ssafy.apseogage.financial.pattern.infrastructure;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecurringBulkConfirmRepository
		extends JpaRepository<RecurringBulkConfirmEntity, Long> {

	/**
	 * 이 키로 이미 접수된 일괄 확정.
	 *
	 * <p>매장까지 조건에 넣는다 — 키는 클라이언트가 만드는 UUID 라 다른 매장이 우연히
	 * 같은 값을 보낼 수 있고, 그때 남의 결과를 돌려주면 안 된다.
	 */
	Optional<RecurringBulkConfirmEntity> findByBusinessIdAndStoreIdAndIdempotencyKey(
			long businessId, long storeId, String idempotencyKey);
}
