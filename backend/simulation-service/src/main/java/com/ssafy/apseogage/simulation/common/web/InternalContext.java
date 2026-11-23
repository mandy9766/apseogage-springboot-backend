package com.ssafy.apseogage.simulation.common.web;

/**
 * Gateway 가 판정해 넘긴 사용자·사업장 문맥 (API 공통규약 §13.2).
 *
 * <p>Controller 파라미터에 이 타입을 선언하면 {@link InternalContextResolver} 가 헤더에서
 * 만들어 넣는다. <b>필수 헤더가 없으면 {@code 401} 로 거절한다</b> — fail-closed.
 *
 * <p><b>이 값을 왜 신뢰하는가.</b> {@code /internal} 경로는 Nginx 가 외부로 라우팅하지 않고
 * 내부 서비스는 공개 포트를 갖지 않는다 (prod 에서 {@code ports:} 를 여는 것은 Nginx 뿐이다).
 * 헤더를 위조하려면 먼저 그 네트워크 안에 들어와야 하고, 그 지점이면 PostgreSQL 에도 직접
 * 닿는다 — 서명 토큰을 더해도 신뢰 경계가 실질적으로 바뀌지 않는다 ({@code OQ-013}).
 *
 * <p>그 전제가 깨지면(호스트 분산 · 공개 포트 · 외부 호출) 서명 토큰으로 승급한다.
 * 승급 조건은 공통규약 §13.2 에 있다.
 *
 * @param userId     판정된 사용자
 * @param businessId 판정된 사업장. 권한 경계다
 * @param storeId    판정된 매장. 없는 호출도 있다
 * @param caller     호출한 서비스 이름 (감사·라우팅 진단용)
 */
public record InternalContext(long userId, long businessId, Long storeId, String caller) {

	/** 매장 범위 호출인지. */
	public boolean hasStore() {
		return storeId != null;
	}

	/**
	 * 경로의 매장과 헤더의 매장이 같은지.
	 *
	 * <p>다르면 <b>{@code 404}</b> 다. {@code 403} 을 쓰지 않는다 —
	 * "그 자원은 있는데 권한이 없다"를 알려주면 존재 여부가 새어 나간다 (공통규약 §7).
     */
	public boolean matchesStore(long pathStoreId) {
		return storeId != null && storeId == pathStoreId;
	}
}
