package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.RedisTestSupport;
import com.ssafy.apseogage.auth.auth.application.IdentityVerificationPersistenceTest.StubPortOneClient;
import com.ssafy.apseogage.auth.auth.application.SocialLoginPersistenceTest.StubSocialProviderClient;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * 계정 연결·해제가 실제 PostgreSQL·Redis 에 남기는 것 (AUTH-10 · AUTH-12).
 *
 * <p>보려는 것은 완료 기준 그 자체다 — <b>연결 뒤 어느 수단으로 로그인해도 같은
 * 사용자</b>(FR-AUTH-008), 같은 provider 는 UNIQUE 가 막는다, 해제한 수단으로는 로그인이
 * 안 되고 다시 오면 <b>새 계정</b>이다, 마지막 수단은 남는다.
 */
@SpringBootTest(properties = "apseogage.auth.identity.ci-pepper=test-pepper-9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11")
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, RedisTestSupport.class,
		IdentityVerificationPersistenceTest.StubPortOne.class,
		SocialLoginPersistenceTest.StubProvider.class})
class IdentityLinkPersistenceTest {

	private static final String REQUEST_ID = "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11";
	private static final String PASSWORD = "Example!2026";

	@Autowired
	private IdentityLinkService identityLinkService;
	@Autowired
	private IdentityVerificationService identityVerificationService;
	@Autowired
	private LocalAuthService localAuthService;
	@Autowired
	private SocialAuthService socialAuthService;
	@Autowired
	private SessionService sessionService;
	@Autowired
	private AppUserRepository userRepository;
	@Autowired
	private AuthIdentityRepository authIdentityRepository;
	@Autowired
	private StubPortOneClient portOne;
	@Autowired
	private StubSocialProviderClient social;

	@BeforeEach
	void reset() {
		portOne.reset();
		social.reset();
	}

	@Test
	@DisplayName("연결 뒤 소셜로 로그인하면 기존(LOCAL) 사용자 세션이 열린다 — FR-AUTH-008")
	void socialLoginResolvesToLinkedUser() {
		String ci = unique("ci");
		long existing = signupLocal();
		String existingPublicId = publicId(existing);
		verify(existing, ci);

		SocialProfile kakao = new SocialProfile(unique("kakao"), null, "카카오사장");
		AuthenticatedSession newcomerSession = socialLogin(kakao);
		long newcomer = internalId(newcomerSession);
		String iv = verify(newcomer, ci);
		sessionService.closeAll(user(existing));

		IdentityLinkResult result =
				identityLinkService.link(newcomer, iv, existingPublicId, true, REQUEST_ID);

		assertThat(result.userId()).isEqualTo(existingPublicId);
		assertThat(user(existing).sessionVersion()).isEqualTo(1L);
		assertThat(user(newcomer).sessionVersion()).isEqualTo(1L);
		String payload = new String(java.util.Base64.getUrlDecoder().decode(result.accessToken().split("\\.")[1]),
				java.nio.charset.StandardCharsets.UTF_8);
		assertThat(payload).contains("\"sv\":1");
		assertThat(result.linkedProvider()).isEqualTo("KAKAO");
		assertThat(result.identities()).extracting(LinkedIdentities.Item::provider)
				.containsExactly("LOCAL", "KAKAO");
		// 같은 카카오 계정으로 다시 로그인 → 기존 사용자다.
		assertThat(socialLogin(kakao).userId().value()).isEqualTo(existingPublicId);
		// 호출자(newcomer) 세션은 끊겼다.
		assertThatThrownBy(() -> sessionService.rotate(newcomerSession.refreshToken()))
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(ErrorCode.REFRESH_TOKEN_INVALID);
		// 재요청은 두 번 옮기지 않는다.
		assertError(() -> identityLinkService.link(newcomer, iv, existingPublicId, true, REQUEST_ID),
				ErrorCode.VERIFICATION_NOT_FOUND);
	}

