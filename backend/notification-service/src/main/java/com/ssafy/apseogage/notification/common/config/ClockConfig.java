package com.ssafy.apseogage.notification.common.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 시계를 빈으로 주입한다.
 *
 * <p>{@code Instant.now()} 를 코드 안에서 부르면 테스트가 시간에 흔들린다.
 * 시계를 주입받으면 테스트에서 고정 시각으로 갈아끼울 수 있다.
 *
 * <p>Simulation Engine 은 여기서 한 발 더 나간다 — 시계 자체를 받지 않고
 * <b>기준일을 인자로</b> 받는다 (NFR-001). 그건 결정론이 요구사항이기 때문이다.
 */
@Configuration
public class ClockConfig {

	/** 전 구간 KST 다 (컬럼 TIMESTAMPTZ / PostgreSQL / JVM / 컨테이너와 일치). */
	@Bean
	public Clock clock() {
		return Clock.system(ZoneId.of("Asia/Seoul"));
	}
}
