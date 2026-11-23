package com.ssafy.apseogage.simulation.outbox.application;

import tools.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.simulation.common.event.EventEnvelope;
import com.ssafy.apseogage.simulation.outbox.domain.OutboxEvent;
import com.ssafy.apseogage.simulation.outbox.infrastructure.OutboxEventRepository;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 쌓인 Outbox 를 Kafka 로 내보낸다 (NFR-020).
 *
 * <p>{@link OutboxAppender} 와 <b>다른 트랜잭션</b>에서 돈다. 그게 Outbox 패턴의 요점이다 —
 * 업무 트랜잭션은 DB 만 건드리고 빠르게 끝나고, 발행 실패가 업무를 롤백시키지 않는다.
 *
 * <p><b>at-least-once.</b> 발행 성공 후 상태 갱신 전에 죽으면 다시 발행된다.
 * 중복은 Consumer 의 {@code processed_event} 가 걸러낸다.
 * 여기서 exactly-once 를 만들려 하지 않는다 — 분산 트랜잭션이 필요해지고 그만한 가치가 없다.
 */
@Service
public class OutboxPublisher {

	private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

	/**
	 * 재시도 상한. 넘으면 {@code FAILED} 로 내리고 더 시도하지 않는다.
	 * 무한 재시도는 깨진 이벤트 하나가 뒤의 정상 이벤트를 영원히 막는다.
	 */
	static final int MAX_RETRIES = 5;

	/** 한 번에 처리할 최대 건수. 밀렸을 때 메모리를 다 쓰지 않게 한다. */
	static final int BATCH_SIZE = 100;

	private final OutboxEventRepository repository;
	private final EventSender sender;
	private final ObjectMapper objectMapper;
	private final Clock clock;

	public OutboxPublisher(OutboxEventRepository repository, EventSender sender,
			ObjectMapper objectMapper, Clock clock) {
		this.repository = repository;
		this.sender = sender;
		this.objectMapper = objectMapper;
		this.clock = clock;
	}

	/**
	 * 대기 중인 이벤트를 발행한다.
	 *
	 * @return 발행에 성공한 건수
	 */
	@Transactional
	public int publishPending() {
		List<OutboxEvent> pending = repository.findByStatusOrderByOccurredAtAsc(
				OutboxEvent.Status.PENDING, Limit.of(BATCH_SIZE));

		int sent = 0;
		for (OutboxEvent e : pending) {
			try {
				EventEnvelope envelope = new EventEnvelope(
						e.getEventId(),
						e.getEventType(),
						e.getSchemaVersion(),
						e.getOccurredAt(),
						e.getBusinessId(),
						objectMapper.readTree(e.getPayload()));

				sender.send(e.getEventType(), envelope);
				e.markPublished(clock.instant());
				sent++;
			} catch (Exception ex) {
				// 한 건이 실패해도 나머지는 계속 시도한다.
				e.markFailed(ex.getMessage(), MAX_RETRIES);
				log.warn("Outbox 발행 실패 eventId={} type={} retry={} status={}",
						e.getEventId(), e.getEventType(), e.getRetryCount(), e.getStatus(), ex);
			}
		}
		return sent;
	}

	/** Kafka 전송. 테스트에서 갈아끼울 수 있도록 인터페이스로 둔다. */
	public interface EventSender {
		void send(String topic, EventEnvelope envelope);
	}
}
