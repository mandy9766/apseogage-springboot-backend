package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import java.util.Optional;

public interface AppUserLockRepository {
	Optional<AppUser> findByPublicIdForUpdate(String publicId);
	Optional<AppUser> findByIdForUpdate(long userId);
}
