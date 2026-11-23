package com.ssafy.apseogage.simulation.outbox.application;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.simulation.common.event.EventEnvelope;
import com.ssafy.apseogage.simulation.outbox.domain.OutboxEvent;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 도메인 변경과 <b>같은 트랜잭션</b>에서 이벤트를 적재한다 (NFR-020).
 *
 * <p>도메인 코드는 {@code KafkaTemplate} 을 직접 부르지 않고 이것을 부른다.
 * 그래야 업무 데이터가 롤백되면 이벤트도 같이 롤백된다 —
 * "일어나지 않은 일을 알리는" 상황이 원천적으로 불가능해진다.
 *
 * <p>{@link Propagation#MANDATORY} 를 쓴다. 호출자가 트랜잭션 없이 부르면 <b>예외로 막는다.</b>
 * 새 트랜잭션을 열어주면(REQUIRES_NEW) 도메인 변경과 분리돼 Outbox 의 의미가 사라지는데,
 * 그건 조용히 일어나서 알아채기 어렵다.
 */
@Service
public class OutboxAppender {

	private final OutboxEventRepository repository;
	private final ObjectMapper objectMapper;
	private final Clock clock;

	public OutboxAppender(OutboxEventRepository repository, ObjectMapper objectMapper, Clock clock) {
		this.repository = repository;
		this.objectMapper = objectMapper;
		this.clock = clock;
	}

	/**
	 * 이벤트를 발행 대기로 쌓는다.
	 *
	 * @param aggregateType 어떤 애그리거트가 바꿨는지 (예: {@code FINANCIAL_TWIN})
	 * @param aggregateId 그 애그리거트의 ID
	 * @param eventType 토픽명과 같다
	 * @param businessId Kafka Key 가 된다
	 * @param payload 직렬화 가능한 본문. storeId · twinVersion 등이 여기 들어간다
	 * @param occurredAt 도메인 사건 시각. 발행 시각이 아니다
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public UUID append(String aggregateType, String aggregateId, String eventType,
			long businessId, Object payload, Instant occurredAt) {

		// 직렬화 실패는 코드 버그다. Jackson 3 은 unchecked 예외를 던지므로 그대로 올린다 —
		// 잡아서 넘기면 이벤트가 조용히 유실된다.
		String json = objectMapper.writeValueAsString(payload);

		UUID eventId = UUID.randomUUID();
		// saveAndFlush 다 — save 만으로는 이벤트가 조용히 사라진다.
		//
		// OutboxEvent 의 @Id 는 할당식 UUID 라 save() 가 즉시 INSERT 하지 않고 영속성 컨텍스트에
		// 보류된다(IDENTITY 엔티티와 다르다). 같은 트랜잭션에서 뒤이어
		// @Modifying(clearAutomatically = true) 벌크 쿼리가 돌면 — SimulationJobWorker 의
		// SAVING 단계가 updateProgress · completeSuccess 로 정확히 그렇게 한다 — 컨텍스트가
		// 비워지면서 보류 중이던 INSERT 가 함께 버려진다. 결과는 저장됐는데 이벤트만 없는,
		// Outbox 패턴이 막으려던 바로 그 상태다 (docs/event-contract.md §3).
		//
		// 여기서 flush 하면 INSERT 가 트랜잭션 안에서 즉시 나가므로 이후 clear 에 영향받지 않고,
		// 롤백 시에는 결과와 함께 되돌아간다 — "같은 트랜잭션" 보장은 그대로다.
		repository.saveAndFlush(OutboxEvent.pending(
				eventId, aggregateType, aggregateId, eventType,
				EventEnvelope.CURRENT_SCHEMA_VERSION, businessId, json,
				occurredAt, clock.instant()));
		return eventId;
	}
}
