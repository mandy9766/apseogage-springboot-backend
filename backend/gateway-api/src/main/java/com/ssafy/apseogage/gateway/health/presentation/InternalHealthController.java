package com.ssafy.apseogage.gateway.health.presentation;

import com.ssafy.apseogage.gateway.common.api.ApiPaths;
import com.ssafy.apseogage.gateway.health.application.HealthAggregator;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 배포 판정용 집계 Health (체크리스트 §7, 가이드 §7-2).
 *
 * <p><b>{@code /internal} 아래에 두는 이유</b>: 응답이 하위 서비스 구성과 각각의 상태를
 * 그대로 드러낸다. 공개 {@code /api/v1/health} 에 붙이면 내부 토폴로지가 인터넷에 노출된다.
 * Nginx 는 {@code location /internal/} 을 {@code deny all} 로 막는다.
 *
 * <p>공개 {@code /api/v1/health} 는 Edge 자신의 상태만 반환하도록 그대로 둔다.
 *
 * <p>호출 경로: {@code infra/deploy.sh} 가 {@code docker compose exec gateway-api curl} 로
 * 컨테이너 안에서 부른다. 외부에서 닿지 않는다.
 *
 * <p><b>이 엔드포인트는 Swagger 에 나오지 않는다.</b> {@code springdoc.paths-to-match} 가
 * {@code /api/**} 라서 {@code /internal/**} 은 명세에서 빠진다 (application.yml).
 * 명세에 담는 것은 프론트와의 계약뿐이고, {@code frontend/src/api/schema.d.ts} 가
 * 그 명세에서 생성되기 때문이다 — 내부 경로가 섞이면 CI 의 드리프트 검사가 깨진다.
 *
 * <p>내부 서비스(auth · financial · simulation · notification)는 반대로
 * {@code /internal/**} 만 담는다. 그쪽은 외부 진입점이 아니라 가진 API 가 그것뿐이다.
 * 두 값을 같게 맞추지 않는다.
 *
 * <p>집계 대상은 {@code apseogage.health.targets} 가 정한다 (프로파일별 yml).
 * {@code apseogage.health.optional} 에 등록된 대상은 DOWN 이어도 전체 status 를
 * 떨어뜨리지 않는다 — Simulation Server B 처럼 평시에 꺼져 있는 것이 정상인 대상용이다.
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL + "/health")
public class InternalHealthController {

	private final HealthAggregator aggregator;

	public InternalHealthController(HealthAggregator aggregator) {
		this.aggregator = aggregator;
	}

	/**
	 * 하나라도 DOWN 이면 {@code status} 가 DOWN 이다.
	 *
	 * <p>HTTP 상태는 항상 200 이다. 503 을 주면 {@code curl -f} 가 본문을 버려서
	 * "어느 서비스가 죽었는지" 를 배포 로그에서 볼 수 없다. 판정은 본문의 {@code status} 로 한다.
	 */
	@GetMapping
	public Map<String, String> aggregate() {
		return aggregator.aggregate();
	}
}
