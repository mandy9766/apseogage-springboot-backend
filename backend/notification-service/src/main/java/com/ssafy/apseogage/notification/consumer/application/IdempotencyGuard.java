package com.ssafy.apseogage.notification.consumer.application;

import com.ssafy.apseogage.notification.common.event.EventEnvelope;
import com.ssafy.apseogage.notification.consumer.domain.ProcessedEvent;
import com.ssafy.apseogage.notification.consumer.infrastructure.ProcessedEventRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumer 멱등성 판정 (NFR-021, 기획서 §49).
 *
 * <p>Outbox 는 at-least-once 라 같은 이벤트가 두 번 올 수 있다.
 * 두 번 처리하면 금액이 두 배가 된다 — 금융 서비스에서 가장 나쁜 종류의 버그다.
 *
 * <p><b>애플리케이션 코드만으로 막지 않는다.</b> "먼저 조회하고 없으면 처리" 는
 * 동시에 두 건이 들어오면 둘 다 통과한다. PK 제약이 최종 방어선이다 (NFR-003).
 */
@Service
public class IdempotencyGuard {

	private final ProcessedEventRepository repository;
	private final Clock clock;

	public IdempotencyGuard(ProcessedEventRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	/**
	 * 처리 자격을 얻는다.
	 *
	 * <p>{@link Propagation#MANDATORY} — 호출자의 트랜잭션 안에서 돈다.
	 * 업무 처리가 롤백되면 이 기록도 같이 롤백되어야 다음에 다시 시도할 수 있다.
	 * 따로 커밋해 버리면 "처리했다고 기록됐는데 실제로는 안 된" 상태가 된다.
	 *
	 * @param processorVersion 처리 로직 버전. 이 값이 오르면 같은 이벤트를 다시 처리할 수 있다.
	 *     계산이 틀렸다는 것을 나중에 알았을 때 고친 버전으로 과거를 다시 돌리는 유일한 방법이다
	 * @return 처음 보는 이벤트면 {@code true}, 이미 처리했으면 {@code false}
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public boolean claim(EventEnvelope envelope, String processor, String processorVersion,
			ProcessedEvent.Mode mode) {

		return repository.insertIfAbsent(
				envelope.eventId(), processor, processorVersion,
				envelope.eventType(), mode.name(), clock.instant()) == 1;
	}
}
