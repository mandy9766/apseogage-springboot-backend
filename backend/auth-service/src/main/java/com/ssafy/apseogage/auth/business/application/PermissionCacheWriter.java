package com.ssafy.apseogage.auth.business.application;

/**
 * Gateway 권한 캐시에 쓰는 쪽 (NFR-011).
 *
 * <p><b>Auth 가 유일한 writer 다.</b> Gateway 는 같은 키를 읽기만 한다.
 *
 * <p>인터페이스로 두는 이유는 캐시가 <b>있어도 그만 없어도 그만</b>이기 때문이다.
 * Redis 가 죽어도 Auth 는 DB 로 답할 수 있어야 하므로 (redis-cache §5) 구현이 예외를
 * 삼키고, 테스트는 이 경계에서 장애를 만들어 넣는다.
 */
public interface PermissionCacheWriter {

	/** 최신 권한으로 덮어쓴다. 실패해도 호출자의 요청을 깨뜨리지 않는다. */
	void put(UserPermissions permissions);

	/**
	 * 그 사용자의 캐시를 지운다. 권한이 바뀐 직후 호출한다.
	 *
	 * <p>Auth 는 Kafka Producer 를 가질 수 없어 (CLAUDE.md §5) 이것이 유일한 즉시
	 * 무효화 수단이다. 실패하면 TTL 이 받아낸다 — 최악의 지연이 TTL 이다.
	 */
	void evict(String userPublicId);
}
