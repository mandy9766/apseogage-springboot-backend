package com.ssafy.apseogage.auth.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.common.api.PublicId;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

/** 소셜 로그인의 분기 (AUTH-04). 제공자 HTTP 와 DB 는 각각 다른 테스트가 본다. */
@ExtendWith(MockitoExtension.class)
class SocialAuthServiceTest {

	private static final String CODE = "AC_7c9d2f1a8b";
	private static final String REDIRECT_URI = "https://app.example.com/oauth/callback";
	private static final SocialProfile PROFILE =
			new SocialProfile("kakao-4821", "owner@example.com", "김사장");

	@Mock
	private SocialProviderClient providerClient;
	@Mock
	private SocialAccountResolver accountResolver;
	@InjectMocks
	private SocialAuthService socialAuthService;

	@Test
	void returnsExistingUserWithoutCreating() {
		when(providerClient.fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI))
				.thenReturn(PROFILE);
		when(accountResolver.openExisting(AuthProvider.KAKAO, "kakao-4821"))
				.thenReturn(Optional.of(session()));

		SocialLoginResult result = socialAuthService.login("KAKAO", CODE, REDIRECT_URI);

		assertThat(result.isNewUser()).isFalse();
		verify(accountResolver, never()).createAndOpen(any(), any());
	}

	@Test
	void createsUserWhenProviderAccountIsNew() {
		when(providerClient.fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI))
				.thenReturn(PROFILE);
		when(accountResolver.openExisting(AuthProvider.KAKAO, "kakao-4821"))
				.thenReturn(Optional.empty());
		when(accountResolver.createAndOpen(AuthProvider.KAKAO, PROFILE)).thenReturn(session());

		SocialLoginResult result = socialAuthService.login("KAKAO", CODE, REDIRECT_URI);

		assertThat(result.isNewUser()).isTrue();
	}

	/**
	 * 최초 로그인 동시 요청에서 UNIQUE 에 걸린 쪽 — 실패시키지 않는다.
	 *
	 * <p>사용자 입장에서는 탭을 두 개 연 것뿐인데 여기서 오류를 내면 첫 로그인이 깨진다.
	 */
	@Test
	void joinsTheWinnerWhenConcurrentCreateLosesTheUniqueRace() {
		when(providerClient.fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI))
				.thenReturn(PROFILE);
		when(accountResolver.openExisting(AuthProvider.KAKAO, "kakao-4821"))
				.thenReturn(Optional.empty())
				.thenReturn(Optional.of(session()));
		when(accountResolver.createAndOpen(AuthProvider.KAKAO, PROFILE))
				.thenThrow(new DataIntegrityViolationException("auth_identity_provider_identity_uq"));

		SocialLoginResult result = socialAuthService.login("KAKAO", CODE, REDIRECT_URI);

		assertThat(result.isNewUser()).isFalse();
	}

	/** UNIQUE 가 아닌 다른 제약 위반이면 그 행이 없다. 성공으로 바꿔치지 않는다. */
	@Test
	void rethrowsWhenConstraintViolationIsNotTheProviderAccountRace() {
		DataIntegrityViolationException other =
				new DataIntegrityViolationException("app_user_public_id_uq");
		when(providerClient.fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI))
				.thenReturn(PROFILE);
		when(accountResolver.openExisting(AuthProvider.KAKAO, "kakao-4821"))
				.thenReturn(Optional.empty());
		when(accountResolver.createAndOpen(AuthProvider.KAKAO, PROFILE)).thenThrow(other);

		assertThatThrownBy(() -> socialAuthService.login("KAKAO", CODE, REDIRECT_URI))
				.isSameAs(other);
	}

	/** 제공자가 거절하면 사용자·Identity 를 만들지 않는다 (계약 §3). */
	@Test
	void neverTouchesAccountsWhenProviderRejects() {
		when(providerClient.fetchProfile(AuthProvider.KAKAO, CODE, REDIRECT_URI))
				.thenThrow(new BusinessException(ErrorCode.SOCIAL_AUTH_FAILED));

		assertThatThrownBy(() -> socialAuthService.login("KAKAO", CODE, REDIRECT_URI))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.SOCIAL_AUTH_FAILED);
		verifyNoInteractions(accountResolver);
	}

	@Test
	void neverTouchesAccountsWhenProviderIsDown() {
		when(providerClient.fetchProfile(AuthProvider.TOSS, CODE, REDIRECT_URI))
				.thenThrow(new BusinessException(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE));

		assertThatThrownBy(() -> socialAuthService.login("TOSS", CODE, REDIRECT_URI))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
		verifyNoInteractions(accountResolver);
	}

	/** LOCAL 도 거절한다 — 자체 계정은 AUTH-03 으로 로그인한다. */
	@ParameterizedTest
	@ValueSource(strings = {"LOCAL", "NAVER", "", "  "})
	void rejectsProvidersThatAreNotSocial(String provider) {
		assertThatThrownBy(() -> socialAuthService.login(provider, CODE, REDIRECT_URI))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		verifyNoInteractions(providerClient, accountResolver);
	}

	@Test
	void rejectsNullProvider() {
		assertThatThrownBy(() -> socialAuthService.login(null, CODE, REDIRECT_URI))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		verifyNoInteractions(providerClient, accountResolver);
	}

	/** 제공자를 부르기 전에 막는다. 빈 인가 코드로 외부 호출을 낭비하지 않는다. */
	@Test
	void rejectsMissingAuthorizationCodeBeforeCallingProvider() {
		assertThatThrownBy(() -> socialAuthService.login("KAKAO", " ", REDIRECT_URI))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		verifyNoInteractions(providerClient, accountResolver);
	}

	@Test
	void rejectsMissingRedirectUriBeforeCallingProvider() {
		assertThatThrownBy(() -> socialAuthService.login("KAKAO", CODE, null))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
		verifyNoInteractions(providerClient, accountResolver);
	}

	/** 대소문자·공백은 받아준다. 클라이언트마다 다르게 보낼 이유가 없는 값이다. */
	@Test
	void acceptsProviderNameRegardlessOfCaseAndPadding() {
		when(providerClient.fetchProfile(eq(AuthProvider.KAKAO), any(), any()))
				.thenReturn(PROFILE);
		when(accountResolver.openExisting(AuthProvider.KAKAO, "kakao-4821"))
				.thenReturn(Optional.of(session()));

		assertThat(socialAuthService.login(" kakao ", CODE, REDIRECT_URI)).isNotNull();
	}

	private static AuthenticatedSession session() {
		return new AuthenticatedSession(
				"access-token",
				"refresh-token",
				Duration.ofMinutes(30),
				PublicId.generate(PublicId.Prefix.USER),
				"owner@example.com",
				"김사장",
				List.of(AuthProvider.KAKAO));
	}
}
