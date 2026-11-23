package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Q-4 = <b>전면 거부</b> 를 실제 장애로 재현해 고정한다.
 *
 * <h2>mock 으로 확인하지 않는다</h2>
 * {@code when(redis.setIfAbsent(...)).thenThrow(...)} 로 확인하면 "우리가 상상한 예외" 만
 * 검증된다. 실제로 Redis 가 없을 때 Spring 이 어떤 예외를 어느 계층으로 던지는지는 다르고,
 * 그 차이가 곧 <b>500 과 503 의 차이</b>다.
 *
 * <p>그래서 <b>닿을 수 없는 포트를 주입</b>해 실제 연결 실패를 만든다. 컨테이너를 띄운 뒤
 * 멈추는 방법도 있지만, 그러면 같은 클래스의 다른 테스트가 그 컨테이너를 공유해 순서에
 * 따라 깨진다. 잘못된 포트는 결정적이고 빠르다.
 *
 * <p>{@link PostgresTestSupport} 만 붙인다 — Redis 컨테이너를 <b>일부러</b> 붙이지 않는다.
 */
@SpringBootTest(properties = {
		// 아무도 듣지 않는 포트. localhost 라 방화벽을 기다리지 않고 즉시 거부된다.
		"spring.data.redis.host=127.0.0.1",
		"spring.data.redis.port=6399",
		// 기본 타임아웃을 기다리지 않게 짧게 잡는다.
		"spring.data.redis.timeout=300ms",
		"spring.data.redis.connect-timeout=300ms"
})
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class IdempotencyGuardRedisFailureTest {

	private static final long BUSINESS = 9001L;

	@Autowired
	private IdempotencyGuard guard;

	@Test
	@DisplayName("Redis 를 쓸 수 없으면 503 SERVICE_UNAVAILABLE 로 거부한다")
	void reserveRejectsWithServiceUnavailable() {
		assertThatThrownBy(() -> guard.reserve(BUSINESS, "ds-connect", "key-1"))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}

	@Test
	@DisplayName("503 이다 — 500 이 아니다")
	void statusIs503NotInternalError() {
		BusinessException thrown = catchGuard(() -> guard.reserve(BUSINESS, "ds-connect", "key-2"));

		// 500 이면 GlobalExceptionHandler 가 Retry-After 를 붙이지 않고,
		// 화면은 "잠시 후 다시" 대신 "서버 오류" 를 보여준다.
		assertThat(thrown.errorCode().status().value()).isEqualTo(503);
	}

	@Test
	@DisplayName("complete 도 같은 정책으로 거부한다 — 정책이 한 곳에 있다")
	void completeRejectsToo() {
		assertThat(catchGuard(() -> guard.complete(BUSINESS, "ds-connect", "key-3", "ds_01"))
				.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}

	@Test
	@DisplayName("release 는 던지지 않는다 — 이미 실패한 요청의 원인을 가리지 않는다")
	void releaseSwallowsRedisFailure() {
		// 여기서 던지면 "소스 생성 실패" 가 "Redis 오류" 로 바뀌어 보고된다.
		guard.release(BUSINESS, "ds-connect", "key-4");
	}

	@Test
	@DisplayName("응답 메시지에 호스트·포트가 드러나지 않는다")
	void messageLeaksNoInfrastructureDetail() {
		BusinessException thrown = catchGuard(() -> guard.reserve(BUSINESS, "ds-connect", "key-5"));

		assertThat(thrown.getMessage())
				.doesNotContain("127.0.0.1")
				.doesNotContain("6399")
				.doesNotContain("Redis");
	}

	private static BusinessException catchGuard(Runnable action) {
		try {
			action.run();
		}
		catch (BusinessException e) {
			return e;
		}
		throw new AssertionError("BusinessException 이 나와야 한다 — Redis 장애가 통과됐다");
	}
}
