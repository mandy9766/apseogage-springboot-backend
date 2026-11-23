package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.AuthIdentity;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.domain.IdentityLinkStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthIdentityRepository extends JpaRepository<AuthIdentity, Long> {

	boolean existsByProviderAndProviderUserId(AuthProvider provider, String providerUserId);

	Optional<AuthIdentity> findByProviderAndProviderUserId(
			AuthProvider provider, String providerUserId);

	@Query("""
			select u.publicId
			from AuthIdentity i join i.user u
			where i.provider = :provider and i.providerUserId = :providerUserId
			""")
	Optional<String> findUserPublicIdByProviderAndProviderUserId(
			@Param("provider") AuthProvider provider,
			@Param("providerUserId") String providerUserId);

	/**
	 * 사용자의 특정 Provider 로그인 수단을 찾는다.
	 *
	 * <p>비밀번호 재설정은 Token 에서 사용자를 얻으므로 이메일이 아니라 사용자로 찾아야 한다.
	 */
	Optional<AuthIdentity> findByUserAndProvider(AppUser user, AuthProvider provider);

	/** 연결된 로그인 수단 목록 (AUTH-03 응답의 linkedProviders). */
	List<AuthIdentity> findByUserAndLinkStatus(AppUser user, IdentityLinkStatus linkStatus);

	/** 사용자의 로그인 수단 전부, 연결 순서대로 (AUTH-11). */
	List<AuthIdentity> findByUserOrderByLinkedAtAsc(AppUser user);

	/** 호출자의 수단만 찾는다 (AUTH-12). 남의 공개 ID 는 비어 있다 — 존재를 알려주지 않는다. */
	Optional<AuthIdentity> findByPublicIdAndUser(String publicId, AppUser user);

	/** 대상에 같은 제공자가 있으면 옮길 수 없다 (AUTH-10 · UNIQUE(app_user_id, provider)). */
	boolean existsByUserAndProvider(AppUser user, AuthProvider provider);
}
