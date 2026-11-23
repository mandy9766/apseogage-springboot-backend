package com.ssafy.apseogage.simulation.common.api;

/**
 * 외부 공개 API 의 URL 규약.
 * 클라이언트가 배포된 뒤에는 바꿀 수 없으므로 처음부터 버전을 붙인다.
 */
public final class ApiPaths {

	/** 모든 외부 API 의 접두어. Nginx 가 같은 오리진에서 프록시한다. */
	public static final String V1 = "/api/v1";

	/** 서비스 간 내부 호출. Nginx 에서 외부로 라우팅하지 않는다. */
	public static final String INTERNAL = "/internal";

	private ApiPaths() {
	}
}
