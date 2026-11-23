package com.ssafy.apseogage.notification.consumer.infrastructure;

import com.ssafy.apseogage.notification.consumer.domain.ProcessedEvent;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProcessedEventRepository
		extends JpaRepository<ProcessedEvent, ProcessedEvent.Key> {

	/**
	 * 멱등성 기록을 <b>원자적으로</b> 삽입한다. 이미 있으면 아무것도 하지 않는다.
	 *
	 * <p>{@code save()} 를 쓰지 않는 이유가 두 가지다.
	 * <ol>
	 *   <li>ID 를 우리가 지정하므로 Spring Data 가 이 엔티티를 "이미 있는 것"으로 보고
	 *       {@code merge()} 를 부른다. 그러면 중복이 예외가 아니라 조용한 UPDATE 가 된다
	 *   <li>PK 충돌 예외를 잡아도, 그 시점에 Hibernate 세션이 오염되고 트랜잭션이
	 *       rollback-only 로 마킹된다. 호출자의 업무 처리가 커밋 시점에 통째로 실패한다
	 * </ol>
	 *
	 * <p>{@code ON CONFLICT DO NOTHING} 은 예외 없이 0행을 반환한다.
	 * 스키마를 명시하는 이유: {@code hibernate.default_schema} 는 네이티브 쿼리에 적용되지 않는다.
	 *
	 * @return 새로 삽입했으면 1, 이미 처리된 이벤트면 0
	 */
	@Modifying
	@Query(value = """
			INSERT INTO notification.processed_event
			    (event_id, processor, processor_version, event_type, processing_mode,
			     processed_at, created_at)
			VALUES (:eventId, :processor, :processorVersion, :eventType, :mode, :now, :now)
			ON CONFLICT (event_id, processor, processor_version) DO NOTHING
			""", nativeQuery = true)
	int insertIfAbsent(
			@Param("eventId") UUID eventId,
			@Param("processor") String processor,
			@Param("processorVersion") String processorVersion,
			@Param("eventType") String eventType,
			@Param("mode") String mode,
			@Param("now") Instant now);
}
