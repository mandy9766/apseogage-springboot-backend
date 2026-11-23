package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.UserIdentity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserIdentityRepository extends JpaRepository<UserIdentity, Long> {

	/**
	 * CI 보호값으로 그 사람을 찾는다.
	 *
	 * <p><b>{@code UNIQUE (identity_type, identity_hash)} 가 걸려 있다</b> (V1 DDL).
	 * CI 한 개는 사람 한 명이므로 행도 하나다 — 이 제약이 "계정 통합 키" 자체다
	 * (컬럼 주석 · 요구사항 v1.5 §7.1).
	 *
	 * <p>그래서 이 조회 결과가 곧 판정이다. 비었으면 처음 보는 사람이고, 있는데 주인이
	 * 다르면 그 계정이 연결 후보다.
	 */
	Optional<UserIdentity> findByIdentityTypeAndIdentityHash(
			String identityType, String identityHash);

	/**
	 * 그 사용자의 CI 행.
	 *
	 * <p>사용자당 CI 는 한 명분이므로 사실상 0 또는 1행이다. 사용자별 UNIQUE 제약은 없어
	 * {@code findFirst} 로 받는다.
	 */
	Optional<UserIdentity> findFirstByUserUserIdAndIdentityTypeOrderByIdentityIdAsc(
			long userId, String identityType);
}
