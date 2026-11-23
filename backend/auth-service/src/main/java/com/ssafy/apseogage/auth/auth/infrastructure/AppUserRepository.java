package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRepository extends JpaRepository<AppUser, Long>, AppUserLockRepository {
	/** Nonlocking lookup for read-only business and permission requests. */
	Optional<AppUser> findByPublicId(String publicId);
}
