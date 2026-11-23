package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.audit.application.AuditRecorder;
import com.ssafy.apseogage.auth.audit.domain.AuditAction;
import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.AuthIdentity;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.domain.IdentityLinkStatus;
import com.ssafy.apseogage.auth.auth.domain.RefreshToken;
import com.ssafy.apseogage.auth.auth.domain.SecretToken;
import com.ssafy.apseogage.auth.auth.domain.UserIdentity;
import com.ssafy.apseogage.auth.auth.domain.UserStatus;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.JwtProvider;
import com.ssafy.apseogage.auth.auth.infrastructure.RefreshTokenRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.SessionConfiguration.RefreshTokenTtl;
import com.ssafy.apseogage.auth.auth.infrastructure.UserIdentityRepository;
import com.ssafy.apseogage.auth.business.application.PermissionCacheWriter;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 로그인 세션의 수명 관리 (FR-AUTH-003 · AUTH-03 · AUTH-05 · AUTH-07).
 *
 * <p>세션 = Access Token(30분, 무상태 JWT) + Refresh Token(14일, DB 저장) 한 쌍이다.
 * Access Token 목록은 저장하지 않는다. 세션 폐기는 사용자 버전을 증가시키며,
 * Gateway가 매 보호 요청에서 Auth의 최신 DB 버전과 JWT sv를 대조한다.
 *
 * <p>Refresh Token 원문은 저장하지 않고 Hash 만 남긴다 (NFR-008). DB 가 새어도
 * 남의 세션을 이어받을 수는 없다.
 *
 * <p>Provider 와 무관하다 — 소셜 로그인(AUTH-04)도 같은 세션을 연다.
 */
@Service
public class SessionService {

	private final RefreshTokenRepository refreshTokenRepository;
	private final AppUserRepository userRepository;
	private final AuthIdentityRepository identityRepository;
	private final UserIdentityRepository userIdentityRepository;
	private final JwtProvider jwtProvider;
	private final PermissionCacheWriter permissionCache;
	private final AuditRecorder auditRecorder;
	private final RefreshTokenTtl refreshTokenTtl;
	private final Clock clock;

	public SessionService(
			RefreshTokenRepository refreshTokenRepository,
			AppUserRepository userRepository,
			AuthIdentityRepository identityRepository,
			UserIdentityRepository userIdentityRepository,
			JwtProvider jwtProvider,
			PermissionCacheWriter permissionCache,
			AuditRecorder auditRecorder,
			RefreshTokenTtl refreshTokenTtl,
			Clock clock) {
		this.refreshTokenRepository = refreshTokenRepository;
		this.userRepository = userRepository;
		this.identityRepository = identityRepository;
		this.userIdentityRepository = userIdentityRepository;
		this.jwtProvider = jwtProvider;
		this.permissionCache = permissionCache;
		this.auditRecorder = auditRecorder;
		this.refreshTokenTtl = refreshTokenTtl;
		this.clock = clock;
	}

	/** 인증에 성공한 사용자의 새 세션을 연다 (AUTH-02·03·04). */
	@Transactional
	public AuthenticatedSession open(AppUser user) {
		user = lockUser(user.publicId().value());
		if (user.status() != UserStatus.ACTIVE) {
			throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
		}
		SecretToken secret = SecretToken.generate();
		refreshTokenRepository.save(
				RefreshToken.issue(
						user, secret.hash(), clock.instant(), refreshTokenTtl.value()));
		return session(user, secret.raw());
	}

