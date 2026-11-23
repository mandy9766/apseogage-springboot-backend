package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.RefreshToken;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

	/** {@code UNIQUE(token_hash)} 라 결과는 최대 한 건이다. */
	Optional<RefreshToken> findByTokenHash(String tokenHash);

	@Query("select u.publicId from RefreshToken t join t.user u where t.tokenHash = :tokenHash")
	Optional<String> findUserPublicIdByTokenHash(@Param("tokenHash") String tokenHash);

	/** 아직 살아 있는 세션. 로그아웃·비밀번호 재설정·재사용 탐지로 한꺼번에 끊을 때 읽는다. */
	List<RefreshToken> findByUserAndUsedAtIsNullAndRevokedAtIsNull(AppUser user);
}
