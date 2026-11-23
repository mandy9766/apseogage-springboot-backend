package com.ssafy.apseogage.gateway.health;

import com.ssafy.apseogage.gateway.common.api.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.OffsetDateTime;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 공개 Health — <b>이 서비스 자신의 상태만</b> 반환한다.
 *
 * <p>하위 서비스 집계는 {@code /internal/health} 가 한다
 * ({@code health/presentation/InternalHealthController}). 여기에 붙이지 않는다 —
 * 집계 응답은 내부 서비스 구성과 각각의 상태를 그대로 드러내므로
 * 인터넷에 노출되면 내부 토폴로지가 새어나간다.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/health")
@Tag(name = "Health", description = "서비스 가용성 확인. 프론트·로드밸런서·배포 스크립트가 쓰는 공개 엔드포인트다.")
public class HealthController {

	@Operation(summary = "Gateway 자신의 상태 확인", description = """
			Gateway 프로세스가 요청을 받을 수 있는지만 알려준다. 인증이 필요 없다.

			**하위 서비스 상태는 여기에 포함하지 않는다.** 집계 결과는 내부 서비스 구성과
			각각의 상태를 그대로 드러내므로, 인터넷에 노출되면 내부 토폴로지가 새어나간다.
			집계가 필요하면 내부 전용 /internal/health 를 쓴다.""")
	@GetMapping
	public Map<String, Object> health() {
		return Map.of(
				"service", "gateway-api",
				"status", "UP",
				"checkedAt", OffsetDateTime.now());
	}
}
