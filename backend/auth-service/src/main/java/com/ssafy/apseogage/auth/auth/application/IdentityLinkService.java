package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.audit.application.AuditRecorder;
import com.ssafy.apseogage.auth.audit.domain.AuditAction;
import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.AuthIdentity;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.domain.IdentityLinkStatus;
import com.ssafy.apseogage.auth.auth.domain.UserIdentity;
import com.ssafy.apseogage.auth.auth.domain.UserStatus;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.UserIdentityRepository;
import com.ssafy.apseogage.auth.business.application.PermissionCacheWriter;
import com.ssafy.apseogage.auth.business.infrastructure.BusinessRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 로그인 수단의 연결·조회·해제 (AUTH-10 · AUTH-11 · AUTH-12).
 *
 * <p><b>연결은 "옮기기"다.</b> 호출자(방금 소셜 가입한 계정)의 LINKED 수단을 CI 가 같은
 * 기존 계정으로 옮긴다. 판정 근거는 클라이언트가 보낸 {@code targetUserId} 가 아니라
 * AUTH-09 가 Redis 에 남긴 {@code candidateUserId} 다 (FR-AUTH-007). 이메일·이름이 같아도
 * CI 가 다르면 {@code CI_MISMATCH} 다 (BR-026).
 *
 * <p>호출자의 사업장·데이터는 옮기지 않는다 — 옮기지 않으면 잘못 병합될 수 없다
 * (Spec 2026-09-13-authidentity-link-unlink §제외 범위).
 *
 * <p><b>해제는 행 삭제다.</b> 소프트 상태로 두면 {@code UNIQUE(provider, provider_user_id)}
 * 때문에 그 이메일로 다시 가입할 수 없고, 소셜 로그인은 link_status 를 보지 않아 해제된
 * 수단으로 계속 로그인된다 (Spec §요구사항과 차이).
 */
@Service
public class IdentityLinkService {

	private static final Logger log = LoggerFactory.getLogger(IdentityLinkService.class);

	static final String REAUTH_PASSWORD = "PASSWORD";
	static final String REAUTH_IDENTITY_VERIFICATION = "IDENTITY_VERIFICATION";
	/** AUTH-08 의 {@code purpose}. 재인증에는 이 목적으로 발급된 본인인증만 쓴다. */
	static final String PURPOSE_IDENTITY_CONFIRM = "IDENTITY_CONFIRM";

	private final AppUserRepository appUserRepository;
	private final AuthIdentityRepository authIdentityRepository;
	private final UserIdentityRepository userIdentityRepository;
	private final BusinessRepository businessRepository;
	private final PendingVerificationStore pendingStore;
	private final SessionService sessionService;
	private final PasswordEncoder passwordEncoder;
	private final PermissionCacheWriter permissionCache;
	private final AuditRecorder auditRecorder;
	private final Clock clock;

	public IdentityLinkService(
			AppUserRepository appUserRepository,
			AuthIdentityRepository authIdentityRepository,
			UserIdentityRepository userIdentityRepository,
			BusinessRepository businessRepository,
			PendingVerificationStore pendingStore,
			SessionService sessionService,
			PasswordEncoder passwordEncoder,
			PermissionCacheWriter permissionCache,
			AuditRecorder auditRecorder,
			Clock clock) {
		this.appUserRepository = appUserRepository;
		this.authIdentityRepository = authIdentityRepository;
		this.userIdentityRepository = userIdentityRepository;
		this.businessRepository = businessRepository;
		this.pendingStore = pendingStore;
		this.sessionService = sessionService;
		this.passwordEncoder = passwordEncoder;
		this.permissionCache = permissionCache;
		this.auditRecorder = auditRecorder;
		this.clock = clock;
	}

