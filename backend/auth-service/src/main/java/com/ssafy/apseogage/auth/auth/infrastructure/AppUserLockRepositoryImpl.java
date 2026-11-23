package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Optional;

/** Every credential mutation and issuance shares this user-row lock. */
public class AppUserLockRepositoryImpl implements AppUserLockRepository {
	private final EntityManager entityManager;

	public AppUserLockRepositoryImpl(EntityManager entityManager) {
		this.entityManager = entityManager;
	}

	@Override
	public Optional<AppUser> findByPublicIdForUpdate(String publicId) {
		return lock("u.publicId", publicId);
	}

	@Override
	public Optional<AppUser> findByIdForUpdate(long userId) {
		return lock("u.userId", userId);
	}

	private Optional<AppUser> lock(String field, Object value) {
		// Preserve changes from an earlier lock in this transaction, including new registrations.
		entityManager.flush();
		Optional<AppUser> user = entityManager.createQuery(
				"select u from AppUser u where " + field + " = :value", AppUser.class)
				.setParameter("value", value).setLockMode(LockModeType.PESSIMISTIC_WRITE)
				.getResultList().stream().findFirst();
		// Lock queries may return an already-managed stale instance. Reload AFTER obtaining
		// the lock so revocations committed while we waited cannot be overwritten or bypassed.
		user.ifPresent(found -> entityManager.refresh(found, LockModeType.PESSIMISTIC_WRITE));
		return user;
	}
}