	@Test
	@DisplayName("대상에 같은 provider 가 있으면 ALREADY_LINKED 고 수단은 그대로다")
	void sameProviderCannotBeMoved() {
		String ci = unique("ci");
		long existing = signupLocal();
		verify(existing, ci);
		long another = signupLocal();
		String iv = verify(another, ci);

		assertError(() -> identityLinkService.link(another, iv, publicId(existing), true, REQUEST_ID),
				ErrorCode.ALREADY_LINKED);

		assertThat(authIdentityRepository.findByUserOrderByLinkedAtAsc(user(another))).hasSize(1);
		assertThat(authIdentityRepository.findByUserOrderByLinkedAtAsc(user(existing))).hasSize(1);
	}

	@Test
	@DisplayName("해제한 소셜 수단으로 다시 로그인하면 새 계정이다 — 해제 전 사용자로 들어가지 않는다")
	void unlinkedSocialIdentityDoesNotLogInToOldUser() {
		String ci = unique("ci");
		long existing = signupLocal();
		String existingPublicId = publicId(existing);
		verify(existing, ci);
		SocialProfile kakao = new SocialProfile(unique("kakao"), null, "카카오사장");
		long newcomer = internalId(socialLogin(kakao));
		identityLinkService.link(newcomer, verify(newcomer, ci), existingPublicId, true, REQUEST_ID);

		String kakaoId = identityLinkService.list(existing).identities().stream()
				.filter(item -> item.provider().equals("KAKAO"))
				.findFirst().orElseThrow().authIdentityId();
		IdentityUnlinkResult unlinked = identityLinkService.unlink(
				existing, kakaoId, new Reauth("PASSWORD", PASSWORD, null), REQUEST_ID);

		assertThat(unlinked.remainingIdentities()).isEqualTo(1);
		assertThat(user(existing).sessionVersion()).isEqualTo(1L);
		assertThat(socialLogin(kakao).userId().value()).isNotEqualTo(existingPublicId);
	}

	@Test
	@DisplayName("LOCAL 을 해제하면 그 이메일로 로그인할 수 없고, 같은 이메일로 다시 가입하면 새 계정이다")
	void unlinkedLocalIdentityCannotLogInAndEmailIsFreeAgain() {
		String ci = unique("ci");
		String email = unique("owner") + "@example.com";
		long existing = internalId(localAuthService.signup(email, PASSWORD, "김사장", true));
		String existingPublicId = publicId(existing);
		verify(existing, ci);
		SocialProfile kakao = new SocialProfile(unique("kakao"), null, "카카오사장");
		long newcomer = internalId(socialLogin(kakao));
		identityLinkService.link(newcomer, verify(newcomer, ci), existingPublicId, true, REQUEST_ID);

		LinkedIdentities before = identityLinkService.list(existing);
		assertThat(before.identityVerified()).isTrue();
		// 응답에 이메일 원문·내부 PK 가 없다 (NFR-008 · 공통규약 §5).
		assertThat(before.toString()).doesNotContain(email).doesNotContain("userId=" + existing);
		String localId = before.identities().stream()
				.filter(item -> item.provider().equals("LOCAL"))
				.findFirst().orElseThrow().authIdentityId();

		identityLinkService.unlink(
				existing, localId, new Reauth("PASSWORD", PASSWORD, null), REQUEST_ID);

		assertError(() -> localAuthService.login(email, PASSWORD), ErrorCode.INVALID_CREDENTIALS);
		assertThat(localAuthService.signup(email, PASSWORD, "새사장", true).userId().value())
				.isNotEqualTo(existingPublicId);
	}