	/**
	 * Refresh Token 을 소비하고 새 한 쌍을 발급한다 (AUTH-05).
	 *
	 * <p>재발급마다 Refresh Token 도 새로 준다(Rotation). 14일 동안 같은 값을 계속 쓰면
	 * 한 번 새어나간 값이 14일 내내 유효하다.
	 */
	@Transactional(noRollbackFor = RefreshTokenReusedException.class)
	public AuthenticatedSession rotate(String rawRefreshToken) {
		String requestedHash = SecretToken.hashOf(rawRefreshToken);
		String userPublicId = refreshTokenRepository.findUserPublicIdByTokenHash(requestedHash)
				.orElseThrow(() -> new BusinessException(ErrorCode.REFRESH_TOKEN_INVALID));
		AppUser user = lockUser(userPublicId);

		RefreshToken token = refreshTokenRepository.findByTokenHash(requestedHash)
				// UNIQUE(token_hash) 조회로 값은 확인됐지만 상수 시간으로 한 번 더 비교한다.
				.filter(found -> SecretToken.matches(found.tokenHash(), requestedHash))
				.orElseThrow(() -> new BusinessException(ErrorCode.REFRESH_TOKEN_INVALID));
		// 사용자 잠금을 기다리는 동안 만료될 수 있으므로 잠금·재조회 뒤 시각을 읽는다.
		Instant now = clock.instant();

		// 소비·폐기 검사를 만료보다 먼저 한다. 이미 끊어낸 세션이라면 만료 여부는 의미가 없다.
		if (token.usedAt() != null) {
			// rotation 으로 이미 교체된 토큰이 **다시** 왔다. 같은 토큰을 두 클라이언트가 들고 있었다는
			// 뜻이고 그중 하나는 탈취자다. 누가 먼저 썼는지 모르므로 이 사용자의 세션을 전부 끊는다.
			// 예외는 noRollbackFor 라 끊은 것이 커밋된다. 사용자 잠금은 이미 위에서 잡았다.
			revokeAllLive(user, now);
			user.invalidateSessions(now);
			userRepository.save(user);
			evictPermissionsAfterCommit(user.publicId().value());
			throw new RefreshTokenReusedException();
		}
		if (token.isConsumed()) {
			// 로그아웃(revokedAt)만 된 토큰을 늦게 보낸 클라이언트다. 탈취 신호가 아니라 거절만 한다.
			throw new BusinessException(ErrorCode.REFRESH_TOKEN_INVALID);
		}
		if (token.isExpired(now)) {
			throw new BusinessException(ErrorCode.REFRESH_TOKEN_EXPIRED);
		}
		if (user.status() != UserStatus.ACTIVE) {
			throw new BusinessException(ErrorCode.REFRESH_TOKEN_INVALID);
		}

		token.markUsed(now);
		refreshTokenRepository.save(token);

		SecretToken next = SecretToken.generate();
		refreshTokenRepository.save(RefreshToken.issue(
				user, next.hash(), now, refreshTokenTtl.value()));
		return session(user, next.raw());
	}

	/**
	 * 이 세션 하나만 끊는다 (AUTH-07).
	 *
	 * <p>모르는 Token 이 와도 조용히 성공으로 둔다. 로그아웃은 여러 번 눌려도 같은 결과여야
	 * 하고, "그런 세션 없음"을 알려주면 남의 Token 값을 확인해 주는 셈이 된다.
	 *
	 * <p><b>권한 캐시도 지운다</b> (CLAUDE.md §5 — 로그아웃 시 즉시 삭제). Gateway 는 매
	 * 요청 이 캐시를 읽으므로, 남겨두면 로그아웃 뒤의 권한 변화가 TTL 만큼 늦게 보인다.
	 */
	@Transactional
	public void close(String rawRefreshToken) {
		String tokenHash = SecretToken.hashOf(rawRefreshToken);
		var userPublicId = refreshTokenRepository.findUserPublicIdByTokenHash(tokenHash);
		if (userPublicId.isEmpty()) {
			return;
		}
		AppUser user = lockUser(userPublicId.orElseThrow());
		Instant now = clock.instant();
		RefreshToken token = refreshTokenRepository.findByTokenHash(tokenHash).orElse(null);
		// 잠금 대기 중 다른 요청이 폐기·회전했을 수 있다. 끝난 세션의 재요청은
		// 이후 로그인한 Access Token의 버전·캐시·감사 기록을 변경하지 않는다.
		if (token == null || token.isConsumed() || token.isExpired(now)) {
			return;
		}
		token.revoke(now);
		refreshTokenRepository.save(token);
		// Refresh Token 만 끊으면 이미 나간 Access Token 이 만료(30분)까지 살아 있다.
		// 버전을 올려야 Gateway 가 그 토큰을 거절한다 (FR-AUTH-003).
		user.invalidateSessions(now);
		userRepository.save(user);
		permissionCache.evict(userPublicId.orElseThrow());
		auditRecorder.record(AuditAction.LOGOUT, user.publicId().value(), user.internalId());
	}

