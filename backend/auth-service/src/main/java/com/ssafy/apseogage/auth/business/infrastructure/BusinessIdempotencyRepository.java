package com.ssafy.apseogage.auth.business.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.business.domain.BusinessIdempotency;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BusinessIdempotencyRepository
		extends JpaRepository<BusinessIdempotency, BusinessIdempotency.Key> {

	/** 키만으로 찾지 않는다 — 키는 클라이언트가 정하는 값이라 사용자별로 격리한다. */
	@EntityGraph(attributePaths = "business")
	Optional<BusinessIdempotency> findByUserAndIdempotencyKey(AppUser user, UUID idempotencyKey);
}
