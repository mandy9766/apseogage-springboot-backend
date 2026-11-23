package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.auth.domain.AppUser;
import com.ssafy.apseogage.auth.auth.domain.AuthIdentity;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 소셜 계정을 내부 사용자로 바꾸는 트랜잭션 단위 (AUTH-04).
 *
 * <p><b>{@link SocialAuthService} 와 나눠 둔 이유는 트랜잭션 경계다.</b> 최초 로그인
 * 동시 요청은 {@code UNIQUE(provider, provider_user_id)} 에 걸리고, 걸린 쪽은 기존 사용자를
 * 다시 조회해야 한다. 그런데 제약 위반이 난 트랜잭션은 rollback-only 라 같은 트랜잭션에서
 * 다시 읽을 수 없다. 호출자가 <b>트랜잭션 밖에서</b> 실패를 받아 새 트랜잭션으로 재조회하려면
 * 두 메서드가 서로 다른 Bean 에 있어야 한다 — 같은 Bean 안에서 부르면 프록시를 지나지 않아
 * {@code @Transactional} 이 걸리지 않는다.
 */
@Service
public class SocialAccountResolver {

	/** 제공자가 표시명을 주지 않았을 때. 화면이 표시명을 그대로 쓰므로 비워둘 수 없다. */
	private static final String DEFAULT_DISPLAY_NAME = "사장님";
	/** {@code core.app_user.display_name} 이 VARCHAR(100) 이다. */
	private static final int DISPLAY_NAME_MAX = 100;

	private final AppUserRepository userRepository;
	private final AuthIdentityRepository identityRepository;
	private final SessionService sessionService;
	private final Clock clock;

	public SocialAccountResolver(
			AppUserRepository userRepository,
			AuthIdentityRepository identityRepository,
			SessionService sessionService,
			Clock clock) {
		this.userRepository = userRepository;
		this.identityRepository = identityRepository;
		this.sessionService = sessionService;
		this.clock = clock;
	}

	/** 이미 연결된 수단이면 그 사용자로 세션을 연다. 없으면 비어 있다. */
	@Transactional
	public Optional<AuthenticatedSession> openExisting(
			AuthProvider provider, String providerUserId) {
		// Lock the user before loading/mutating its identity. In particular, do not flush
		// recordLogin while waiting for a concurrent unlink that already owns the user lock.
		var userPublicId = identityRepository.findUserPublicIdByProviderAndProviderUserId(provider, providerUserId);
		if (userPublicId.isEmpty()
				|| userRepository.findByPublicIdForUpdate(userPublicId.orElseThrow()).isEmpty()) {
			return Optional.empty();
		}
		return identityRepository.findByProviderAndProviderUserId(provider, providerUserId)
				.filter(identity -> identity.user().publicId().value().equals(userPublicId.orElseThrow()))
				.map(identity -> {
					identity.recordLogin(clock.instant());
					return sessionService.open(identity.user());
				});
	}

	/**
	 * 사용자와 로그인 수단을 새로 만들고 세션을 연다.
	 *
	 * <p><b>이메일이 같은 기존 계정에 붙이지 않는다</b> (BR-025·026). 제공자가 이메일을
	 * 검증했다는 보장이 없고 병합은 되돌리기 어렵다. 합치려면 본인인증·CI 확인을 거친다
	 * (AUTH-08~10, S15P21A308-243).
	 *
	 * @throws org.springframework.dao.DataIntegrityViolationException
	 *     동시에 같은 제공자 계정이 먼저 만들어진 경우. 호출자가 재조회한다
	 */
	@Transactional
	public AuthenticatedSession createAndOpen(AuthProvider provider, SocialProfile profile) {
		Instant now = clock.instant();
		AppUser user = userRepository.save(
				AppUser.registerSocial(profile.email(), displayName(profile), now));
		identityRepository.saveAndFlush(
				AuthIdentity.social(user, provider, profile.providerUserId(), now));
		return sessionService.open(user);
	}

	private static String displayName(SocialProfile profile) {
		String nickname = profile.nickname() == null ? "" : profile.nickname().trim();
		if (nickname.isEmpty()) {
			return DEFAULT_DISPLAY_NAME;
		}
		return nickname.length() > DISPLAY_NAME_MAX
				? nickname.substring(0, DISPLAY_NAME_MAX)
				: nickname;
	}
}
