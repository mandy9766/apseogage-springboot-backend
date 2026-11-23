package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.auth.infrastructure.AuthIdentityRepository;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

/**
 * 소셜 로그인이 실제 PostgreSQL 에 남기는 것 (AUTH-04).
 *
 * <p>제공자만 가짜다. HTTP 경계는 {@code RestSocialProviderClientTest} 가 따로 본다.
 * 여기서 보려는 것은 사용자·Identity 생성과 <b>병합하지 않음</b>이다.
 *
 * <p>{@code @Transactional} 을 붙이지 않는다. 동시성 테스트가 실제 커밋을 봐야 한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({PostgresTestSupport.class, SocialLoginPersistenceTest.StubProvider.class})
class SocialLoginPersistenceTest {

	private static final String CODE = "AC_7c9d2f1a8b";
	private static final String REDIRECT_URI = "https://app.example.com/oauth/callback";

	@Autowired
	private SocialAuthService socialAuthService;
	@Autowired
	private LocalAuthService localAuthService;
	@Autowired
	private AppUserRepository userRepository;
	@Autowired
	private AuthIdentityRepository identityRepository;
	@Autowired
	private StubSocialProviderClient providerClient;

	@BeforeEach
	void resetProvider() {
		providerClient.reset();
	}

	@Test
	@DisplayName("처음 보는 제공자 계정은 사용자와 로그인 수단을 만든다")
	void firstLoginCreatesUserAndIdentity() {
		String providerUserId = unique("kakao");
		providerClient.willReturn(new SocialProfile(providerUserId, "owner@example.com", "김사장"));
		long usersBefore = userRepository.count();

		SocialLoginResult result = socialAuthService.login("KAKAO", CODE, REDIRECT_URI);

		assertThat(result.isNewUser()).isTrue();
		assertThat(result.session().userId().value()).startsWith("usr_");
		assertThat(result.session().linkedProviders()).containsExactly(AuthProvider.KAKAO);
		assertThat(userRepository.count()).isEqualTo(usersBefore + 1);

		var identity = identityRepository
				.findByProviderAndProviderUserId(AuthProvider.KAKAO, providerUserId)
				.orElseThrow();
		// 소셜 수단은 비밀번호를 갖지 않는다.
		assertThat(identity.passwordHash()).isNull();
	}

	@Test
	@DisplayName("같은 제공자 계정으로 다시 로그인하면 같은 사용자다 (FR-AUTH-008)")
	void repeatedLoginReturnsTheSameUser() {
		String providerUserId = unique("kakao");
		providerClient.willReturn(new SocialProfile(providerUserId, "owner@example.com", "김사장"));

		SocialLoginResult first = socialAuthService.login("KAKAO", CODE, REDIRECT_URI);
		long usersAfterFirst = userRepository.count();
		SocialLoginResult second = socialAuthService.login("KAKAO", CODE, REDIRECT_URI);

		assertThat(second.isNewUser()).isFalse();
		assertThat(second.session().userId().value()).isEqualTo(first.session().userId().value());
		assertThat(userRepository.count()).isEqualTo(usersAfterFirst);
	}

	/** BR-025·026. 이메일이 같다고 붙이면 남의 사업 데이터가 섞인다. */
	@Test
	@DisplayName("이메일이 같은 기존 계정에 자동 병합하지 않는다")
	void neverMergesIntoAnExistingAccountWithTheSameEmail() {
		String email = unique("owner") + "@example.com";
		AuthenticatedSession local = localAuthService.signup(email, "Example!2026", "김사장", true);

		providerClient.willReturn(new SocialProfile(unique("kakao"), email, "김사장"));
		SocialLoginResult social = socialAuthService.login("KAKAO", CODE, REDIRECT_URI);

		assertThat(social.isNewUser()).isTrue();
		assertThat(social.session().userId().value())
				.isNotEqualTo(local.userId().value());
		assertThat(social.session().linkedProviders()).containsExactly(AuthProvider.KAKAO);
	}

	@Test
	@DisplayName("제공자가 표시명을 주지 않아도 사용자를 만든다")
	void fallsBackWhenProviderGivesNoProfileFields() {
		providerClient.willReturn(new SocialProfile(unique("kakao"), null, null));

		SocialLoginResult result = socialAuthService.login("KAKAO", CODE, REDIRECT_URI);

		assertThat(result.session().email()).isNull();
		assertThat(result.session().nickname()).isNotBlank();
	}

	@Test
	@DisplayName("제공자 장애면 사용자를 만들지 않는다")
	void createsNothingWhenProviderFails() {
		providerClient.willFail(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		long usersBefore = userRepository.count();

		assertThatThrownBy(() -> socialAuthService.login("KAKAO", CODE, REDIRECT_URI))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		assertThat(userRepository.count()).isEqualTo(usersBefore);
	}

	@Test
	@DisplayName("같은 제공자 계정의 동시 최초 로그인은 사용자 하나만 만든다")
	void concurrentFirstLoginCreatesOneUser() throws Exception {
		String providerUserId = unique("kakao");
		providerClient.willReturn(new SocialProfile(providerUserId, null, "김사장"));
		long usersBefore = userRepository.count();

		List<SocialLoginResult> results = runTogether(
				() -> socialAuthService.login("KAKAO", CODE, REDIRECT_URI),
				() -> socialAuthService.login("KAKAO", CODE, REDIRECT_URI));

		assertThat(userRepository.count()).isEqualTo(usersBefore + 1);
		// 진 쪽도 오류가 아니라 이긴 쪽 사용자로 로그인한다.
		assertThat(results).extracting(result -> result.session().userId().value())
				.containsExactly(
						results.getFirst().session().userId().value(),
						results.getFirst().session().userId().value());
		assertThat(results).filteredOn(SocialLoginResult::isNewUser).hasSize(1);
	}

	private static List<SocialLoginResult> runTogether(
			Callable<SocialLoginResult> first, Callable<SocialLoginResult> second)
			throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var firstFuture = executor.submit(() -> runWhenReleased(first, ready, start));
			var secondFuture = executor.submit(() -> runWhenReleased(second, ready, start));
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();
			return List.of(firstFuture.get(20, TimeUnit.SECONDS),
					secondFuture.get(20, TimeUnit.SECONDS));
		}
	}

	private static SocialLoginResult runWhenReleased(
			Callable<SocialLoginResult> call, CountDownLatch ready, CountDownLatch start)
			throws Exception {
		ready.countDown();
		assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
		return call.call();
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID();
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class StubProvider {

		@Bean
		@Primary
		StubSocialProviderClient stubSocialProviderClient() {
			return new StubSocialProviderClient();
		}
	}

	/** 제공자 HTTP 대신 값을 정해 준다. 동시성 테스트가 여러 스레드에서 읽으므로 volatile 이다. */
	static class StubSocialProviderClient implements SocialProviderClient {

		private volatile SocialProfile profile;
		private volatile ErrorCode failure;

		void willReturn(SocialProfile profile) {
			this.profile = profile;
			this.failure = null;
		}

		void willFail(ErrorCode failure) {
			this.failure = failure;
			this.profile = null;
		}

		void reset() {
			profile = null;
			failure = null;
		}

		@Override
		public SocialProfile fetchProfile(
				AuthProvider provider, String authorizationCode, String redirectUri) {
			if (failure != null) {
				throw new BusinessException(failure);
			}
			if (profile == null) {
				throw new IllegalStateException("테스트가 제공자 응답을 정하지 않았다.");
			}
			return profile;
		}
	}
}
