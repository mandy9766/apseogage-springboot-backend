package com.ssafy.apseogage.gateway.health;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.gateway.health.application.HealthAggregator;
import com.ssafy.apseogage.gateway.health.application.HealthProbe;
import com.ssafy.apseogage.gateway.health.application.HealthTargets;
import com.ssafy.apseogage.gateway.health.domain.ServiceHealth;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 배포 성공/실패 판정 규칙 (체크리스트 §7).
 *
 * <p>{@code infra/deploy.sh} 가 이 결과의 {@code status} 를 보고 자동 롤백을 결정한다.
 * 규칙이 느슨하면 깨진 배포가 통과하고, 과하면 정상 배포가 롤백된다.
 * 그래서 네트워크 없이 규칙 자체를 고정한다.
 */
class HealthAggregatorTest {

	/** 운영 프로파일과 같은 구성 — 필수 6개 + 선택 1개(simulation-b). */
	private static HealthTargets targets() {
		HealthTargets t = new HealthTargets();
		t.setTargets(new LinkedHashMap<>(Map.of(
				"auth", "http://auth-service:8084/actuator/health",
				"financial", "http://financial-service:8081/actuator/health",
				"financial-batch", "http://financial-batch:8085/actuator/health",
				"simulation", "http://simulation-service:8082/actuator/health",
				"simulation-b", "http://simulation-b:8082/actuator/health",
				"notification", "http://notification-service:8083/actuator/health",
				"ai", "http://ai-service:8000/health")));
		t.setOptional(new LinkedHashSet<>(List.of("simulation-b")));
		return t;
	}

	/** 지정한 서비스만 DOWN, 나머지는 UP 인 Probe. */
	private static HealthProbe probeWithDown(String... downServices) {
		List<String> down = List.of(downServices);
		return (name, url) -> down.contains(name) ? ServiceHealth.DOWN : ServiceHealth.UP;
	}

	@Nested
	@DisplayName("전체 판정")
	class Overall {

		@Test
		@DisplayName("전부 UP 이면 status 는 UP")
		void allUp() {
			Map<String, String> result = new HealthAggregator(probeWithDown(), targets()).aggregate();

			assertThat(result.get("status")).isEqualTo("UP");
			assertThat(result)
					.containsEntry("auth", "UP")
					.containsEntry("financial", "UP")
					.containsEntry("financial-batch", "UP")
					.containsEntry("simulation", "UP")
					.containsEntry("simulation-b", "UP")
					.containsEntry("notification", "UP")
					.containsEntry("ai", "UP");
		}

		@Test
		@DisplayName("필수 대상 하나라도 DOWN 이면 status 는 DOWN — 부분 정상을 UP 으로 보고하지 않는다")
		void oneDownMakesOverallDown() {
			Map<String, String> result =
					new HealthAggregator(probeWithDown("simulation"), targets()).aggregate();

			assertThat(result.get("status")).isEqualTo("DOWN");
			assertThat(result.get("simulation")).isEqualTo("DOWN");
			// 나머지는 그대로 UP 이어야 한다 — 어디가 문제인지 배포 로그에서 보여야 한다
			assertThat(result.get("financial")).isEqualTo("UP");
		}

		@Test
		@DisplayName("ai-service 가 죽어도 배포는 실패로 판정한다")
		void aiDownAlsoFailsDeploy() {
			Map<String, String> result =
					new HealthAggregator(probeWithDown("ai"), targets()).aggregate();

			assertThat(result.get("status")).isEqualTo("DOWN");
		}

		@Test
		@DisplayName("auth 가 죽으면 배포는 실패다 — 인증·인가의 하드 의존이다")
		void authDownFailsDeploy() {
			Map<String, String> result =
					new HealthAggregator(probeWithDown("auth"), targets()).aggregate();

			assertThat(result.get("status")).isEqualTo("DOWN");
			assertThat(result.get("auth")).isEqualTo("DOWN");
		}