	/**
	 * AUTH-10. 검사 순서는 Spec §핵심 설계의 표와 같다 — 동의부터 본다. 동의가 없으면
	 * Redis 도 DB 도 보지 않는다.
	 *
	 * @param identityVerificationId 형식이 검증된 {@code iv_} 식별자
	 * @param targetUserId 형식이 검증된 {@code usr_} 식별자
	 */
	@Transactional
	public IdentityLinkResult link(
			long userId,
			String identityVerificationId,
			String targetUserId,
			Boolean consent,
			String requestId) {

		if (!Boolean.TRUE.equals(consent)) {
			throw new BusinessException(ErrorCode.CONSENT_REQUIRED);
		}
		PendingVerificationStore.Pending pending = requireVerified(userId, identityVerificationId);
		if (pending.candidateUserId() == null || !pending.candidateUserId().equals(targetUserId)) {
			// 그 계정은 이 CI 의 주인이 아니다. 후보가 없는 경우(null)도 같은 뜻이다.
			throw new BusinessException(ErrorCode.CI_MISMATCH);
		}
		long targetId = appUserRepository.findByPublicId(targetUserId)
				.filter(user -> user.status() == UserStatus.ACTIVE)
				.map(AppUser::internalId)
				.orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
		if (targetId == userId) {
			throw new BusinessException(ErrorCode.CI_MISMATCH);
		}

		// 두 사용자를 PK 오름차순으로 잠근다. U1→U2 와 U2→U1 이 동시에 오면 교착이다.
		boolean callerFirst = userId < targetId;
		AppUser first = lock(Math.min(userId, targetId));
		AppUser second = lock(Math.max(userId, targetId));
		AppUser caller = callerFirst ? first : second;
		AppUser target = callerFirst ? second : first;
		if (target.status() != UserStatus.ACTIVE) {
			// 잠금 전 조회와 잠금 사이에 정지됐을 수 있다. 잠근 값으로 다시 본다.
			throw new BusinessException(ErrorCode.USER_NOT_FOUND);
		}

		List<AuthIdentity> moving =
				authIdentityRepository.findByUserAndLinkStatus(caller, IdentityLinkStatus.LINKED);
		if (moving.isEmpty()) {
			// 옮길 것이 없다 — 이미 옮긴 뒤의 재요청이거나 수단이 없는 계정이다.
			throw new BusinessException(ErrorCode.IDENTITY_NOT_FOUND);
		}
		for (AuthIdentity identity : moving) {
			if (authIdentityRepository.existsByUserAndProvider(target, identity.provider())) {
				throw new BusinessException(ErrorCode.ALREADY_LINKED);
			}
		}

		Instant now = clock.instant();
		moving.forEach(identity -> identity.moveTo(target, pending.verifiedAt(), now));
		try {
			authIdentityRepository.saveAll(moving);
			authIdentityRepository.flush();
		} catch (DataIntegrityViolationException race) {
			// 사전 검사와 커밋 사이에 대상에 같은 provider 가 생겼다. UNIQUE 가 최종 방어다.
			throw new BusinessException(ErrorCode.ALREADY_LINKED);
		}

		sessionService.closeAll(caller);
		AuthenticatedSession session = sessionService.open(target);
		pendingStore.delete(identityVerificationId);

		AuthProvider linkedProvider = moving.get(0).provider();
		// 계정이 합쳐지는 시점이다 — 누가 어느 계정으로 옮겼는지 남는다 (BE-040-2).
		auditRecorder.record(
				AuditAction.IDENTITY_LINKED, target.publicId().value(), caller.internalId());
		log.info("계정 연결 requestId={} from={} to={} provider={}",
				requestId, caller.publicId(), target.publicId(), linkedProvider);

		return new IdentityLinkResult(
				target.publicId().value(),
				linkedProvider.name(),
				summaries(target),
				businessRepository.findByOwnerAndPrimaryIsTrue(target)
						.map(business -> business.publicId().value())
						.orElse(null),
				session.accessToken(),
				session.refreshToken(),
				now);
	}

	/** AUTH-11. */
	@Transactional(readOnly = true)
	public LinkedIdentities list(long userId) {
		AppUser user = appUserRepository.findById(userId)
				.orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
		boolean identityVerified = userIdentityRepository
				.findFirstByUserUserIdAndIdentityTypeOrderByIdentityIdAsc(userId, UserIdentity.TYPE_CI)
				.isPresent();
		return new LinkedIdentities(summaries(user), identityVerified);
	}

	/**
	 * AUTH-12. 재인증을 마지막-수단 검사보다 먼저 한다 — "재인증 후에만 연결 상태를
	 * 변경한다"(FR-AUTH-011)의 순서 그대로다.
	 *
	 * @param authIdentityId 형식이 검증된 {@code aid_} 식별자
	 */
	@Transactional
	public IdentityUnlinkResult unlink(
			long userId, String authIdentityId, Reauth reauth, String requestId) {

		AppUser user = lock(userId);
		AuthIdentity identity = authIdentityRepository.findByPublicIdAndUser(authIdentityId, user)
				.orElseThrow(() -> new BusinessException(ErrorCode.IDENTITY_NOT_FOUND));

		String consumedVerification = requireReauth(user, reauth);

		List<AuthIdentity> all = authIdentityRepository.findByUserOrderByLinkedAtAsc(user);
		int remaining = all.size() - 1;
		if (remaining < 1) {
			throw new BusinessException(ErrorCode.LAST_IDENTITY_NOT_REMOVABLE);
		}

		authIdentityRepository.delete(identity);
		if (consumedVerification != null) {
			// 마지막-수단 검사를 통과한 뒤에 지운다. 먼저 지우면 409 를 받은 사용자가 본인인증을
			// 다시 해야 한다 — Redis 는 롤백되지 않는다.
			pendingStore.delete(consumedVerification);
		}
		Instant now = clock.instant();
		// CLAUDE.md §5 — 제공자 연결 해제는 즉시 무효화 대상이다. TTL 을 기다리면 그만큼
		// Gateway 가 해제 이전 권한으로 판정한다 (NFR-007).
		// 해제 전에 나간 Access Token 도 함께 끊는다 (FR-AUTH-003).
		user.invalidateSessions(now);
		appUserRepository.save(user);
		permissionCache.evict(user.publicId().value());
		auditRecorder.record(AuditAction.IDENTITY_UNLINKED, authIdentityId, user.internalId());
		log.info("로그인 수단 해제 requestId={} user={} provider={}",
				requestId, user.publicId(), identity.provider());

		return new IdentityUnlinkResult(
				authIdentityId, identity.provider().name(), "UNLINKED", remaining, now);
	}

