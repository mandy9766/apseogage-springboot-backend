package com.ssafy.apseogage.gateway.health.infrastructure;

import com.ssafy.apseogage.gateway.health.application.HealthProbe;
import com.ssafy.apseogage.gateway.health.domain.ServiceHealth;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 하위 서비스의 Health 엔드포인트를 직접 호출한다.
 *
 * <p>경로를 코드에서 만들지 않고 설정이 준 URL 을 그대로 쓴다.
 * Spring 서비스는 {@code /actuator/health} 지만 ai-service 는 FastAPI 라 {@code /health} 다.
 *
 * <p>Actuator 는 {@code health,info} 만 노출되고(prod), Nginx 가 {@code /actuator/} 를
 * 외부에서 차단한다. 이 호출은 compose private-network 안에서만 일어난다.
 */
@Component
public class RestHealthProbe implements HealthProbe {

	private static final Logger log = LoggerFactory.getLogger(RestHealthProbe.class);

	/**
	 * 타임아웃을 짧게 잡는다.
	 *
	 * <p>{@code HealthAggregator} 가 대상을 <b>병렬로</b> 측정하므로 전체 응답 시간은
	 * 대상 수와 무관하게 이 값 근처다. {@code infra/deploy.sh} 는 이 엔드포인트를
	 * {@code curl --max-time 10} 으로 부르므로 그보다 충분히 작아야 한다.
	 */
	private static final Duration TIMEOUT = Duration.ofSeconds(3);

	private final RestClient restClient;

	public RestHealthProbe() {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(TIMEOUT);
		factory.setReadTimeout(TIMEOUT);
		this.restClient = RestClient.builder().requestFactory(factory).build();
	}

	@Override
	public ServiceHealth probe(String serviceName, String healthUrl) {
		if (healthUrl == null || healthUrl.isBlank()) {
			log.warn("health target 미설정: {}", serviceName);
			return ServiceHealth.DOWN;
		}

		try {
			String body = restClient.get()
					.uri(healthUrl)
					.retrieve()
					.body(String.class);
			return ServiceHealth.fromHealthBody(body);
		} catch (Exception e) {
			// 예외를 삼키고 DOWN 으로 처리한다. 하나가 죽었다고 집계 자체가 실패하면
			// "어느 서비스가 문제인지" 를 알 수 없게 된다.
			// 메시지만 남긴다 — 스택트레이스는 배포마다 반복돼 로그를 덮는다.
			log.warn("health 확인 실패: {} ({})", serviceName, e.getMessage());
			return ServiceHealth.DOWN;
		}
	}
}
