package com.ssafy.apseogage.financial.outbox.application;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.common.event.EventEnvelope;
import com.ssafy.apseogage.financial.outbox.domain.OutboxEvent;
import com.ssafy.apseogage.financial.outbox.infrastructure.OutboxEventRepository;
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
		repository.save(OutboxEvent.pending(
				eventId, aggregateType, aggregateId, eventType,
				EventEnvelope.CURRENT_SCHEMA_VERSION, businessId, json,
				occurredAt, clock.instant()));
		return eventId;
	}
}