	/**
	 * 재인증 실패는 이유를 가리지 않고 {@code REAUTH_REQUIRED} 다. 비밀번호가 틀렸는지,
	 * LOCAL 수단이 없는지, 본인인증이 남의 CI 인지를 나누면 그만큼 알려주는 셈이다.
	 *
	 * @return 소비해야 할 본인인증 식별자. 비밀번호 재인증이면 {@code null}
	 */
	private String requireReauth(AppUser user, Reauth reauth) {
		if (reauth == null || reauth.type() == null) {
			throw new BusinessException(ErrorCode.REAUTH_REQUIRED);
		}
		switch (reauth.type()) {
			case REAUTH_PASSWORD -> {
				AuthIdentity local = authIdentityRepository
						.findByUserAndProvider(user, AuthProvider.LOCAL)
						.filter(AuthIdentity::isUsableLocalIdentity)
						.orElseThrow(() -> new BusinessException(ErrorCode.REAUTH_REQUIRED));
				if (!passwordEncoder.matches(
						reauth.password() == null ? "" : reauth.password(), local.passwordHash())) {
					throw new BusinessException(ErrorCode.REAUTH_REQUIRED);
				}
				return null;
			}
			case REAUTH_IDENTITY_VERIFICATION -> {
				PendingVerificationStore.Pending pending;
				try {
					pending = requireVerified(user.internalId(), reauth.identityVerificationId());
				} catch (BusinessException notUsable) {
					throw new BusinessException(ErrorCode.REAUTH_REQUIRED);
				}
				// 본인 확인은 "검증 전부터 내 것이던 CI" 로만 한다. 탈취한 세션으로 자기 휴대폰을
				// 인증하면 AUTH-09 가 계정의 CI 를 그 값으로 덮어쓰고 후보도 없다 — candidateUserId
				// 만 보면 그 인증이 통과한다. 목적도 IDENTITY_CONFIRM 이어야 한다 (FR-AUTH-007).
				if (!pending.ownCiConfirmed()
						|| pending.candidateUserId() != null
						|| !PURPOSE_IDENTITY_CONFIRM.equals(pending.purpose())) {
					throw new BusinessException(ErrorCode.REAUTH_REQUIRED);
				}
				return reauth.identityVerificationId();
			}
			default -> throw new BusinessException(ErrorCode.REAUTH_REQUIRED);
		}
	}

	/**
	 * 호출자의 {@code VERIFIED} 기록. 없거나·남의 것이면 {@code 404}, 아직 {@code READY} 면
	 * {@code 409}, 시각이 지났으면 {@code 422} — AUTH-09 와 같은 코드를 쓴다.
	 */
	private PendingVerificationStore.Pending requireVerified(
			long userId, String identityVerificationId) {
		if (identityVerificationId == null) {
			throw new BusinessException(ErrorCode.VERIFICATION_NOT_FOUND);
		}
		PendingVerificationStore.Pending pending = pendingStore.find(identityVerificationId)
				.filter(found -> found.userId() == userId)
				.orElseThrow(() -> new BusinessException(ErrorCode.VERIFICATION_NOT_FOUND));
		if (!pending.isVerified()) {
			throw new BusinessException(ErrorCode.VERIFICATION_NOT_COMPLETED);
		}
		if (!clock.instant().isBefore(pending.expiresAt())) {
			throw new BusinessException(ErrorCode.VERIFICATION_EXPIRED);
		}
		return pending;
	}

	private AppUser lock(long userId) {
		return appUserRepository.findByIdForUpdate(userId)
				// JWT 는 유효한데 사용자가 사라졌다 (탈퇴 후 Token 이 아직 살아 있음).
				.orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
	}

	private List<LinkedIdentities.Item> summaries(AppUser user) {
		List<AuthIdentity> all = authIdentityRepository.findByUserOrderByLinkedAtAsc(user);
		boolean removable = all.size() > 1;
		return all.stream()
				.map(identity -> new LinkedIdentities.Item(
						identity.publicId().value(),
						identity.provider().name(),
						identity.maskedIdentifier(),
						"ACTIVE",
						identity.linkedAt(),
						identity.lastLoginAt(),
						removable))
				.toList();
	}
}
