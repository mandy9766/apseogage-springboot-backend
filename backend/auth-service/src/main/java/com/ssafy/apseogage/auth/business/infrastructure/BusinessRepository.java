package com.ssafy.apseogage.auth.business.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.business.domain.Business;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

public interface BusinessRepository extends JpaRepository<Business, Long> {

	Optional<Business> findByPublicId(String publicId);

	/** Store creation and inherited-setting updates serialize on the same business row. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select b from Business b where b.publicId = :publicId")
	Optional<Business> findByPublicIdForUpdate(String publicId);

	/** 최초 생성만 대표 사업장이다 (BIZ-01). 이후 생성이 대표를 덮어쓰지 않는다. */
	boolean existsByOwnerAndPrimaryIsTrue(AppUser owner);

	/** 대표 사업장 (AUTH-10 응답의 businessId). {@code UNIQUE(owner_user_id) WHERE is_primary} 라 0 또는 1개다. */
	Optional<Business> findByOwnerAndPrimaryIsTrue(AppUser owner);
}
