package com.ssafy.apseogage.auth.auth.application;

import com.ssafy.apseogage.auth.auth.domain.AuthProvider;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import com.ssafy.apseogage.auth.common.error.ErrorResponse;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 토스·카카오 로그인 (AUTH-04 · FR-AUTH-001 · FR-AUTH-008).
 *
 * <p><b>트랜잭션이 없다.</b> 제공자 HTTP 호출이 이 안에 있어서다 — 5초 타임아웃을 DB
 * 트랜잭션 안에서 기다리면 그동안 커넥션이 묶인다. 실제 쓰기는
 * {@link SocialAccountResolver} 의 트랜잭션이 한다.
 */
@Service
public class SocialAuthService {

	private final SocialProviderClient providerClient;
	private final SocialAccountResolver accountResolver;

	public SocialAuthService(
			SocialProviderClient providerClient, SocialAccountResolver accountResolver) {
		this.providerClient = providerClient;
		this.accountResolver = accountResolver;
	}

	public SocialLoginResult login(String provider, String authorizationCode, String redirectUri) {
		AuthProvider socialProvider = requireSocialProvider(provider);
		requireText(authorizationCode, "authorizationCode", "인가 코드가 필요합니다.");
		requireText(redirectUri, "redirectUri", "리다이렉트 URI가 필요합니다.");

		// 제공자 확인이 먼저다. 실패하면 사용자·Identity 를 만들지 않는다 (계약 §3).
		SocialProfile profile =
				providerClient.fetchProfile(socialProvider, authorizationCode, redirectUri);

		return accountResolver.openExisting(socialProvider, profile.providerUserId())
				.map(session -> new SocialLoginResult(session, false))
				.orElseGet(() -> createOrJoinRace(socialProvider, profile));
	}

	/**
	 * 처음 보는 제공자 계정이므로 새로 만든다.
	 *
	 * <p>같은 계정으로 동시에 두 요청이 들어오면 둘 다 "없음"을 보고 만들려 하고
	 * {@code UNIQUE(provider, provider_user_id)} 가 하나를 거절한다. 거절된 쪽은
	 * <b>오류가 아니라</b> 먼저 만들어진 사용자로 로그인시킨다 — 사용자 입장에서는
	 * 탭을 두 개 열었을 뿐이고, 여기서 실패시키면 첫 로그인이 깨진다.
	 */
	private SocialLoginResult createOrJoinRace(AuthProvider provider, SocialProfile profile) {
		try {
			return new SocialLoginResult(accountResolver.createAndOpen(provider, profile), true);
		} catch (DataIntegrityViolationException race) {
			return accountResolver.openExisting(provider, profile.providerUserId())
					.map(session -> new SocialLoginResult(session, false))
					// 제약에 걸렸는데 그 행이 없다면 UNIQUE 가 아닌 다른 위반이다. 삼키지 않는다.
					.orElseThrow(() -> race);
		}
	}

	/**
	 * {@code TOSS}·{@code KAKAO} 만 받는다.
	 *
	 * <p>{@code LOCAL} 도 거절한다 — 자체 계정은 이 경로로 로그인하지 않는다 (AUTH-03).
	 */
	private static AuthProvider requireSocialProvider(String provider) {
		if (provider == null || provider.isBlank()) {
			throw validation("provider", "로그인 제공자를 선택해 주세요.");
		}
		AuthProvider parsed;
		try {
			parsed = AuthProvider.valueOf(provider.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException unknown) {
			throw validation("provider", "지원하지 않는 로그인 제공자입니다.");
		}
		if (parsed == AuthProvider.LOCAL) {
			throw validation("provider", "지원하지 않는 로그인 제공자입니다.");
		}
		return parsed;
	}

	private static void requireText(String value, String field, String reason) {
		if (value == null || value.isBlank()) {
			throw validation(field, reason);
		}
	}

	private static BusinessException validation(String field, String reason) {
		return new BusinessException(
				ErrorCode.VALIDATION_ERROR,
				List.of(ErrorResponse.FieldError.of(field, reason)));
	}
}
