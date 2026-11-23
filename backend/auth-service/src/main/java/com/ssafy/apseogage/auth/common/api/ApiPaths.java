package com.ssafy.apseogage.auth.common.api;

/**
 * 이 서비스가 노출하는 URL 규약.
 *
 * <p><b>공개 접두어({@code /api/v1})가 없는 것은 의도다.</b> Auth Service 는 외부 진입점이
 * 아니다 (NFR-009, NFR-010). 공개 {@code /api/v1/auth/**} 는 Gateway 가 받아 인증·라우팅을
 * 하고 여기의 {@code /internal} 경로로 넘긴다. Nginx 는 {@code /internal/} 을 외부로
 * 라우팅하지 않고, 내부 서비스는 공개 포트를 갖지 않는다 (공통규약 §13.1).
 *
 * <p>다른 모듈에 같은 이름의 파일이 있지만 복사본이다. 서비스 간 컴파일 의존성을 만들지
 * 않는다는 규칙(ArchitectureRulesTest) 때문이며, 값이 달라지면 안 되는 상수는 공통규약이 정본이다.
 */
public final class ApiPaths {

	/** 서비스 간 내부 호출. Nginx 에서 외부로 라우팅하지 않는다. */
	public static final String INTERNAL = "/internal";

	private ApiPaths() {
	}
}
