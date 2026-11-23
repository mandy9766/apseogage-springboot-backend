package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.SignupIdempotency;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SignupIdempotencyRepository extends JpaRepository<SignupIdempotency, UUID> {

	/** 같은 키로 동시에 들어온 요청도 한 트랜잭션씩 처리한다. */
	@Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(cast(:key as text), 0))", nativeQuery = true)
	int lock(@Param("key") UUID key);
}
