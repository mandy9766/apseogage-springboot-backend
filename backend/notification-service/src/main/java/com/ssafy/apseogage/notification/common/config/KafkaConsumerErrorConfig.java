package com.ssafy.apseogage.notification.common.config;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Consumer 에러 처리 — Retry 후 DLT (NFR-021).
 *
 * <p><b>무한 재시도하지 않는다.</b> 깨진 메시지 하나가 파티션 전체를 막으면
 * 뒤의 정상 메시지가 영원히 처리되지 않는다 (head-of-line blocking).
 *
 * <p>상한을 넘긴 메시지는 {@code {topic}.DLT} 로 보낸다. <b>조용히 버리지 않는다</b> —
 * 무엇이 왜 실패했는지 모르면 고칠 수 없다.
 * {@link DeadLetterPublishingRecoverer} 가 원본 topic·partition·offset 과 예외를
 * 헤더에 실어 보낸다.
 */
@Configuration
@ConditionalOnProperty(name = "apseogage.kafka.consumer.enabled", havingValue = "true",
		matchIfMissing = true)
public class KafkaConsumerErrorConfig {

	/** 재시도 상한. 일시적 장애(네트워크·DB 순간 부하)를 넘길 만큼만 준다. */
	private static final int MAX_ATTEMPTS = 4;

	@Bean
	public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template) {
		DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
				template,
				(record, ex) -> new org.apache.kafka.common.TopicPartition(
						record.topic() + ".DLT", record.partition()));

		// 지수 백오프. 고정 간격으로 몰아치면 장애 중인 상대를 더 밀어붙인다.
		ExponentialBackOff backOff = new ExponentialBackOff(500L, 2.0);
		backOff.setMaxAttempts(MAX_ATTEMPTS);

		DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);

		// 역직렬화 실패·구조 불일치는 재시도해도 결과가 같다. 바로 DLT 로 보낸다.
		handler.addNotRetryableExceptions(
				IllegalArgumentException.class,
				UnsupportedSchemaVersionException.class);
		return handler;
	}

	/** Version Guard 위반. 재시도해도 소용없으므로 바로 DLT 다. */
	public static class UnsupportedSchemaVersionException extends RuntimeException {

		public UnsupportedSchemaVersionException(String eventType, int got, int max) {
			super("모르는 봉투 구조 버전이다: eventType=" + eventType
					+ " schemaVersion=" + got + " (지원 최대 " + max + ")");
		}
	}

	/** 로그용 — 어떤 레코드가 문제였는지 남긴다. */
	public static String describe(ConsumerRecord<?, ?> record) {
		return record.topic() + "-" + record.partition() + "@" + record.offset();
	}
}
