package com.ssafy.apseogage.financial.outbox.infrastructure;

import com.ssafy.apseogage.financial.outbox.application.OutboxPublisher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Outbox 를 주기적으로 발행한다.
 *
 * <p>테스트에서는 꺼둔다 — 스케줄러가 임의 시점에 돌면 검증이 흔들린다.
 * {@code apseogage.outbox.scheduler.enabled=false} 로 끈다.
 */
@Component
@ConditionalOnProperty(name = "apseogage.outbox.scheduler.enabled", havingValue = "true",
		matchIfMissing = true)
public class OutboxPublishScheduler {

	private final OutboxPublisher publisher;

	public OutboxPublishScheduler(OutboxPublisher publisher) {
		this.publisher = publisher;
	}

	@Scheduled(fixedDelayString = "${apseogage.outbox.publish-interval-ms:1000}",
			scheduler = "financialOutboxScheduler")
	public void publish() {
		publisher.publishPending();
	}
}
