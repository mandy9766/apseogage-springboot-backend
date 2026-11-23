package com.ssafy.apseogage.auth.business.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.business.domain.BusinessMember;
import com.ssafy.apseogage.auth.business.domain.Business;
import com.ssafy.apseogage.auth.business.domain.MemberStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BusinessMemberRepository extends JpaRepository<BusinessMember, Long> {

	@EntityGraph(attributePaths = "user")
	List<BusinessMember> findByBusinessAndStatus(Business business, MemberStatus status);

	/**
	 * BIZ-04 내 사업장 목록.
	 *
	 * <p>{@code business} 를 함께 읽는다. 없으면 목록 한 줄마다 사업장을 다시 조회한다 (N+1).
	 */
	@EntityGraph(attributePaths = "business")
	Page<BusinessMember> findByUserAndStatus(AppUser user, MemberStatus status, Pageable pageable);

	/** AUTH-I01 권한 조회. 페이지 없이 전부 읽어 캐시를 채운다. */
	@EntityGraph(attributePaths = "business")
	List<BusinessMember> findByUserAndStatus(AppUser user, MemberStatus status);

	/**
	 * Ownership 판정과 BIZ-02·03 의 접근 확인.
	 *
	 * <p>없으면 <b>403 이 아니라 404</b> 로 답한다 — 403 은 "그 사업장은 존재한다"를 알려준다
	 * (공통규약 §2).
	 */
	@EntityGraph(attributePaths = "business")
	Optional<BusinessMember> findByUserAndBusinessPublicIdAndStatus(
			AppUser user, String businessPublicId, MemberStatus status);
}