	/**
	 * 탈취 시나리오. 공격자가 피해자 세션으로 <b>자기</b> 휴대폰을 인증하면 AUTH-09 는 계정의 CI 를
	 * 그 값으로 덮어쓰고 후보도 없다. 그 인증은 재인증이 아니어야 한다.
	 */
	@Test
	@DisplayName("본인인증 재인증은 원래 내 CI 로 다시 인증했을 때만 통하고, 새 CI 등록은 통하지 않는다")
	void identityVerificationReauthRequiresPreviouslyConfirmedCi() {
		String ci = unique("ci");
		long existing = signupLocal();
		String existingPublicId = publicId(existing);
		verify(existing, ci);
		SocialProfile kakao = new SocialProfile(unique("kakao"), null, "카카오사장");
		long newcomer = internalId(socialLogin(kakao));
		identityLinkService.link(newcomer, verify(newcomer, ci), existingPublicId, true, REQUEST_ID);
		String kakaoId = identityLinkService.list(existing).identities().stream()
				.filter(item -> item.provider().equals("KAKAO"))
				.findFirst().orElseThrow().authIdentityId();

		// 공격자의 CI — 이 계정에는 처음이다. 후보는 없지만 재인증으로 인정되지 않는다.
		String attackerVerification = verify(existing, unique("attacker-ci"), "IDENTITY_CONFIRM");
		assertError(() -> identityLinkService.unlink(existing, kakaoId,
						new Reauth("IDENTITY_VERIFICATION", null, attackerVerification), REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		assertThat(identityLinkService.list(existing).identities()).hasSize(2);

		// 원래 CI 로 다시 인증 — 이것이 본인 확인이다. (직전 공격으로 덮인 CI 를 되돌린다)
		String ownVerification = verify(existing, ci, "IDENTITY_CONFIRM");
		assertError(() -> identityLinkService.unlink(existing, kakaoId,
						new Reauth("IDENTITY_VERIFICATION", null, ownVerification), REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		// 위는 아직 실패다: 직전 인증이 CI 를 공격자 값으로 바꿔 두었기 때문이다. 한 번 더 인증하면
		// "검증 전부터 내 CI" 가 성립한다.
		String confirmed = verify(existing, ci, "IDENTITY_CONFIRM");
		IdentityUnlinkResult result = identityLinkService.unlink(existing, kakaoId,
				new Reauth("IDENTITY_VERIFICATION", null, confirmed), REQUEST_ID);

		assertThat(result.remainingIdentities()).isEqualTo(1);
	}

	@Test
	@DisplayName("마지막 수단은 비밀번호가 맞아도 남는다. 비밀번호가 틀리면 REAUTH_REQUIRED")
	void lastIdentityStaysAndWrongPasswordIsRejected() {
		long existing = signupLocal();
		String localId = identityLinkService.list(existing).identities().get(0).authIdentityId();

		assertError(() -> identityLinkService.unlink(
						existing, localId, new Reauth("PASSWORD", "wrong-" + PASSWORD, null), REQUEST_ID),
				ErrorCode.REAUTH_REQUIRED);
		assertError(() -> identityLinkService.unlink(
						existing, localId, new Reauth("PASSWORD", PASSWORD, null), REQUEST_ID),
				ErrorCode.LAST_IDENTITY_NOT_REMOVABLE);

		LinkedIdentities list = identityLinkService.list(existing);
		assertThat(list.identities()).hasSize(1);
		assertThat(list.identities().get(0).removable()).isFalse();
		assertThat(list.identityVerified()).isFalse();
	}

	// ── helpers ────────────────────────────────────────────────

	private long signupLocal() {
		AuthenticatedSession session = localAuthService.signup(
				unique("owner") + "@example.com", PASSWORD, "김사장", true);
		return internalId(session);
	}

	private AuthenticatedSession socialLogin(SocialProfile profile) {
		social.willReturn(profile);
		return socialAuthService.login("KAKAO", "code", "https://app.example.com/cb").session();
	}

	/** 본인인증을 발급·검증까지 마친 식별자 (계정 연결 목적). */
	private String verify(long userId, String ci) {
		return verify(userId, ci, "ACCOUNT_LINK");
	}

	private String verify(long userId, String ci, String purpose) {
		portOne.willVerify(ci);
		String iv = identityVerificationService
				.start(userId, UUID.randomUUID().toString(), purpose)
				.identityVerificationId();
		identityVerificationService.verify(userId, iv, REQUEST_ID);
		return iv;
	}

	private long internalId(AuthenticatedSession session) {
		return userRepository.findByPublicId(session.userId().value()).orElseThrow().internalId();
	}

	private String publicId(long userId) {
		return user(userId).publicId().value();
	}

	private com.ssafy.apseogage.auth.auth.domain.AppUser user(long userId) {
		return userRepository.findById(userId).orElseThrow();
	}

	private static void assertError(Runnable call, ErrorCode expected) {
		assertThatThrownBy(call::run)
				.isInstanceOf(BusinessException.class)
				.extracting(e -> ((BusinessException) e).errorCode())
				.isEqualTo(expected);
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().replace("-", "");
	}
}
