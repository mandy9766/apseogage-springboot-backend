package com.ssafy.apseogage.simulation.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * {@code @Scheduled} 를 켠다 — Outbox 발행 · lease 복구 · QUEUED 스윕.
 *
 * <p>Spring Boot 는 이 어노테이션 없이 {@code @Scheduled} 를 실행하지 않는다. 이 설정이 없던 동안
 * Simulation 의 Outbox Publisher 와 lease 복구는 <b>한 번도 돌지 않았다</b> — 접수는 됐는데
 * {@code SIMULATION_JOB_REQUESTED} 가 Kafka 로 나가지 않는 상태였다 (Financial 은 {@code SchedulingConfig} 가 있었다).
 *
 * <p>여기서는 조건을 걸지 않는다. 스케줄러마다 {@code @ConditionalOnProperty} 로 개별 on/off 가 있고,
 * 테스트 프로파일이 그것들을 끈다. 켜는 스위치를 하나로 묶으면 하나를 끄려다 다른 것도 꺼진다.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
