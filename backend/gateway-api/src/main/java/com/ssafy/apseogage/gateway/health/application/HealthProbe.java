package com.ssafy.apseogage.gateway.health.application;

import com.ssafy.apseogage.gateway.health.domain.ServiceHealth;

/**
 * 하위 서비스 하나의 상태를 확인한다.
 *
 * <p>인터페이스로 두는 이유는 집계 규칙(하나라도 DOWN 이면 전체 DOWN)을 네트워크 없이
 * 검증하기 위해서다. 배포 성공/실패와 자동 롤백이 이 규칙에 걸려 있으므로
 * 테스트가 실제 HTTP 에 의존하면 안 된다.
 */
@FunctionalInterface
public interface HealthProbe {

	ServiceHealth probe(String serviceName, String healthUrl);
}
