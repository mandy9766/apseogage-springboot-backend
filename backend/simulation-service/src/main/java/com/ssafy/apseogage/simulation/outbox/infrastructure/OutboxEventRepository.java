package com.ssafy.apseogage.simulation.outbox.infrastructure;

import com.ssafy.apseogage.simulation.outbox.domain.OutboxEvent;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Outbox 조회·저장.
 *
 * <p>Spring Data JPA 위에 한 겹을 더 두지 않는다 (가이드 §1-3 "쓰지 않는 패턴").
 */
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

	/**
	 * 발행 대기 중인 것을 오래된 순으로 가져온다.
	 *
	 * <p>{@code occurredAt} 순이다. 같은 사업자의 이벤트가 발생 순서대로 발행되어야
	 * Consumer 가 보는 순서도 맞는다.
	 *
	 * <p>한 번에 다 가져오지 않는다. 밀린 이벤트가 많을 때 메모리를 다 쓴다.
	 */
	List<OutboxEvent> findByStatusOrderByOccurredAtAsc(OutboxEvent.Status status, Limit limit);

	long countByStatus(OutboxEvent.Status status);
}
