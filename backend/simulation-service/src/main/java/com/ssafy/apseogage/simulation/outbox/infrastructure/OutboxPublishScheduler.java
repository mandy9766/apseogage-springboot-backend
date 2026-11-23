package com.ssafy.apseogage.simulation.outbox.infrastructure;

import com.ssafy.apseogage.simulation.outbox.application.OutboxPublisher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Outbox 를 주기적으로 발행한다.
 *
 * <p>테스트에서는 꺼둔다 — 스케줄러가 임의 시점에 돌면 검증이 흔들린다.
 * {@code apseogage.outbox.scheduler.enabled=false} 로 끈다.
 *
 * <p><b>Simulation A/B 를 함께 띄울 때는 한 인스턴스만 켠다</b> (B 는 {@code enabled=false}).
 * 양쪽에서 돌면 같은 PENDING 행을 두 번 발행할 수 있다. 그래도 데이터가 깨지지는 않는다 —
 * Consumer 의 {@code processed_event} 가 중복을 걸러낸다. 기본은 단일 Publisher 다
 * (Spec 2026-09-09-kafka-async-execution-structure).
 */
@Component
@ConditionalOnProperty(name = "apseogage.outbox.scheduler.enabled", havingValue = "true",
		matchIfMissing = true)
public class OutboxPublishScheduler {

	private final OutboxPublisher publisher;

	public OutboxPublishScheduler(OutboxPublisher publisher) {
		this.publisher = publisher;
	}

	@Scheduled(fixedDelayString = "${apseogage.outbox.publish-interval-ms:1000}")
	public void publish() {
		publisher.publishPending();
	}
}
