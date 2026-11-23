package com.ssafy.apseogage.gateway.health.domain;

/**
 * 하위 서비스 하나의 상태.
 *
 * <p>Spring Boot Actuator 의 표현을 그대로 쓴다. 우리가 새 어휘를 만들면
 * 운영 중에 로그와 화면의 단어가 서로 달라진다.
 */
public enum ServiceHealth {

	UP,
	DOWN;

	/**
	 * 응답이 없거나 형식이 다르면 {@link #DOWN} 이다.
	 *
	 * <p>"모르겠다" 를 UP 으로 취급하지 않는다. 배포 판정이 이 값을 보고 롤백을 결정하므로,
	 * 판단할 수 없는 상태를 정상으로 넘기면 깨진 배포가 통과한다.
	 *
	 * <p>Spring Actuator 와 FastAPI 응답을 함께 받는다. 둘 다 최상위에 {@code status} 를 준다.
	 * <pre>
	 * Actuator : {"status":"UP","groups":[...]}
	 * FastAPI  : {"service":"ai-service","status":"UP","checkedAt":"..."}
	 * </pre>
	 */
	public static ServiceHealth fromHealthBody(String body) {
		if (body == null || body.isBlank()) {
			return DOWN;
		}
		return body.contains("\"status\":\"UP\"") ? UP : DOWN;
	}
}