		@Test
		@DisplayName("응답 키 순서가 고정된다 — status 가 맨 앞, 나머지는 대상명 사전순")
		void keyOrderIsStable() {
			Map<String, String> result = new HealthAggregator(probeWithDown(), targets()).aggregate();

			// 사전순으로 고정한다. yml 선언 순서나 Map 바인딩 구현에 의존하지 않는다.
			assertThat(result.keySet()).containsExactly(
					"status", "ai", "auth", "financial", "financial-batch",
					"notification", "simulation", "simulation-b");
		}
	}

	@Nested
	@DisplayName("선택 실행 대상 (Simulation Server B)")
	class OptionalTargets {

		@Test
		@DisplayName("optional 이 DOWN 이어도 status 는 UP — 평시에 꺼진 것이 정상이다")
		void optionalDownDoesNotFailDeploy() {
			Map<String, String> result =
					new HealthAggregator(probeWithDown("simulation-b"), targets()).aggregate();

			// 이게 DOWN 이면 --profile scale 을 안 띄운 평시 배포가 전부 자동 롤백된다.
			assertThat(result.get("status")).isEqualTo("UP");
		}

		@Test
		@DisplayName("optional 이 DOWN 이면 응답에는 DOWN 으로 남는다 — 감추지 않는다")
		void optionalDownIsStillReported() {
			Map<String, String> result =
					new HealthAggregator(probeWithDown("simulation-b"), targets()).aggregate();

			assertThat(result.get("simulation-b")).isEqualTo("DOWN");
		}

		@Test
		@DisplayName("optional 과 필수가 함께 DOWN 이면 status 는 DOWN")
		void requiredDownStillFailsEvenWithOptionalDown() {
			Map<String, String> result =
					new HealthAggregator(probeWithDown("simulation-b", "auth"), targets()).aggregate();

			assertThat(result.get("status")).isEqualTo("DOWN");
		}

		@Test
		@DisplayName("URL 이 빈 대상은 아예 측정하지 않는다 — 빈 URL probe 는 타임아웃만 낭비한다")
		void blankUrlTargetsAreSkipped() {
			HealthTargets t = new HealthTargets();
			t.setTargets(new LinkedHashMap<>(Map.of(
					"auth", "http://auth-service:8084/actuator/health",
					"financial", "",
					"ai", "   ")));

			Map<String, String> result = new HealthAggregator(probeWithDown(), t).aggregate();

			assertThat(result.keySet()).containsExactly("status", "auth");
			assertThat(result.get("status")).isEqualTo("UP");
		}
	}

	@Nested
	@DisplayName("응답 해석")
	class BodyParsing {

		@Test
		@DisplayName("Actuator 응답을 UP 으로 읽는다")
		void actuatorBody() {
			assertThat(ServiceHealth.fromHealthBody("{\"status\":\"UP\",\"groups\":[\"liveness\"]}"))
					.isEqualTo(ServiceHealth.UP);
		}

		@Test
		@DisplayName("FastAPI 응답을 UP 으로 읽는다 — 키 순서가 달라도 된다")
		void fastApiBody() {
			assertThat(ServiceHealth.fromHealthBody(
					"{\"service\":\"ai-service\",\"status\":\"UP\",\"checkedAt\":\"2026-08-31T17:00:00+09:00\"}"))
					.isEqualTo(ServiceHealth.UP);
		}

		@Test
		@DisplayName("DOWN 응답은 DOWN")
		void downBody() {
			assertThat(ServiceHealth.fromHealthBody("{\"status\":\"DOWN\"}"))
					.isEqualTo(ServiceHealth.DOWN);
		}

		@Test
		@DisplayName("응답이 없거나 비면 DOWN — 모르는 상태를 정상으로 넘기지 않는다")
		void unknownIsDown() {
			assertThat(ServiceHealth.fromHealthBody(null)).isEqualTo(ServiceHealth.DOWN);
			assertThat(ServiceHealth.fromHealthBody("")).isEqualTo(ServiceHealth.DOWN);
			assertThat(ServiceHealth.fromHealthBody("   ")).isEqualTo(ServiceHealth.DOWN);
		}

		@Test
		@DisplayName("HTML 오류 페이지 같은 엉뚱한 응답도 DOWN")
		void nonJsonIsDown() {
			assertThat(ServiceHealth.fromHealthBody("<html><body>502 Bad Gateway</body></html>"))
					.isEqualTo(ServiceHealth.DOWN);
		}
	}
}
