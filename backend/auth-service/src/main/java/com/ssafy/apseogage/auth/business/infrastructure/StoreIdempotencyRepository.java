package com.ssafy.apseogage.auth.business.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.business.domain.Business;
import com.ssafy.apseogage.auth.business.domain.StoreIdempotency;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StoreIdempotencyRepository extends JpaRepository<StoreIdempotency, StoreIdempotency.Key> {
    @EntityGraph(attributePaths = "store")
    Optional<StoreIdempotency> findByUserAndBusinessAndIdempotencyKey(AppUser user, Business business, UUID key);
}