	/**
	 * 사용자의 살아 있는 세션을 모두 끊는다.
	 *
	 * <p>비밀번호 재설정처럼 자격증명이 바뀌면 기존 세션을 남겨둘 수 없다 (AUTH-14 §5).
	 * 호출자의 트랜잭션에 참여하므로 비밀번호 변경과 함께 커밋되거나 함께 취소된다.
	 *
	 * @return 끊어낸 세션 수
	 */
	@Transactional
	public int closeAll(AppUser user) {
		AppUser lockedUser = lockUser(user.publicId().value());
		Instant now = clock.instant();
		int closed = revokeAllLive(lockedUser, now);
		lockedUser.invalidateSessions(now);
		userRepository.save(lockedUser);
		permissionCache.evict(lockedUser.publicId().value());
		return closed;
	}

	/** 잠금을 이미 잡은 사용자의 살아 있는 세션을 전부 끊는다. {@link #closeAll} 과 재사용 감지가 함께 쓴다. */
	private int revokeAllLive(AppUser lockedUser, Instant now) {
		List<RefreshToken> live =
				refreshTokenRepository.findByUserAndUsedAtIsNullAndRevokedAtIsNull(lockedUser);
		live.forEach(token -> token.revoke(now));
		refreshTokenRepository.saveAll(live);
		return live.size();
	}

	/** DB가 새 폐기 시각을 제공할 수 있을 때 캐시를 지워 커밋 전 stale 재충전을 피한다. */
	private void evictPermissionsAfterCommit(String userPublicId) {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			permissionCache.evict(userPublicId);
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				permissionCache.evict(userPublicId);
			}
		});
	}

	/**
	 * 본인인증(PortOne CI)을 마쳤는가. Access Token 의 {@code iv} claim 이 된다.
	 *
	 * <p>AUTH-11 응답의 {@code identityVerified} 와 <b>같은 조회</b>다 — 판정 기준이 두 개가 되면
	 * 화면과 Gateway 가 다른 답을 낸다. 재발급(AUTH-05)마다 다시 읽으므로 인증 직후 재발급하면
	 * 새 토큰은 {@code true} 다.
	 */
	private boolean identityVerified(AppUser user) {
		Long userId = user.internalId();
		// 아직 저장되지 않은 사용자는 CI 행을 가질 수 없다. 리포지토리 파라미터가 원시형이라 여기서 거른다.
		if (userId == null) {
			return false;
		}
		return userIdentityRepository
				.findFirstByUserUserIdAndIdentityTypeOrderByIdentityIdAsc(userId, UserIdentity.TYPE_CI)
				.isPresent();
	}

	/** 연결된 로그인 수단 (AUTH-03 응답의 linkedProviders). */
	private List<AuthProvider> linkedProviders(AppUser user) {
		return identityRepository.findByUserAndLinkStatus(user, IdentityLinkStatus.LINKED).stream()
				.map(AuthIdentity::provider)
				.distinct()
				.toList();
	}

	private AppUser lockUser(String publicId) {
		return userRepository.findByPublicIdForUpdate(publicId)
				.orElseThrow(() -> new IllegalStateException("인증 사용자를 찾을 수 없습니다."));
	}

	private AuthenticatedSession session(AppUser user, String rawRefreshToken) {
		return new AuthenticatedSession(
				jwtProvider.createAccessToken(user.publicId(), identityVerified(user), user.sessionVersion()),
				rawRefreshToken,
				jwtProvider.accessTtl(),
				user.publicId(),
				user.email(),
				user.displayName(),
				linkedProviders(user));
	}
}
